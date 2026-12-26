package fr.nekotv

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder

/**
 * La liste officielle des épisodes d'une série (Cinemeta, catalogue public de Stremio, sans clé) :
 * toutes les saisons, épisodes spéciaux compris (saison 0), avec leurs dates de diffusion.
 *
 * La fiche montre ainsi toutes ses saisons d'un coup, chacune avec son année, et les épisodes
 * spéciaux sont dans la série au lieu de sortir comme des films. Les extensions de torrents
 * numérotent leurs épisodes comme Cinemeta : un spécial listé ici est celui qu'elles servent.
 */
internal object SeriesCanon {
    const val PREFIX = "canon:"
    private const val TTL_MS = 7 * 24 * 60 * 60_000L
    /** Extra numbers a site may give a season (specials numbered after its last episode). */
    private const val SITE_EXTRA_EPISODES = 6

    data class Video(val season: Int, val episode: Int, val name: String, val released: String?, val thumbnail: String?)
    data class Entry(val imdb: String, val name: String, val firstYear: Int?, val lastYear: Int?, val videos: List<Video>) {
        /** The first air date of each season. */
        val seasonDates: Map<Int, String> by lazy {
            videos.filter { it.released != null }.groupBy { it.season }.mapValues { (_, v) -> v.mapNotNull { it.released }.min() }
        }
    }
    data class Candidate(val imdb: String, val name: String, val firstYear: Int?, val lastYear: Int?)

    private val memory = BoundedCache<String, Entry>(8)
    /** "title|year" → imdb, learnt from catalogue searches: a search card rarely carries its IMDb id. */
    private val known = BoundedCache<String, String>(256)
    private val searches = BoundedCache<String, List<Candidate>>(32)

    private val imdbPattern = Regex("tt\\d{5,10}")
    private val trailingYear = Regex("\\s*[-–(\\[]?\\s*(?:19|20)\\d{2}\\s*[)\\]]?\\s*$")
    /** A series' name without the year a site adds to it: "Doctor Who 2005", "Doctor Who (2005)" → doctorwho. */
    fun name(title: String): String = CatalogIdentity.identityTitle(title.replace(trailingYear, "").ifBlank { title })
    private fun key(title: String, year: Int) = "${name(title)}|$year"

    /** "2005–2022", "2023-", "1963–1989", "2024" → first and last year. */
    internal fun years(releaseInfo: String): Pair<Int?, Int?> {
        val found = Regex("(?:19|20)\\d{2}").findAll(releaseInfo).map { it.value.toInt() }.toList()
        return found.firstOrNull() to (if (Regex("[–-]\\s*$").containsMatchIn(releaseInfo.trim())) null else found.lastOrNull())
    }

    internal fun parseSearch(json: String): List<Candidate> = runCatching {
        val metas = JSONObject(json).optJSONArray("metas") ?: return emptyList()
        (0 until metas.length()).mapNotNull(metas::optJSONObject).mapNotNull { meta ->
            val imdb = meta.optString("imdb_id").ifBlank { meta.optString("id") }.takeIf { it.matches(imdbPattern) } ?: return@mapNotNull null
            val (first, last) = years(meta.optString("releaseInfo").ifBlank { meta.optString("year") })
            Candidate(imdb, meta.optString("name").trim(), first, last)
        }
    }.getOrDefault(emptyList())

