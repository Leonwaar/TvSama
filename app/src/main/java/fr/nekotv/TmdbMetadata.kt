package fr.nekotv

import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate

/** Optional TMDB enrichment. Missing or invalid credentials leave provider data unchanged. */
suspend fun enrichWithTmdb(anime: Anime): Anime = withContext(Dispatchers.IO) {
    val token = tmdbToken()
    if (anime.title.isBlank()) return@withContext anime
    // No usable TMDb key (revoked, expired, never set): Cinemeta fills the card instead.
    if (token.isBlank()) return@withContext CinemetaMetadata.enrich(anime)
    try {
        val kind = if (anime.tag == "Film") "movie" else "tv"
        // A card from TMDb itself (release rows) already names its entry: no title search.
        val id = anime.tmdbId?.takeIf { it > 0 && anime.provider in listOf("TMDB", "AlloCiné") } ?: run {
            val search = getJson("/3/search/$kind?query=${Uri.encode(anime.title)}&language=fr-FR&include_adult=false", token)
            val result = search.optJSONArray("results")?.let { selectTmdbResult(anime, it) } ?: return@withContext anime
            result.optInt("id").takeIf { it > 0 } ?: return@withContext anime
        }
        // Films: release dates too, in the same request (home release, see onlyInCinemas).
        val details = getJson("/3/$kind/$id?language=fr-FR&append_to_response=external_ids,alternative_titles,translations" +
            if (kind == "movie") ",release_dates" else "", token)
        val dateKey = if (kind == "movie") "release_date" else "first_air_date"
        val firstAired = details.optString(dateKey).takeIf { it.isNotBlank() }
        val lastAired = details.optString("last_air_date").takeIf { it.isNotBlank() }
        val translated = details.optJSONObject("translations")?.optJSONArray("translations")?.let { array ->
            (0 until array.length()).mapNotNull { index ->
                val entry = array.optJSONObject(index) ?: return@mapNotNull null
                val code = entry.optString("iso_639_1")
                val value = entry.optJSONObject("data")?.optString(if (kind == "movie") "title" else "name").orEmpty()
                if (code in listOf("fr", "en", "ja") && value.isNotBlank()) code to value else null
            }.toMap()
        }.orEmpty()
        val localized = mapOf(
            "fr" to details.optString(if (kind == "movie") "title" else "name"),
            "original" to details.optString(if (kind == "movie") "original_title" else "original_name")
        ) + translated
        anime.copy(
            tmdbId = id,
            originalLanguage = details.optString("original_language").takeIf { it.matches(Regex("[a-z]{2}")) } ?: anime.originalLanguage,
            poster = anime.poster.ifBlank { image(details.optString("poster_path")) },
            banner = anime.banner.ifBlank { image(details.optString("backdrop_path")) },
            // Keep a French synopsis already known; otherwise TMDb's fr-FR overview (or its
            // French translation entry); only then the provider's original-language text.
            description = SynopsisResolver.frenchOverview(anime)
                ?: details.optString("overview").trim().takeIf { it.isNotBlank() && SynopsisResolver.isFrench(it) }
                ?: frenchTranslationOverview(details)
                ?: SynopsisResolver.stripLegacyPrefix(anime.description),
            year = anime.year ?: firstAired?.take(4)?.toIntOrNull(),
            genres = if (anime.genres.isEmpty()) details.optJSONArray("genres")?.orEmptyStrings().orEmpty() else anime.genres,
            imdbId = anime.imdbId ?: (details.optJSONObject("external_ids")?.optString("imdb_id") ?: details.optString("imdb_id")).takeIf { it.startsWith("tt") },
            firstAired = preciseReleaseDate(anime.firstAired, firstAired),
            lastAired = anime.lastAired ?: lastAired,
            endDate = anime.endDate ?: lastAired,
            status = anime.status ?: normalizedStatus(details.optString("status")),
            metadataUrl = anime.metadataUrl ?: "https://www.themoviedb.org/$kind/$id",
            runtimeMinutes = anime.runtimeMinutes ?: details.optInt("runtime").takeIf { kind == "movie" && it > 0 },
            homeRelease = if (kind == "movie") firstHomeRelease(details.optJSONObject("release_dates")) ?: anime.homeRelease else anime.homeRelease
            , localizedTitles = anime.localizedTitles.mergeTitles(localized)
            ,aliases = (anime.aliases + listOf("title", "name", "original_title", "original_name").map { details.optString(it) } +
                details.optJSONObject("alternative_titles")?.let { root -> root.optJSONArray("titles") ?: root.optJSONArray("results") }?.let { array ->
                    (0 until array.length()).map { array.getJSONObject(it).optString("title") }
                }.orEmpty() + details.optJSONObject("translations")?.optJSONArray("translations")?.let { array ->
                    (0 until array.length()).map { array.getJSONObject(it) }.filter { it.optString("iso_639_1") in listOf("fr", "en", "ja") }
                        .mapNotNull { it.optJSONObject("data") }.map { it.optString(if (kind == "movie") "title" else "name") }
                }.orEmpty()).filter { it.isNotBlank() }.distinct()
        )
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // TMDb down or refusing: the same details from Cinemeta rather than a bare card.
        CinemetaMetadata.enrich(anime)
    }
}

