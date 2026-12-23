package com.streamflixreborn.streamflix.providers

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.models.Category
import com.streamflixreborn.streamflix.models.Episode
import com.streamflixreborn.streamflix.models.Genre
import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.Season
import com.streamflixreborn.streamflix.models.TvShow
import com.streamflixreborn.streamflix.models.Video
import com.streamflixreborn.streamflix.utils.NetworkClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Purstream: a French single-page site whose public API (`api.<site>/api/v1`) publishes, for
 * each title, HLS playlists on the site's own media host. A "MULTI" playlist carries the French
 * dub and the original audio with French subtitles, so it is offered as VF and as VOSTFR; each
 * is checked against the playlist's own tracks before it is played. The other files ("Source N")
 * redirect outside the media host and are left out.
 */
object PurstreamProvider : TvSamaAnimeProvider("Purstream", "https://purstream.now/") {
    override val animation = false

    private val client by lazy { NetworkClient.default.newBuilder().callTimeout(12, TimeUnit.SECONDS).build() }

    /** One HLS playlist of a title, with the version the site gives it and its episode, if any. */
    internal data class File(val url: String, val quality: String?, val version: String, val season: Int?, val episode: Int?)

    /** A title's sheet: what the detail page needs, and its playlists. */
    internal class Sheet(val id: Int, val type: String, val tmdbId: Int?, val title: String, val overview: String?,
                         val released: String?, val rating: Double?, val genres: List<String>, val poster: String?,
                         val banner: String?, val runtime: Int?, val files: List<File>)

    private val sheets = ConcurrentHashMap<Int, Pair<Long, Sheet>>()