    internal fun parseMeta(json: String): Entry? = runCatching {
        val meta = JSONObject(json).optJSONObject("meta") ?: return null
        val imdb = meta.optString("imdb_id").ifBlank { meta.optString("id") }.takeIf { it.matches(imdbPattern) } ?: return null
        val (first, last) = years(meta.optString("releaseInfo").ifBlank { meta.optString("year") })
        val list = meta.optJSONArray("videos") ?: JSONArray()
        val videos = (0 until list.length()).mapNotNull(list::optJSONObject).mapNotNull { v ->
            val season = v.optInt("season", -1).takeIf { it >= 0 } ?: return@mapNotNull null
            val episode = v.optInt("episode", v.optInt("number", -1)).takeIf { it > 0 } ?: return@mapNotNull null
            Video(season, episode, v.optString("name").ifBlank { v.optString("title") }.trim(),
                v.optString("released").ifBlank { v.optString("firstAired") }.take(10).takeIf { it.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) },
                v.optString("thumbnail").takeIf { it.startsWith("https://") })
        }.distinctBy { it.season to it.episode }
        Entry(imdb, meta.optString("name").trim(), first, last, videos)
    }.getOrNull()

    /** The one candidate with this name and first year (one year apart at most); none when two could fit. */
    internal fun choose(candidates: List<Candidate>, title: String, year: Int?): Candidate? {
        val wanted = name(title)
        val named = candidates.filter { name(it.name) == wanted }
        return (if (year == null) named else named.filter { c -> c.firstYear?.let { kotlin.math.abs(it - year) <= 1 } == true })
            .distinctBy { it.imdb }.singleOrNull()
    }

    private fun file(context: Context, imdb: String) = File(context.applicationContext.cacheDir, "series_canon/$imdb.json")

    private fun search(title: String, fetch: (String) -> String?): List<Candidate> {
        val wanted = name(title)
        searches[wanted]?.let { return it }
        val found = fetch("${CinemetaMetadata.BASE}/catalog/series/top/search=${URLEncoder.encode(title, "UTF-8")}.json")?.let(::parseSearch)
            ?: return emptyList()
        found.forEach { c -> c.firstYear?.let { y -> (y - 1..y + 1).forEach { known[key(c.name, it)] = c.imdb } } }
        return found.also { searches[wanted] = it }
    }

    /** The list of [imdb]: memory, then the device (a week), then Cinemeta. */
    fun entry(context: Context, imdb: String, fetch: (String) -> String? = CinemetaMetadata::fetch, now: Long = System.currentTimeMillis()): Entry? {
        memory[imdb]?.let { return it }
        val cached = file(context, imdb)
        if (cached.isFile && now - cached.lastModified() in 0 until TTL_MS) {
            runCatching { parseMeta(cached.readText()) }.getOrNull()?.let { memory[imdb] = it; return it }
        }
        val body = fetch("${CinemetaMetadata.BASE}/meta/series/$imdb.json")
        val parsed = body?.let(::parseMeta)
        if (parsed == null) {
            // Offline: last week's list is better than none.
            return runCatching { parseMeta(cached.readText()) }.getOrNull()?.also { memory[imdb] = it }
        }
        runCatching { cached.parentFile?.mkdirs(); cached.writeText(body) }
        cached.parentFile?.listFiles()?.takeIf { it.size > 40 }?.sortedBy { it.lastModified() }?.take(10)?.forEach { it.delete() }
        memory[imdb] = parsed
        return parsed
    }

    private fun imdbOf(anime: Anime): String? = CatalogIdentity.imdbId(anime.imdbId)?.takeIf { it.matches(imdbPattern) }
        ?: CatalogIdentity.effectiveYear(anime)?.let { known[key(anime.title, it)] }

    /** The list of this series, found by its IMDb id or, failing that, by its exact name and year. */
    suspend fun forSeries(context: Context, anime: Anime, fetch: (String) -> String? = CinemetaMetadata::fetch): Entry? = withContext(Dispatchers.IO) {
        if (anime.tag == "Film" || anime.isLiveContent() || anime.title.isBlank()) return@withContext null
        try {
            val searched = CatalogIdentity.seriesTitle(anime.title).replace(trailingYear, "").ifBlank { anime.title }
            val imdb = imdbOf(anime) ?: choose(search(searched, fetch), anime.title, CatalogIdentity.effectiveYear(anime))?.imdb
                ?: return@withContext null
            entry(context, imdb, fetch)
        } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    }

    /** Already known, without waiting for the network: for the search grid. */
    fun cachedFor(anime: Anime): Entry? = imdbOf(anime)?.let { memory[it] }

    /**
     * At the start of a search: the lists of the series named exactly like the query (three at most),
     * so that the results can tell the homonyms apart and put the specials back into their series.
     */
    suspend fun prefetch(context: Context, query: String, fetch: (String) -> String? = CinemetaMetadata::fetch) = withContext(Dispatchers.IO) {
        if (query.trim().length < 3) return@withContext
        try {
            val wanted = name(query)
            val named = search(query.trim(), fetch).filter { name(it.name) == wanted }.take(3)
            coroutineScope { named.map { async { runCatching { entry(context, it.imdb, fetch) }.getOrNull() } }.awaitAll() }
        } catch (e: CancellationException) { throw e } catch (_: Exception) { }
    }

    /**
     * Adds the episodes the sites did not publish (whole seasons, the specials), so that every season
     * shows at once. Only when the sites number their seasons like the list: a site that counts its
     * episodes from the first one (absolute numbering) keeps its own structure, never a mix of both.
     * Specials are added only when no site published a season 0 (sites number them their own way).
     */
    fun complete(anime: Anime, entry: Entry?, today: String = java.time.LocalDate.now().toString()): Anime {
        if (entry == null || anime.tag == "Film" || anime.isLiveContent()) return anime
        val counts = entry.videos.groupingBy { it.season }.eachCount()
        val consistent = anime.episodes.filter { it.seasonNumber > 0 }.groupBy { it.seasonNumber }.all { (season, episodes) ->
            val count = counts[season] ?: return@all false
            episodes.maxOf { it.number } <= count + SITE_EXTRA_EPISODES
        }
        if (!consistent) return anime
        // The list's still for each episode a site published without one (specials keep the sites' numbering).
        val stills = entry.videos.filter { it.season > 0 && !it.thumbnail.isNullOrBlank() }.associate { (it.season to it.episode) to it.thumbnail!! }
        val illustrated = anime.episodes.map { ep ->
            if (ep.poster.isNotBlank() || ep.seasonNumber == 0) ep else stills[ep.seasonNumber to ep.number]?.let { ep.copy(poster = it) } ?: ep
        }
        val present = anime.episodes.map { it.seasonNumber to it.number }.toSet()
        val siteSpecials = anime.episodes.any { it.seasonNumber == 0 }
        val added = entry.videos.filter { v ->
            (v.season > 0 || !siteSpecials) && (v.season to v.episode) !in present && (v.released == null || v.released <= today)
        }.map { v ->
            Episode(if (v.season == 0 && v.name.isNotBlank()) v.name else "Épisode ${v.episode}", "", emptyList(),
                "$PREFIX${entry.imdb}:${v.season}:${v.episode}", v.episode, v.season, v.thumbnail.orEmpty(), "UNKNOWN")
        }
        if (added.isEmpty()) return anime.copy(imdbId = anime.imdbId ?: entry.imdb, episodes = illustrated)
        return anime.copy(imdbId = anime.imdbId ?: entry.imdb,
            episodes = (illustrated + added).sortedWith(compareBy<Episode> { it.seasonNumber }.thenBy { it.number }))
    }

    /** "canon:tt0436992:0:12" → (tt0436992, 0, 12). */
    fun parts(episodeId: String): Triple<String, Int, Int>? {
        if (!episodeId.startsWith(PREFIX)) return null
        val (imdb, season, number) = episodeId.removePrefix(PREFIX).split(':').takeIf { it.size == 3 } ?: return null
        return Triple(imdb, season.toIntOrNull() ?: return null, number.toIntOrNull() ?: return null)
    }
}