/**
 * Earliest digital (4), disc (5) or TV (6) release in any country, "yyyy-MM-dd"; "" when TMDb
 * lists release dates but none of those; null when it lists none at all.
 */
internal fun firstHomeRelease(releaseDates: JSONObject?): String? {
    val countries = releaseDates?.optJSONArray("results") ?: return null
    if (countries.length() == 0) return null
    val dates = (0 until countries.length()).flatMap { index ->
        val entries = countries.optJSONObject(index)?.optJSONArray("release_dates") ?: return@flatMap emptyList()
        (0 until entries.length()).mapNotNull { entries.optJSONObject(it) }
            .filter { it.optInt("type") in 4..6 }
            .mapNotNull { it.optString("release_date").take(10).takeIf { date -> date.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) } }
    }
    return dates.minOrNull() ?: ""
}

internal fun getJson(path: String, token: String): JSONObject {
    val connection = (URL("https://api.themoviedb.org$path" + if (token.count { it == '.' } < 2) "&api_key=${Uri.encode(token)}" else "").openConnection() as HttpURLConnection).apply {
        connectTimeout = 5000
        readTimeout = 7000
        setRequestProperty("Accept", "application/json")
        if (token.count { it == '.' } >= 2) setRequestProperty("Authorization", "Bearer $token")
    }
    return try {
        if (connection.responseCode == HttpURLConnection.HTTP_UNAUTHORIZED) TmdbAccess.refused(token)
        check(connection.responseCode == HttpURLConnection.HTTP_OK)
        JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
    } finally {
        connection.disconnect()
    }
}

private fun JSONArray.orEmptyStrings(): List<String> = (0 until length()).mapNotNull { index ->
    optJSONObject(index)?.optString("name")?.takeIf { it.isNotBlank() }
}

private fun image(path: String): String = path.takeIf { it.startsWith("/") }?.let {
    "https://image.tmdb.org/t/p/w780$it"
}.orEmpty()

private fun seriesStatus(value: String): String? = when (value) {
    "Returning Series" -> "En cours"
    "Ended", "Canceled" -> "Terminée"
    "Planned", "In Production", "Pilot" -> "À venir"
    else -> null
}

private fun normalizedStatus(value: String): String? = when (value) {
    "Returning Series" -> "en_cours"
    "Ended", "Canceled" -> "terminee"
    "Planned", "In Production", "Pilot" -> "a_venir"
    else -> "inconnu"
}
internal fun tmdbToken(): String = TmdbAccess.usable(listOf(BuildConfig.TMDB_READ_TOKEN,
    runCatching { com.streamflixreborn.streamflix.utils.UserPreferences.tmdbApiKey.orEmpty() }.getOrDefault("")))