    internal fun apiBase(site: String = baseUrl): String = "https://api.${URI(site).host.removePrefix("www.")}/api/v1/"
    fun movieId(id: Int) = "${baseUrl}movie/$id"
    fun showId(id: Int) = "${baseUrl}serie/$id"
    internal fun internalId(id: String): Int? = Regex("/(?:movie|serie)/(\\d+)").find(id.substringBefore('#'))?.groupValues?.get(1)?.toIntOrNull()
    private fun parameters(id: String) = id.substringAfter('#', "").split('&').mapNotNull { part ->
        part.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] }
    }.toMap()

    private fun JsonObject.text(name: String) = get(name)?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotBlank() && it != "null" }
    private fun JsonObject.int(name: String) = text(name)?.toIntOrNull()
    private fun JsonElement?.obj() = this?.takeIf { it.isJsonObject }?.asJsonObject
    private fun JsonElement?.array() = this?.takeIf { it.isJsonArray }?.asJsonArray
    private fun https(value: String?) = value?.toHttpUrlOrNull()?.takeIf { it.isHttps }?.toString()

    /** A catalogue or search card. */
    internal fun card(item: JsonObject): AppAdapter.Item? {
        val id = item.int("id")?.takeIf { it > 0 } ?: return null
        val title = item.text("title") ?: return null
        val released = item.text("release_date")?.take(10)
        val poster = https(item.text("large_poster_path"))
        val banner = https(item.text("wallpaper_poster_path") ?: item.text("small_poster_path"))
        return when (item.text("type")) {
            "movie" -> Movie(movieId(id), title, released = released, runtime = item.int("runtime"), poster = poster, banner = banner)
            "tv" -> TvShow(showId(id), title, released = released, poster = poster, banner = banner)
            else -> null
        }
    }

    internal fun cards(items: JsonElement?): List<AppAdapter.Item> =
        items.array()?.mapNotNull { it.obj()?.let(::card) }.orEmpty().distinctBy { (it as? Movie)?.id ?: (it as TvShow).id }

    /** `pulse | 1080p | MULTI` → quality and version; the sheet's own code when the label has none (1 VF, 2 VOSTFR, 3 MULTI). */
    internal fun file(item: JsonObject, sheetLanguage: Int?): File? {
        val url = https(item.text("url"))?.takeIf { it.substringBefore('?').endsWith(".m3u8", true) } ?: return null
        val label = item.text("name").orEmpty()
        val version = Regex("(?i)\\b(MULTI|VOSTFR|VF)\\b").findAll(label).lastOrNull()?.value?.uppercase()
            ?: when (sheetLanguage) { 1 -> "VF"; 2 -> "VOSTFR"; 3 -> "MULTI"; else -> return null }
        val quality = Regex("(\\d{3,4})\\s*p", RegexOption.IGNORE_CASE).find(label)?.groupValues?.get(1)?.let { "${it}p" }
        val episode = Regex("/S(\\d{1,3})/E(\\d{1,4})/", RegexOption.IGNORE_CASE).find(url)
        return File(url, quality, version, episode?.groupValues?.get(1)?.toIntOrNull(), episode?.groupValues?.get(2)?.toIntOrNull())
    }

    internal fun sheet(root: JsonObject): Sheet? {
        val item = root.get("data").obj()?.get("items").obj() ?: return null
        val id = item.int("id") ?: return null
        val language = item.int("lang")
        val rating = item.get("note").obj()?.get("tmdb").obj()?.int("average")?.takeIf { it > 0 }?.let { it / 10.0 }
        val posters = item.get("posters").obj()
        return Sheet(id, item.text("type") ?: return null, item.int("tmdbId")?.takeIf { it > 0 }, item.text("title") ?: return null,
            item.text("overview"), item.text("releaseDate")?.let { Regex("\\d{4}").find(it)?.value }, rating,
            item.get("categories").array()?.mapNotNull { it.obj()?.text("name") }.orEmpty(),
            https(posters?.text("large")), https(posters?.text("wallpaper") ?: posters?.text("small")),
            item.get("runtime").obj()?.int("minutes"),
            item.get("urls").array()?.mapNotNull { it.obj()?.let { file -> file(file, language) } }.orEmpty().distinctBy { it.url })
    }

    private suspend fun json(path: String): JsonObject = withContext(Dispatchers.IO) {
        client.newCall(Request.Builder().url(apiBase() + path).header("User-Agent", USER_AGENT).header("Accept", "application/json").build())
            .execute().use { response ->
                val body = response.body?.string().orEmpty()
                check(!com.streamflixreborn.streamflix.utils.SourceWebSession.protectedPage(body)) { "$name : validation de sécurité requise" }
                check(response.isSuccessful) { "$name : HTTP ${response.code}" }
                JsonParser.parseString(body).obj() ?: error("$name : réponse illisible")
            }
    }

    private suspend fun sheet(id: String): Sheet {
        val key = internalId(id) ?: error("$name : identifiant invalide")
        sheets[key]?.takeIf { System.currentTimeMillis() - it.first < 30 * 60_000L }?.let { return it.second }
        val loaded = sheet(json("media/$key/sheet")) ?: error("$name : fiche illisible")
        // A series sheet holds every episode: a few are kept, never the whole catalogue.
        if (sheets.size >= 24) sheets.clear()
        sheets[key] = System.currentTimeMillis() to loaded
        return loaded
    }

    private suspend fun catalogue(types: String, page: Int) =
        cards(json("catalog/movies?page=${page.coerceAtLeast(1)}&sortBy=popular&types=$types&categoriesIds=*&franchisesIds=*")
            .get("data").obj()?.get("items").obj()?.get("data"))

    override suspend fun getHome() = listOf(Category("Films", getMovies(1)), Category("Séries", getTvShows(1)))
    override suspend fun getMovies(page: Int): List<Movie> = catalogue("movie", page).filterIsInstance<Movie>()
    override suspend fun getTvShows(page: Int): List<TvShow> = catalogue("tv", page).filterIsInstance<TvShow>()
    override suspend fun search(query: String, page: Int): List<AppAdapter.Item> {
        if (page > 1 || query.trim().length < 2) return emptyList()
        val items = json("search-bar/search/${URLEncoder.encode(query.trim(), "UTF-8").replace("+", "%20")}")
            .get("data").obj()?.get("items").obj()?.get("movies").obj()?.get("items")
        return cards(items)
    }

    override suspend fun getMovie(id: String): Movie = sheet(id).let { sheet ->
        Movie(movieId(sheet.id), sheet.title, sheet.overview, sheet.released, runtime = sheet.runtime, rating = sheet.rating,
            poster = sheet.poster, banner = sheet.banner, genres = sheet.genres.map { Genre(it, it) })
    }

    /** Seasons that have at least one playlist, in order. */
    internal fun seasons(sheet: Sheet): List<Season> = sheet.files.mapNotNull { it.season }.distinct().sorted()
        .map { Season("${showId(sheet.id)}#s=$it", it, "Saison $it") }

    /** One episode per version: MULTI gives a VF and a VOSTFR episode. */
    internal fun episodes(sheet: Sheet, season: Int): List<Episode> = sheet.files.filter { it.season == season && it.episode != null }
        .flatMap { file -> versions(file.version).map { file.episode!! to it } }.distinct()
        .sortedWith(compareBy({ it.first }, { it.second }))
        .map { (number, version) -> Episode("${showId(sheet.id)}#s=$season&e=$number&v=$version", number, "Épisode $number $version") }

    private fun versions(version: String) = if (version == "MULTI") listOf("VF", "VOSTFR") else listOf(version)

    override suspend fun getTvShow(id: String): TvShow = sheet(id).let { sheet ->
        TvShow(showId(sheet.id), sheet.title, sheet.overview, sheet.released, rating = sheet.rating, poster = sheet.poster,
            banner = sheet.banner, seasons = seasons(sheet), genres = sheet.genres.map { Genre(it, it) })
    }
    override suspend fun getEpisodesBySeason(seasonId: String): List<Episode> {
        val season = parameters(seasonId)["s"]?.toIntOrNull() ?: return emptyList()
        return episodes(sheet(seasonId), season)
    }

    /** Servers of a film, or of one episode in one version. */
    internal fun servers(sheet: Sheet, id: String): List<Video.Server> {
        val parameters = parameters(id)
        val season = parameters["s"]?.toIntOrNull()
        val episode = parameters["e"]?.toIntOrNull()
        val wanted = parameters["v"]
        val files = if (sheet.type == "tv") sheet.files.filter { it.season == season && it.episode == episode } else sheet.files.filter { it.season == null }
        return files.flatMap { file -> versions(file.version).filter { wanted == null || it == wanted }.map { file to it } }
            .map { (file, version) ->
                val label = listOfNotNull(name, file.quality, version).joinToString(" ")
                // The id keeps the file's own version and the one offered: "…/master.m3u8#MULTI/VF".
                Video.Server("${file.url}#${file.version}/$version", label, file.url)
            }.distinctBy { it.id }
    }
    override suspend fun getServers(id: String, videoType: Video.Type) = servers(sheet(id), id)

    /** Audio and subtitle languages declared by an HLS master playlist (ISO codes, lower case). */
    internal data class Tracks(val audio: List<String>, val subtitles: List<String>)
    internal fun tracks(master: String): Tracks {
        val media = master.lineSequence().filter { it.startsWith("#EXT-X-MEDIA:") }.toList()
        fun languages(type: String) = media.filter { it.contains("TYPE=$type") && !it.contains("FORCED=YES") }
            .mapNotNull { Regex("LANGUAGE=\"([^\"]+)\"").find(it)?.groupValues?.get(1)?.lowercase() }.distinct()
        return Tracks(languages("AUDIO"), languages("SUBTITLES"))
    }
    private fun french(tag: String) = tag.substringBefore('-') in setOf("fr", "fre", "fra")

    /**
     * VF needs French audio (or a VF file with a single, undeclared audio track); VOSTFR needs
     * French subtitles and an original audio track (or a VOSTFR file with undeclared audio).
     */
    internal fun confirms(version: String, declared: String, tracks: Tracks): Boolean = when (version) {
        "VF" -> tracks.audio.any(::french) || (declared == "VF" && tracks.audio.isEmpty())
        "VOSTFR" -> tracks.subtitles.any(::french) &&
            (tracks.audio.any { !french(it) } || (declared == "VOSTFR" && tracks.audio.isEmpty()))
        else -> false
    }

    override suspend fun getVideo(server: Video.Server): Video {
        val (declared, version) = server.id.substringAfterLast('#').split('/').takeIf { it.size == 2 }?.let { it[0] to it[1] }
            ?: error("$name : serveur inconnu")
        val master = withContext(Dispatchers.IO) {
            client.newCall(Request.Builder().url(server.src).header("User-Agent", USER_AGENT).build()).execute().use { response ->
                check(response.isSuccessful) { "$name : lecteur HTTP ${response.code}" }
                response.body?.string().orEmpty()
            }
        }
        check(master.trimStart().startsWith("#EXTM3U")) { "$name : liste de lecture invalide" }
        check(confirms(version, declared, tracks(master))) { "$name : version $version non confirmée par les pistes" }
        return Video(server.src, headers = mapOf("User-Agent" to USER_AGENT), type = androidx.media3.common.MimeTypes.APPLICATION_M3U8)
    }
}