/**
 * Les épisodes spéciaux que les sites publient comme des films (« Doctor Who : Douce nuit », titre
 * original « Doctor Who: Last Christmas ») : un film dont le titre est le nom d'une série des
 * résultats suivi du nom d'un de ses épisodes, sorti la même année, est cet épisode. Il quitte la
 * liste des films et ses sources servent l'épisode ; le lien est gardé sur l'appareil.
 */
internal object SeriesSpecials {
    private const val PREFS = "series_specials"
    private const val MAX_SERIES = 60

    data class Link(val imdb: String, val season: Int, val episode: Int, val film: Anime)

    private fun day(value: String?) = runCatching { java.time.LocalDate.parse(value.orEmpty().take(10)) }.getOrNull()

    private fun titles(item: Anime) = (listOf(item.title) + item.aliases + item.localizedTitles.values).map(CatalogIdentity::title).filter(String::isNotBlank)

    /**
     * The episode of [series] this film is, if exactly one fits: its title (French or original) is the
     * series' name followed by the episode's name, one year apart at most. Without a name that fits,
     * only a special released that very day (one day apart) when it is the only one that day.
     */
    fun matchFilm(film: Anime, series: Anime, entry: SeriesCanon.Entry): SeriesCanon.Video? {
        if (film.tag != "Film") return null
        val base = SeriesCanon.name(series.title).takeIf { it.length >= 3 } ?: return null
        val rests = titles(film).filter { it.startsWith(base) && it.length > base.length + 2 }.map { it.removePrefix(base) }.toSet()
        if (rests.isEmpty()) return null
        val released = day(film.firstAired)
        val year = film.year ?: released?.year
        fun near(v: SeriesCanon.Video) = year == null || v.released?.take(4)?.toIntOrNull()?.let { kotlin.math.abs(it - year) <= 1 } == true
        val named = entry.videos.filter { v -> v.name.isNotBlank() && CatalogIdentity.title(v.name) in rests && near(v) }
        if (named.isNotEmpty()) return named.singleOrNull()
        released ?: return null
        return entry.videos.filter { v -> v.season == 0 &&
            day(v.released)?.let { kotlin.math.abs(it.toEpochDay() - released.toEpochDay()) <= 1 } == true }.singleOrNull()
    }