/**
 * A key TMDb refuses (401: revoked or expired) is set aside for a day instead of being sent with
 * every card and search: fiches then keep the sites' own details, the cinema rows fall back to
 * AlloCiné, and a key typed in the settings takes over if there is one.
 */
internal object TmdbAccess {
    internal const val REST_MS = 24 * 60 * 60_000L
    private val refusedUntil = java.util.concurrent.ConcurrentHashMap<String, Long>()

    fun usable(candidates: List<String>, now: Long = System.currentTimeMillis()): String =
        candidates.map(String::trim).filter(String::isNotBlank).distinct().firstOrNull { (refusedUntil[it] ?: 0L) <= now }.orEmpty()

    fun refused(token: String, now: Long = System.currentTimeMillis()) { refusedUntil[token.trim()] = now + REST_MS }

    internal fun resetForTests() = refusedUntil.clear()
}

/** Fetches movie release feeds without coupling the UI to a provider implementation. */
internal suspend fun tmdbReleaseRows(region: String = "FR", language: String = "fr"): Map<String, List<Anime>> = withContext(Dispatchers.IO) {
    val token = tmdbToken()
    if (token.isBlank()) return@withContext emptyMap()
    try {
        val locale = "${language.lowercase()}-${region.uppercase()}"
        val today = java.time.LocalDate.now()
        val end = today.plusDays(7)
        val raw = listOf("now_playing", "upcoming").flatMap { endpoint ->
            val data = getJson("/3/movie/$endpoint?language=$locale&region=${region.uppercase()}&include_adult=false&page=1", token)
            (0 until (data.optJSONArray("results")?.length() ?: 0)).mapNotNull { data.optJSONArray("results")?.optJSONObject(it) }
        }.distinctBy { it.optInt("id") }
        val items = raw.mapNotNull { item ->
            val id = item.optInt("id").takeIf { it > 0 } ?: return@mapNotNull null
            val date = item.optString("release_date").takeIf { it.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) } ?: return@mapNotNull null
            val title = item.optString("title").ifBlank { item.optString("original_title") }.trim()
            val poster = item.optString("poster_path").takeIf { it.startsWith("/") }?.let { "https://image.tmdb.org/t/p/w500$it" } ?: return@mapNotNull null
            if (title.isBlank() || item.optBoolean("adult", false)) return@mapNotNull null
            Anime(title, "Film", emptyList(), "tmdb:$id", poster, year = date.take(4).toIntOrNull(),
                firstAired = date, banner = item.optString("backdrop_path").takeIf { it.startsWith("/") }?.let { "https://image.tmdb.org/t/p/w780$it" }.orEmpty(),
                rating = item.optDouble("vote_average", 0.0), voteCount = item.optInt("vote_count", 0), popularity = item.optDouble("popularity", 0.0),
                provider = "TMDB", tmdbId = id, originalLanguage = item.optString("original_language").ifBlank { null },
                localizedTitles = mapOf("$language" to title, "original" to item.optString("original_title").ifBlank { title }))
        }
        val rows = CinemaReleaseRanking.partition(items, today, CinemaReleasesManager.MAX_PER_ROW)
        // Recent films and series everyone talks about, beyond the cinemas: two small requests,
        // and the cinema rows stand without them.
        val trending = listOf("movie", "tv").map { kind ->
            runCatching {
                val results = getJson("/3/trending/$kind/week?language=$locale", token).optJSONArray("results")
                (0 until (results?.length() ?: 0)).mapNotNull { results?.optJSONObject(it)?.let { item -> discoverCard(item, kind) } }
            }.getOrElse { if (it is CancellationException) throw it else emptyList() }
        }
        val known = rows.values.flatten().map { CatalogIdentity.title(it.title) }.toSet()
        mapOf("week" to rows[CinemaReleaseRanking.Row.WEEK].orEmpty(),
            "now" to rows[CinemaReleaseRanking.Row.NOW].orEmpty(),
            "upcoming" to rows[CinemaReleaseRanking.Row.UPCOMING].orEmpty(),
            "recent" to CinemaReleaseRanking.recent(trending[0], trending[1], today, known))
    } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyMap() }
}

