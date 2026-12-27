package fr.nekotv.torrent

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import fr.nekotv.Anime
import fr.nekotv.CatalogIdentity
import fr.nekotv.Episode
import fr.nekotv.VideoSource
import fr.nekotv.VideoSubtitle
import fr.nekotv.TitleAliases
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import fr.nekotv.crashLog

/**
 * Parse les manifestes Stremio (ex: Torrentio) et mappe les streams vers VideoSource.
 *
 * Règles métier :
 * - Un torrent ne doit être proposé que s'il contient au moins une piste VF.
 * - Si la source est en VO uniquement, on la garde mais on marque qu'un sous-titre OpenSub est requis.
 */
class StremioManifestParser(private val context: android.content.Context?) {

    companion object {
        // URL du manifeste Torrentio par défaut.
        // Aucun filtre côté serveur (langue/qualité) : le filtrage VF/VOSTFR/VO et la
        // qualité minimale sont appliqués côté client dans filterAndRank. Cela évite
        // que Torrentio ne retourne 0 résultat parce que le serveur a déjà tout filtré.
        // Peut être surchargée dans les préférences (clé "torrentio_manifest_url").
        const val DEFAULT_TORRENTIO_MANIFEST_URL =
            "https://torrentio.strem.fun/providers=yts,eztv,rarbg,1337x,thepiratebay,kickasstorrents,torrentgalaxy,magnetdl,horriblesubs,nyaasi,tokyotosho,anidex,torrent9,nekobt/manifest.json"

        internal val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()

        private val gson = Gson()


        /** Récupère l'URL du manifeste Torrentio configurée, ou l'URL par défaut.
         * Rejette toute URL persistée contenant des filtres côté serveur
         * (language=, qualityfilter=...) qui auraient déjà filtré les résultats :
         * le filtrage langue/qualité doit rester côté client. */
        private fun manifestUrl(prefs: android.content.SharedPreferences): String {
            val stored = prefs.getString("torrentio_manifest_url", null)
            if (stored != null && stored.isNotBlank() && !containsServerSideFilters(stored)) {
                return stored
            }
            if (stored != null && stored.isNotBlank()) {
                crashLog("Torrentio", "URL manifeste persistée contient des filtres côté serveur — retour à la valeur par défaut", null)
            }
            return DEFAULT_TORRENTIO_MANIFEST_URL
        }

        /** Vérifie qu'une URL manifeste ne contient pas de filtres côté serveur. */
        private fun containsServerSideFilters(url: String): Boolean {
            val lower = url.lowercase()
            return lower.contains("language=") || lower.contains("qualityfilter=")
        }

        /**
         * Point d'entrée principal appelé depuis StreamFlixProviderManager.
         * Construit l'URL du manifeste Torrentio pour le contenu donné, récupère
         * les streams JSON, les parse en VideoSource et les filtre par langue.
         *
         * @param prefs Préférences partagées pour lire l'URL de manifeste configurée (optionnel).
         * @return Liste de VideoSource torrent (peut être vide).
         */
        suspend fun parseSources(prefs: android.content.SharedPreferences?, anime: Anime, episode: Episode?, language: String,
            includeVo: Boolean = false): List<VideoSource> =
            withContext(Dispatchers.IO) {
                try {
                    val imdbId = anime.imdbId
                    val tmdbId = anime.tmdbId
                    // Torrentio requiert un IMDB ID (ttXXXXXXX). Sans ID, on tente un fallback
                    // sur TMDB, puis une résolution par titre via le catalogue Cinemeta.
                    val seriesId = imdbId?.takeIf { it.matches(Regex("tt\\d+")) }
                        ?: tmdbId?.let { imdbIdFromTmdb(it, anime.tag == "Film") }
                        ?: resolveImdbIdByTitle(anime)
                        ?: tmdbId?.let { "tmdb:$it" }
                    val (contentId, releaseSeason) = fr.nekotv.SeparateSeasons.release(seriesId, episode?.seasonNumber ?: 1)
                    if (contentId == null) {
                        crashLog("Torrentio", "Impossible de résoudre un ID pour ${anime.title} — Torrentio ne peut pas résoudre ce contenu", null)
                        return@withContext emptyList()
                    }

                    // The IMDb title's official name is a valid release title too: a localized card
                    // ("… : Le retour") must not reject the English release of the same title.
                    val titled = if (anime.tag == "Série" && contentId.startsWith("tt"))
                        cinemetaName(contentId)?.let { anime.copy(aliases = anime.aliases + it) } ?: anime else anime
                    // Which edition: the series' first year and the episode's air year (official list).
                    val firstYear = anime.firstAired?.take(4)?.toIntOrNull() ?: anime.year
                    val airYear = episode?.let { ep -> fr.nekotv.SeriesCanon.cachedFor(anime)?.videos
                        ?.firstOrNull { it.season == ep.seasonNumber && it.episode == ep.number }?.released?.take(4)?.toIntOrNull() }
                    val configuredUrl = if (prefs != null) manifestUrl(prefs) else DEFAULT_TORRENTIO_MANIFEST_URL
                    val typePath = if (anime.tag == "Film") "movie" else "series"
                    val idPath = if (anime.tag == "Film") {
                        contentId
                    } else {
                        val ep = episode?.number ?: 1
                        "$contentId:$releaseSeason:$ep"
                    }

                    // Plusieurs extensions à la fois (l'adresse choisie d'abord, puis les plus fiables) :
                    // une instance morte ne prive plus des torrents, les réponses sont fusionnées.
                    TrackerList.ensureLoaded(prefs)
                    val parser = StremioManifestParser(null)
                    val ordered = StremioAddons.order(configuredUrl, StremioAddons.load(prefs))
                    fun query(b: String): List<VideoSource>? {
                        val url = "$b/stream/$typePath/$idPath.json"
                        crashLog("Torrentio", "Requête : $url (imdbId=${imdbId ?: "null"}, tmdbId=${tmdbId ?: "null"}, resolved=$contentId)", null)
                        val request = Request.Builder().url(url).header("User-Agent", "TvSama/1.0").build()
                        val body = runCatching {
                            client.newCall(request).execute().use { response ->
                                if (!response.isSuccessful) { crashLog("Torrentio", "HTTP ${response.code} pour $url", null); null }
                                else response.body?.string()
                            }
                        }.getOrNull()
                        val ok = StremioAddons.answered(body)
                        StremioAddons.record(prefs, b, ok)
                        if (!ok) return null
                        return parser.parseManifest(body!!, includeVo).filterNot { when (anime.tag) {
                            "Film" -> !matchesMovieRelease(anime, it.name) || conflictsWithFilmPart(anime, it.name)
                            "Série" -> conflictsWithSeriesTitle(titled, it.name) || conflictsWithSeriesEdition(it.name, firstYear, airYear, anime.title)
                            else -> false
                        } }
                    }
                    val lists = mutableListOf<List<VideoSource>>()
                    for (group in ordered.chunked(StremioAddons.QUERIED)) {
                        val answers = coroutineScope { group.map { b -> async { query(b) } }.awaitAll() }
                        lists += answers.filterNotNull()
                        if (lists.isNotEmpty()) break
                    }
                    val merged = mergeAddonAnswers(lists)
                    val sources = merged
                    crashLog("Torrentio", "${sources.size} source(s) trouvée(s) pour ${anime.title}", null)

                    sources.filter { it.language in if (includeVo) setOf("VF", "VOSTFR", "VO") else setOf("VF", "VOSTFR") }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    crashLog("Torrentio", "Erreur de parsing : ${e.message}", e)
                    emptyList()
                }
            }

        /**
         * Résout un IMDB ID (ttXXXXXXX) à partir du titre via le catalogue Cinemeta de Stremio.
         * Retourne null si aucun résultat exploitable.
         */
        private val tmdbImdb = java.util.concurrent.ConcurrentHashMap<String, String>()
        private val imdbNames = java.util.concurrent.ConcurrentHashMap<String, String>()

        /** Cinemeta's name for an IMDb series id (cached). */
        private fun cinemetaName(imdbId: String): String? {
            imdbNames[imdbId]?.let { return it }
            return try {
                val request = Request.Builder().url("https://v3-cinemeta.strem.io/meta/series/$imdbId.json")
                    .header("User-Agent", "TvSama/1.0").build()
                client.newCall(request).execute().use { if (it.isSuccessful) it.body?.string() else null }
                    ?.let { JsonParser.parseString(it).asJsonObject.getAsJsonObject("meta")?.get("name")?.asString }
                    ?.takeIf(String::isNotBlank)?.also { imdbNames[imdbId] = it }
            } catch (e: Exception) { null }
        }

        /**
         * TMDb id → IMDb id, exact unlike a title search on a partial card. Wikidata (TMDb
         * properties P4983/P4947) answers reliably; the public TMDb page is a fallback, it
         * rate-limits with 403 after a few requests.
         */
        private fun imdbIdFromTmdb(tmdbId: Int, movie: Boolean): String? {
            val key = "${if (movie) "movie" else "tv"}/$tmdbId"
            tmdbImdb[key]?.let { return it }
            fun fetch(url: String, accept: String? = null): String? = try {
                val request = Request.Builder().url(url).header("User-Agent", "TvSama/1.0 (media player)")
                    .apply { if (accept != null) header("Accept", accept) }.build()
                client.newCall(request).execute().use { if (it.isSuccessful) it.body?.string() else null }
            } catch (e: Exception) { null }
            val property = if (movie) "P4947" else "P4983"
            val sparql = java.net.URLEncoder.encode("SELECT ?imdb WHERE { ?i wdt:$property \"$tmdbId\"; wdt:P345 ?imdb }", "UTF-8")
            val found = fetch("https://query.wikidata.org/sparql?query=$sparql", "application/sparql-results+json")?.let(::imdbFromWikidata)
                ?: fetch("https://www.themoviedb.org/$key")?.let(::imdbFromTmdbPage)
            if (found == null) crashLog("Torrentio", "TMDb → IMDb introuvable pour $key", null)
            return found?.also { tmdbImdb[key] = it }
        }

        internal fun imdbFromWikidata(json: String): String? = runCatching {
            JsonParser.parseString(json).asJsonObject.getAsJsonObject("results").getAsJsonArray("bindings")
                .mapNotNull { it.asJsonObject.getAsJsonObject("imdb")?.get("value")?.asString }
                .distinct().singleOrNull { it.matches(Regex("tt\\d{5,10}")) }
        }.getOrNull()

        internal fun imdbFromTmdbPage(html: String): String? =
            Regex("imdb\\.com/title/(tt\\d{5,10})").find(html)?.groupValues?.get(1)

        private fun cinemetaSearch(title: String, type: String): List<JsonObject>? = try {
            val query = java.net.URLEncoder.encode(title, "UTF-8")
            val url = "https://v3-cinemeta.strem.io/catalog/$type/top/search=$query.json"
            val request = Request.Builder().url(url).header("User-Agent", "TvSama/1.0").build()
            val body = client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) { crashLog("Torrentio", "Cinemeta HTTP ${response.code} pour $title", null); null }
                else response.body?.string()
            }
            body?.takeIf(String::isNotBlank)?.let { JsonParser.parseString(it).asJsonObject.getAsJsonArray("metas") }
                ?.filter { it.isJsonObject }?.map { it.asJsonObject }
        } catch (e: Exception) {
            crashLog("Torrentio", "Erreur Cinemeta pour $title : ${e.message}", e)
            null
        }

        private fun resolveImdbIdByTitle(anime: Anime): String? {
            val type = if (anime.tag == "Film") "movie" else "series"
            val canonical = TitleAliases.canonical(anime.title)
            val first = cinemetaSearch(canonical, type).orEmpty()
            selectCinemetaId(anime, first)?.let { return it }
            // Raw comparison: CatalogIdentity.title() already folds aliases into the canonical title.
            if (canonical.trim().equals(anime.title.trim(), ignoreCase = true)) return singleSameYear(anime, first)
            // A localized card title ("… : Le retour") is not among Cinemeta's English names:
            // search it as displayed and accept a single answer for it.
            return cinemetaSearch(anime.title, type)?.let { selectCinemetaId(anime, it) ?: singleSameYear(anime, it) }
        }

        /** One answer for the card's own title: same year, or (year unknown) a specific title. */
        internal fun singleSameYear(anime: Anime, candidates: List<JsonObject>): String? {
            val year = CatalogIdentity.effectiveYear(anime)
            if (year == null && anime.title.trim().length < 15) return null
            fun JsonObject.string(key: String) = get(key)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            return candidates.singleOrNull()?.takeIf {
                year == null || (it.string("releaseInfo").ifBlank { it.string("year") }).take(4).toIntOrNull() == year
            }?.let { it.string("imdb").ifBlank { it.string("imdb_id") }.ifBlank { it.string("id") } }?.takeIf { it.matches(Regex("tt\\d+")) }
        }

        internal fun selectCinemetaId(anime: Anime, candidates: List<JsonObject>): String? {
            fun JsonObject.string(key: String) = get(key)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            val names = (anime.aliases + anime.localizedTitles.values + TitleAliases.exactVariants(anime.title) + anime.title)
                .map(CatalogIdentity::title).filter(String::isNotBlank).toSet()
            val year = CatalogIdentity.effectiveYear(anime)
            return candidates.filter {
                CatalogIdentity.title(it.string("name")) in names &&
                    (year == null || (it.string("releaseInfo").ifBlank { it.string("year") }).take(4).toIntOrNull() == year)
            }.mapNotNull { it.string("imdb").ifBlank { it.string("id") }.takeIf { id -> id.matches(Regex("tt\\d+")) } }
                .distinct().singleOrNull()
        }

        internal fun conflictsWithFilmPart(anime: Anime, release: String): Boolean {
            val names = listOf(anime.title) + anime.aliases + anime.localizedTitles.values +
                TitleAliases.exactVariants(anime.title)
            val part = Regex("""(?:part(?:ie)?\s+([2-9])|(?:part(?:ie)?\s+)?(ii|iii|iv|v|vi|vii|viii|ix))\b""")
            fun words(value: String) = value.lowercase().replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()
            val title = words(release.lineSequence().firstOrNull().orEmpty())
            return names.map(::words).filter { it.length >= 5 }.any { name ->
                val prefix = "$name "
                title.startsWith(prefix) && part.matchAt(title, prefix.length) != null
            }
        }

        internal fun matchesMovieRelease(anime: Anime, release: String): Boolean {
            fun words(value: String) = Regex("[\\p{L}\\p{N}]+").findAll(value.lowercase())
                .joinToString(" ") { CatalogIdentity.title(it.value) }
            val published = " ${words(release.lineSequence().firstOrNull().orEmpty())} "
            return (listOf(anime.title) + anime.aliases + anime.localizedTitles.values +
                TitleAliases.exactVariants(anime.title)).map(::words)
                .filter { it.length >= 3 }.any { published.contains(" $it ") }
        }

        private val releaseYear = Regex("(?<![0-9])((?:19|20)\\d{2})(?![0-9]|p\\b|i\\b)")
        private val yearRange = Regex("(?<![0-9])((?:19|20)\\d{2})\\s*[-–]\\s*(?:19|20)\\d{2}(?![0-9])")

        /**
         * A release of another series of the same name: Torrentio sometimes files the 2024 "Doctor Who"
         * under the 2005 one. A year written in the release cannot come before the series began nor
         * after the episode aired (one year apart at most); a range ("2005-2022", a complete pack)
         * counts by its first year. Years that belong to the title itself are ignored.
         */
        internal fun conflictsWithSeriesEdition(release: String, firstYear: Int?, airYear: Int?, title: String): Boolean {
            if (firstYear == null) return false
            val own = releaseYear.findAll(title).map { it.value.toInt() }.toSet()
            return release.lineSequence().take(2).any { line ->
                val text = line.substringAfterLast('/').replace(yearRange) { it.groupValues[1] }
                releaseYear.findAll(text).map { it.groupValues[1].toInt() }.filter { it !in own }
                    .any { year -> year < firstYear - 1 || (airYear != null && year > airYear + 1) }
            }
        }

        internal fun conflictsWithSeriesTitle(anime: Anime, release: String): Boolean {
            val titles = (listOf(anime.title) + anime.aliases + anime.localizedTitles.values +
                TitleAliases.exactVariants(anime.title)).map(CatalogIdentity::title).filter { it.length >= 4 }
            val episodeMarker = Regex("(?i)(?<![a-z0-9])s\\d{1,2}e\\d{1,3}(?![a-z0-9])")
            return release.lineSequence().any { line ->
                val file = line.substringAfterLast('/')
                val prefix = episodeMarker.find(file)?.let { file.substring(0, it.range.first) } ?: return@any false
                val words = Regex("\\p{L}{4,}").findAll(prefix).map { it.value.lowercase() }
                    .filterNot { it in setOf("the", "from", "with", "pour", "dans") }.toList()
                words.size >= 2 && titles.none { CatalogIdentity.title(prefix).contains(it) }
            }
        }

        /**
         * Détermine si le manifeste contient au moins une source VF.
         * Appelé pour appliquer la règle "pas de VF = pas de torrent affiché".
         */
        /** Réponses de plusieurs extensions : un même torrent (infoHash, version) n'apparaît qu'une fois. */
        internal fun mergeAddonAnswers(lists: List<List<VideoSource>>): List<VideoSource> =
            lists.flatten().distinctBy { "${TorrentStorage.infoHash(it.url)}|${it.language}|${it.fileIndex}" }

        fun hasVFSources(sources: List<VideoSource>): Boolean =
            sources.any { it.language == "VF" }

        /**
         * Base de données de torrent VF/VO recommandées suivant les critères du
         * manifest Torrentio (fournisseurs, filtre langue française, qualité min 480p).
         * Ces entrées peuvent être ajoutées à l'URL manifeste via le paramètre providers=.
         *
         * Fournisseurs déjà inclus dans le manifest par défaut :
         *   yts, eztv, rarbg, 1337x, thepiratebay, kickasstorrents, torrentgalaxy,
         *   magnetdl, horriblesubs, nyaasi, tokyotosho, anidex, torrent9, nekobt
         *
         * Fournisseurs VF/VO additionnels candidats à l'ajout (à valider individuellement) :
         *   - cpasbien / cpasbienx (films VF)
         *   - t411 / torrent411 (films et séries VF/VO)
         *   - gktorrent (films VF)
         *   - yggtorrent (films et séries VF/VO, nécessite authentification)
         *   - zone-telechargement (films VF)
         *   - extreme-download (films et séries VF)
         *   - french-stream (films et séries VF/VOSTFR)
         *   - wiflix (films et séries VF/VOSTFR)
         *   - papadustream (films et séries VF)
         *   - frenchmanga (VF/VO anime)
         */
    }

    /**
     * Analyse le JSON brut d'un manifeste Torrentio et retourne une liste de VideoSource.
     * Retourne une liste vide si le JSON est invalide.
     */
    fun parseManifest(json: String, includeVo: Boolean = false): List<VideoSource> {
        return try {
            val root = JsonParser.parseString(json).asJsonObject
            val streamsArray = root.getAsJsonArray("streams") ?: return emptyList()
            val sources = mutableListOf<VideoSource>()
            var rejected = 0

            for (i in 0 until streamsArray.size()) {
                try {
                    val stream = streamsArray.get(i).asJsonObject
                    val title = stream.get("title").getAsString()
                    val videoHash = stream.get("infoHash").getAsString()

                    if (videoHash.isBlank()) continue

                    // Trackers publics standard : sans eux, le torrent ne trouve aucun pair
                    // sur les réseaux restrictifs (DHT seul ne suffit pas).
                    val trackers = TrackerList.all()
                    val trackerParams = trackers.joinToString("&") { "tr=$it" }
                    val magnetLink = "magnet:?xt=urn:btih:$videoHash&$trackerParams"

                    // -1 = not published (single-file release): the player then picks the main video file.
                    val fileIndex = stream.get("fileIdx")?.asString?.toIntOrNull() ?: -1
                    val quality = detectQuality(title)
                    val seeders = Regex("👤\\s*([0-9]+)").find(title)?.groupValues?.get(1)?.toIntOrNull() ?: -1
                    val sizeBytes = sizeBytes(title)
                    val offered = versions(title, videoHash, includeVo)
                    // Only the kept ones, one line each; the others are counted (a search lists hundreds,
                    // which pushed every other entry out of Diagnostics and kept the disk busy on the PC).
                    if (offered.isEmpty()) { rejected++; continue }
                    crashLog("Torrentio", "${title.lineSequence().first().take(90)} → ${offered.joinToString { "${it.first}${if (it.second) "" else "?"}" }}", null)
                    for ((language, confirmed) in offered) {
                        sources.add(
                            VideoSource(
                                // An unverified French track is labelled: playback checks the real
                                // audio tracks and records the verdict for the whole release.
                                name = if (confirmed) title else "$title\n$UNVERIFIED_FRENCH_AUDIO",
                                url = magnetLink,
                                language = language,
                                quality = quality,
                                provider = "Torrentio",
                                headers = emptyMap(),
                                subtitles = emptyList(),
                                mimeType = "application/x-bittorrent",
                                fileIndex = fileIndex,
                                seeders = seeders,
                                sizeBytes = sizeBytes
                            )
                        )
                    }
                } catch (_: Exception) {
                    // Ignore les entrées JSON invalides plutôt que de faire planter tout le parsing
                    continue
                }
            }
            if (rejected > 0) crashLog("Torrentio", "$rejected torrent(s) écarté(s) : langue non confirmée", null)

            sources
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Size published by the add-on ("💾 1.75 GB", "💾 319.49 MB"): the episode's file in a pack. */
    internal fun sizeBytes(title: String): Long {
        val match = Regex("💾\\s*([0-9]+(?:[.,][0-9]+)?)\\s*([KMGT])i?B", RegexOption.IGNORE_CASE).find(title) ?: return -1
        val value = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return -1
        val unit = when (match.groupValues[2].uppercase()) { "K" -> 1L shl 10; "M" -> 1L shl 20; "G" -> 1L shl 30; else -> 1L shl 40 }
        return (value * unit).toLong()
    }

    /**
     * Versions a release can serve, each with whether the French track is confirmed.
     * Torrentio puts the release name on the first line and its own metadata
     * ("Dubbed / Multi Audio / Multi Subs / 🇬🇧 / 🇫🇷") on the last line.
     * A verdict recorded from the real tracks of this release always wins.
     */
    internal fun versions(title: String, infoHash: String, includeVo: Boolean): List<Pair<String, Boolean>> {
        TorrentTrackVerdicts.get(infoHash)?.let { verdict ->
            return buildList {
                if (verdict.frenchAudio) add("VF" to true)
                if (verdict.frenchSubtitles && verdict.originalAudio) add("VOSTFR" to true)
                if (isEmpty() && includeVo && verdict.originalAudio) add("VO" to true)
            }
        }
        return when (val language = detectLanguage(title)) {
            "VF", "VOSTFR" -> listOf(language to true)
            "VO" -> if (includeVo) listOf("VO" to true) else emptyList()
            MULTI_AUDIO -> listOf("VF" to false)
            else -> emptyList()
        }
    }

    private fun detectLanguage(title: String): String {
        val lines = title.lineSequence().toList()
        val release = lines.firstOrNull().orEmpty().lowercase()
        val lower = title.lowercase()
        // Torrentio's metadata line (never the release name itself).
        val meta = lines.drop(1).lastOrNull { it.contains("/") || it.contains("\uD83C") }.orEmpty().lowercase()
        // Torrentio appends 🇫🇷 when French is published for the release.
        val frenchFlag = meta.contains("\uD83C\uDDEB\uD83C\uDDF7")
        // Other add-ons (Peerflix…) put the language flags on a line of their own.
        val frenchFlagAnywhere = lines.drop(1).any { it.contains("\uD83C\uDDEB\uD83C\uDDF7") }
        val multiAudio = Regex("multi[ -]?audio").containsMatchIn(lower)
        val dualAudio = Regex("dual[ -]?audio").containsMatchIn(lower)
        val multiSubs = Regex("multi[ -]?subs?|multiple subtitles?").containsMatchIn(lower)
        return when {
            release.contains("vostfr") || release.contains("vo st fr") -> "VOSTFR"
            Regex("(?i)(fansub|sub(?:title)?s?)[._ -]*(fr|french)|(?:fr|french)[._ -]*(fansub|sub(?:title)?s?)").containsMatchIn(release) -> "VOSTFR"
            Regex("(?<![a-z])(vf|vff|vfq|vf2|vfi|truefrench|french|français|francais)(?![a-z])").containsMatchIn(release) -> "VF"
            // French flag with a dubbed/multi-audio release: French audio is published.
            frenchFlag && (multiAudio || meta.contains("dubbed")) && Regex("(?<![a-z])multi(?![a-z])").containsMatchIn(release + " " + meta) -> "VF"
            // French flag on a subtitles-only release (e.g. Erai-raws "Multi Subs / … / 🇫🇷"): VOSTFR.
            frenchFlag && multiSubs && !multiAudio && !dualAudio -> "VOSTFR"
            // Several dubs, languages not published: a candidate the player must confirm.
            multiAudio && !frenchFlag && !meta.contains("\uD83C") -> MULTI_AUDIO
            // MULTi release with a French flag but no "Multi Audio" wording: French audio likely,
            // still to be confirmed by the real tracks at playback.
            frenchFlagAnywhere && !frenchFlag && Regex("(?<![a-z])multi(?![a-z])").containsMatchIn(release) -> MULTI_AUDIO
            multiSubs -> "UNKNOWN"
            Regex("\\b(vo|original|english)\\b").containsMatchIn(lower) -> "VO"
            else -> "UNKNOWN"
        }
    }

    private fun detectQuality(title: String): String {
        val lower = title.lowercase()
        return when {
            Regex("(?<![a-z0-9])4k(?![a-z0-9])").containsMatchIn(lower) || lower.contains("2160p") -> "4K"
            lower.contains("1080p") -> "1080p"
            lower.contains("720p") -> "720p"
            lower.contains("480p") -> "480p"
            lower.contains("360p") -> "360p"
            lower.contains("240p") -> "240p"
            else -> "Non précisée"
        }
    }
}