    /** Takes the specials out of the films; returns the cards to show and the links found. */
    fun fold(cards: List<Anime>, canon: (Anime) -> SeriesCanon.Entry?): Pair<List<Anime>, List<Link>> {
        val series = cards.filter { it.tag != "Film" && !it.isLiveContent() }.mapNotNull { s -> canon(s)?.let { s to it } }
        if (series.isEmpty()) return cards to emptyList()
        val links = mutableListOf<Link>()
        val kept = cards.filter { card ->
            if (card.tag != "Film") return@filter true
            val found = series.mapNotNull { (s, entry) -> matchFilm(card, s, entry)?.let { Link(entry.imdb, it.season, it.episode, card) } }
            val link = found.singleOrNull() ?: return@filter true
            links += link
            false
        }
        return kept to links
    }

    fun remember(context: Context, links: List<Link>) {
        if (links.isEmpty()) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        links.groupBy { it.imdb }.forEach { (imdb, found) ->
            val root = runCatching { JSONObject(prefs.getString(imdb, "{}") ?: "{}") }.getOrDefault(JSONObject())
            found.forEach { link ->
                root.put("${link.season}:${link.episode}", JSONObject()
                    .put("title", link.film.title).put("year", link.film.year ?: 0).put("tmdb", link.film.tmdbId ?: 0)
                    .put("imdb", link.film.imdbId.orEmpty()).put("date", link.film.firstAired.orEmpty())
                    .put("refs", JSONArray(link.film.references.ifEmpty { listOf(MediaReference(link.film.provider, link.film.id, "Film")) }.map {
                        JSONObject().put("p", it.provider).put("id", it.id)
                    })))
            }
            editor.putString(imdb, root.toString())
        }
        if (prefs.all.size > MAX_SERIES) editor.clear()
        editor.apply()
    }

    /** The film card whose sources serve this special, as remembered. */
    fun film(context: Context, imdb: String, season: Int, episode: Int): Anime? = runCatching {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(imdb, null) ?: return null
        val item = JSONObject(raw).optJSONObject("$season:$episode") ?: return null
        val refs = item.optJSONArray("refs") ?: return null
        val references = (0 until refs.length()).mapNotNull(refs::optJSONObject).map { MediaReference(it.optString("p"), it.optString("id"), "Film") }
            .filter { it.provider.isNotBlank() && it.id.isNotBlank() }
        val first = references.firstOrNull() ?: return null
        Anime(item.optString("title"), "Film", listOf(Episode("Film", "", emptyList(), first.id, 1, 1)), first.id,
            year = item.optInt("year").takeIf { it > 0 }, provider = first.provider, references = references,
            imdbId = item.optString("imdb").takeIf { it.startsWith("tt") }, tmdbId = item.optInt("tmdb").takeIf { it > 0 },
            firstAired = item.optString("date").takeIf { it.isNotBlank() })
    }.getOrNull()
}

/**
 * Les résultats de recherche d'un nom porté par plusieurs séries : une carte sans année ni identifiant
 * IMDb (fiche vide d'un catalogue, ou page de site non datée) ne peut pas dire de quelle série elle est.
 * Quand des homonymes datés sont là, elle est retirée : ses sources sont retrouvées à l'ouverture de
 * la bonne fiche, qui vérifie l'année de chaque site. Les cartes affichent leur période de diffusion
 * (« 2005 – 2022 ») quand la fiche ou la liste officielle la connaît.
 */
internal object SeriesEditions {
    fun tidy(cards: List<Anime>): List<Anime> {
        fun series(it: Anime) = it.tag != "Film" && !it.isLiveContent()
        val dated = cards.filter { series(it) && CatalogIdentity.effectiveYear(it) != null }
            .groupBy { "${it.tag}|${SeriesCanon.name(it.title)}" }
        return cards.filterNot { card ->
            series(card) && CatalogIdentity.effectiveYear(card) == null && CatalogIdentity.imdbId(card.imdbId) == null &&
                dated["${card.tag}|${SeriesCanon.name(card.title)}"].orEmpty().isNotEmpty()
        }
    }

    /** The search cards whose name another series card also bears: they show their year in the title. */
    fun homonyms(cards: List<Anime>): Set<String> = cards.filter { it.tag != "Film" && !it.isLiveContent() }
        .groupBy { SeriesCanon.name(it.title) }.filterValues { it.size > 1 }.keys

    /** "2005 – 2022" for a series that ended, "2024" otherwise. */
    fun period(anime: Anime): String? {
        val first = CatalogIdentity.effectiveYear(anime) ?: return null
        val last = if (anime.tag == "Film" || anime.isLiveContent()) null
            else (anime.lastAired?.take(4)?.toIntOrNull() ?: SeriesCanon.cachedFor(anime)?.lastYear)?.takeIf { it > first }
        return if (last != null) "$first – $last" else "$first"
    }
}