internal suspend fun cataloguePopularity(query: String): Map<String, Double> = withContext(Dispatchers.IO) {
    val token = tmdbToken()
    if (token.isBlank()) return@withContext CinemetaMetadata.popularity(query)
    try {
        val paths = if (query.isNotBlank()) listOf("/3/search/multi?query=${Uri.encode(query)}&language=fr-FR&include_adult=false")
            else listOf("/3/trending/all/week?language=fr-FR")
        val scores = mutableMapOf<String, Double>()
        for (path in paths) {
            val results = getJson(path, token).optJSONArray("results") ?: continue
            for (i in 0 until results.length()) {
                val item = results.getJSONObject(i)
                for (field in listOf("title", "name", "original_title", "original_name")) {
                    val title = CatalogIdentity.title(item.optString(field))
                    if (title.isNotBlank()) scores[title] = item.optDouble("popularity", 0.0)
                }
            }
        }
        scores
    } catch (e: CancellationException) { throw e }
    catch (_: Exception) { CinemetaMetadata.popularity(query) }
}

internal fun rankCatalogue(items: List<Anime>, query: String, popularity: Map<String, Double> = emptyMap()): List<Anime> {
    fun fold(value: String): String = searchFold(value)
    fun tokens(value: String): List<String> = fold(value).split(' ').filter(String::isNotBlank)
    fun fuzzySim(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + cost)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1])
                d[i][j] = minOf(d[i][j], d[i - 2][j - 2] + cost)
        }
        return 1.0 - d[a.length][b.length].toDouble() / maxOf(a.length, b.length)
    }
    val queryYear = CatalogIdentity.titleYear(query)
    val wantedFull = fold(query)
    val wantedBase = if (queryYear != null) fold(query.replace(Regex("\\b$queryYear\\b"), " ")) else wantedFull
    val wanted = wantedBase.ifBlank { wantedFull }
    val wantedTokens = wanted.split(' ').filter(String::isNotBlank)
    val wantedKey = CatalogIdentity.title(wanted)
    val queryAliasKeys = (TitleAliases.variants(query) + TitleAliases.variants(wanted))
        .map(::fold).filter(String::isNotBlank).toSet()

    fun titleFields(item: Anime): List<String> = buildList {
        add(item.title)
        addAll(item.aliases)
        addAll(item.localizedTitles.values)
        (listOf(item.title) + item.aliases + item.localizedTitles.values).forEach { value ->
            addAll(TitleAliases.variants(value))
        }
    }.filter(String::isNotBlank).distinct()

    fun popularityOf(item: Anime): Double {
        if (popularity.isEmpty()) return item.popularity
        return titleFields(item).flatMap { value ->
            listOf(CatalogIdentity.title(value), CatalogIdentity.identityTitle(value))
        }.mapNotNull { popularity[it] }.maxOrNull() ?: item.popularity
    }

    fun relevance(item: Anime): Int {
        if (wantedFull.isBlank()) return 0
        val fields = titleFields(item)
        val foldedTitles = fields.map(::fold)
        val titleKeys = fields.flatMap { value ->
            listOf(CatalogIdentity.title(value), CatalogIdentity.identityTitle(value))
        }.toSet()
        val exact = foldedTitles.any { it == wanted || it == wantedFull } ||
            (wantedKey.isNotBlank() && wantedKey in titleKeys) ||
            foldedTitles.any { it in queryAliasKeys }
        val baseScore = when {
            exact -> 700
            foldedTitles.any { value -> wantedTokens.all { it in value.split(' ') } } -> 600
            foldedTitles.any { it.startsWith(wanted) } -> 500
            foldedTitles.any { it.contains(wanted) } -> 400
            wantedTokens.isNotEmpty() && wantedTokens.all { qTok ->
                foldedTitles.any { title -> title.split(' ').any { tTok ->
                    tTok == qTok || (qTok.length >= 4 && tTok.length >= 4 && fuzzySim(qTok, tTok) >= 0.78)
                } }
            } -> 380
            wantedTokens.isNotEmpty() && tokens(item.genres.joinToString(" ")).let { genreTokens ->
                wantedTokens.all { wantedToken -> genreTokens.any { it == wantedToken || it.startsWith(wantedToken) } }
            } -> 300
            wantedTokens.isNotEmpty() && fold(item.description).let { description -> wantedTokens.all { it in description } } -> 200
            else -> 0
        }
        val itemYear = CatalogIdentity.effectiveYear(item)
        val yearBoost = when {
            queryYear == null -> 0
            itemYear == queryYear -> 500
            itemYear != null && kotlin.math.abs(itemYear - queryYear) == 1 -> 200
            else -> 0
        }
        return baseScore + yearBoost
    }
    // Comparator selectors run on every comparison. Relevance performs alias expansion
    // and fuzzy matching, so calculate it once per card before sorting the catalogue.
    data class Ranked(val item: Anime, val relevance: Int, val popularity: Double, val providerCount: Int)
    return items.map { item -> Ranked(item, relevance(item), popularityOf(item), item.references.map { it.provider }.distinct().size) }
        .sortedWith(compareByDescending<Ranked> { it.relevance }
            .thenByDescending { it.popularity }
            .thenByDescending { it.providerCount })
        .map { it.item }
}

private val foldMarks = Regex("\\p{M}")
private val foldSeparators = Regex("[^a-z0-9]+")
private val folded = java.util.concurrent.ConcurrentHashMap<String, String>()

/** Lower case, no accents, words split by single spaces. Short values (titles) are remembered. */
internal fun searchFold(value: String): String {
    if (value.length <= 160) folded[value]?.let { return it }
    val result = java.text.Normalizer.normalize(value.lowercase(), java.text.Normalizer.Form.NFD)
        .replace(foldMarks, "").replace(foldSeparators, " ").trim()
    if (value.length <= 160) { if (folded.size >= 4096) folded.clear(); folded[value] = result }
    return result
}

/** What a search gate needs from the query alone: worked out once per query, not once per card. */
private class CatalogueQuery(val query: String) {
    val rawWanted = searchFold(query).split(' ').filter(String::isNotBlank)
    val queryYear = CatalogIdentity.titleYear(query)
    val wanted = if (queryYear != null) {
        val withoutYear = rawWanted.filterNot { it == queryYear.toString() }
        if (withoutYear.isEmpty()) rawWanted else withoutYear
    } else rawWanted
    val foldedBaseQuery = wanted.joinToString("")
    val aliasMatchKeys = (TitleAliases.variants(query) + TitleAliases.variants(wanted.joinToString(" ")))
        .map(::searchFold).filter(String::isNotBlank).toSet()
    // A recognised work (Saiki, Demon Slayer, etc.) is a complete title, not a prefix being
    // typed: "Saiki" must not match "Saikin Yatotta Maid" through a longer word.
    val recognisedWork = TitleAliases.exactVariants(query).isNotEmpty()
}
@Volatile private var lastCatalogueQuery: CatalogueQuery? = null

/** Search-result gate: unrelated popular cards must never be shown for a non-empty query. */
internal fun isCatalogueMatch(item: Anime, query: String): Boolean {
    val parts = lastCatalogueQuery?.takeIf { it.query == query } ?: CatalogueQuery(query).also { lastCatalogueQuery = it }
    val rawWanted = parts.rawWanted
    if (rawWanted.isEmpty()) return true
    val queryYear = parts.queryYear
    val wanted = parts.wanted
    val foldedBaseQuery = parts.foldedBaseQuery
    val aliasMatchKeys = parts.aliasMatchKeys
    val fold = ::searchFold
    val titles = (listOf(item.title) + item.aliases + item.localizedTitles.values +
        (listOf(item.title) + item.aliases + item.localizedTitles.values).flatMap(TitleAliases::exactVariants))
        .map(fold).filter(String::isNotBlank)
    val recognisedWork = parts.recognisedWork
    fun prefixExtension(qTok: String, tTok: String) = recognisedWork && tTok.length > qTok.length && tTok.startsWith(qTok)
    fun compactMatch(title: String): Boolean {
        val compact = title.replace(" ", "")
        if (!recognisedWork) return compact.contains(foldedBaseQuery)
        // Joined words ("spider man" ~ "spiderman") must start and end on word boundaries.
        val boundaries = title.split(' ').filter(String::isNotBlank).runningFold(0) { at, token -> at + token.length }.toSet()
        var from = compact.indexOf(foldedBaseQuery)
        while (from >= 0) {
            if (from in boundaries && from + foldedBaseQuery.length in boundaries) return true
            from = compact.indexOf(foldedBaseQuery, from + 1)
        }
        return false
    }
    val titleMatch = titles.any { title ->
        val tTokens = title.split(' ').filter(String::isNotBlank)
        wanted.all { it in tTokens } ||
            compactMatch(title) ||
            title in aliasMatchKeys ||
            wanted.all { qTok -> tTokens.any { tTok -> tTok == qTok || (qTok.length >= 4 && tTok.length >= 4 &&
                !prefixExtension(qTok, tTok) && TitleAliases.similarity(qTok, tTok, atLeast = 0.78) >= 0.78) } }
    }
    // Mentions in a synopsis must not turn unrelated works into search results for that title.
    if (recognisedWork && !titleMatch) return false
    val genreTokens = fold(item.genres.joinToString(" ")).split(' ').filter(String::isNotBlank)
    val genreMatch = wanted.all { wantedToken -> genreTokens.any { it == wantedToken || it.startsWith(wantedToken) } }
    // The synopsis is folded only when neither the title nor a genre matched (the costly case is rare).
    val textMatch = titleMatch || genreMatch || fold(item.description).let { description -> wanted.all { it in description } }
    if (!textMatch) return false
    if (queryYear != null && wanted != rawWanted) {
        val itemYear = CatalogIdentity.effectiveYear(item)
        if (itemYear != null && kotlin.math.abs(itemYear - queryYear) > 1 && !titles.any { it.contains(queryYear.toString()) }) {
            return true // Still keep other editions available for user choice; ranking places exact year #1.
        }
    }
    return true
}

internal fun selectTmdbResult(anime: Anime, results: JSONArray): JSONObject? {
    val names = (anime.aliases + anime.title).map(CatalogIdentity::title).filter(String::isNotBlank).toSet()
    val movie = anime.tag == "Film"
    return (0 until results.length()).mapNotNull { results.optJSONObject(it) }.filter { candidate ->
        val year = candidate.optString(if (movie) "release_date" else "first_air_date").take(4).toIntOrNull()
        (anime.year == null || year == null || kotlin.math.abs(year - anime.year) <= 1) &&
            listOf(if (movie) "title" else "name", if (movie) "original_title" else "original_name")
                .any { CatalogIdentity.title(candidate.optString(it)) in names }
    }.distinctBy { it.optInt("id") }.singleOrNull()
}

/** Overview of TMDb's `translations` entry for French, when the fr-FR details have none. */
internal fun frenchTranslationOverview(details: JSONObject): String? =
    details.optJSONObject("translations")?.optJSONArray("translations")?.let { array ->
        (0 until array.length()).mapNotNull { array.optJSONObject(it) }
            .filter { it.optString("iso_639_1") == "fr" }
            .sortedByDescending { it.optString("iso_3166_1") == "FR" }
            .firstNotNullOfOrNull { it.optJSONObject("data")?.optString("overview")?.trim()?.takeIf(String::isNotBlank) }
    }
