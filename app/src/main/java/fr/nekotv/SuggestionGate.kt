package fr.nekotv

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * What no suggestion ("À découvrir", "Rien que pour vous", rows, mixer, similar titles) may push:
 * television formats (talk and music shows, reality, news, daily soaps, wrestling and other
 * sport broadcasts) and regional catalogues (Turkish, Indian…) the viewer never showed interest
 * in. Search and the categories still show everything.
 */
internal object SuggestionGate {
    private val alwaysFormats = setOf(Genres.TALK, Genres.NEWS, Genres.SOAP, Genres.REALITY)
    // A sports or music *film* is a film (Rocky, Bohemian Rhapsody); a series of them is a broadcast.
    private val seriesFormats = setOf(Genres.SPORT, Genres.MUSIC)

    /** Original languages whose catalogues the sites list in bulk but a French viewer rarely asks for. */
    val REGIONAL_LANGUAGES = setOf("tr", "hi", "ta", "te", "ml", "kn", "mr", "bn", "pa", "ur", "gu", "or", "as", "tl", "ne", "si")

    // Broadcasts named by what they are: wrestling, K-pop charts, game and reality shows, daily soaps.
    private val broadcastWords = Regex("(?i)\\b(wwe|aew|nxt|smackdown|wrestlemania|monday night raw|ufc|inkigayo|music bank|m countdown|" +
        "show champion|music core|running man|knowing bros|koh[ -]lanta|secret story|les marseillais|danse avec les stars|" +
        "demain nous appartient|un si grand soleil|ici tout commence|plus belle la vie|les feux de l amour|amour gloire et beaute|" +
        "recep ivedik)\\b")
    private val separators = Regex("[^a-z0-9]+")
    // Short names that are only safe as a whole title ("CID", not "Le Cid").
    private val broadcastTitles = setOf("cid", "crimepatrol", "kumkumbhagya", "anupamaa", "taarakmehtakaooltahchashmah")

    fun isBroadcast(item: Anime): Boolean {
        val genres = Genres.of(item)
        if (genres.any { it in alwaysFormats }) return true
        if (item.tag != "Film" && genres.any { it in seriesFormats }) return true
        val folded = Genres.fold(item.title).replace(separators, " ")
        return broadcastWords.containsMatchIn(folded) || CatalogIdentity.title(item.title).let { it in broadcastTitles }
    }

    /** A regional catalogue is welcome once the viewer has watched or kept something in that language. */
    fun isUnaskedRegional(item: Anime, taste: Taste): Boolean {
        val language = item.originalLanguage?.lowercase() ?: return false
        return language in REGIONAL_LANGUAGES && (taste.languages[language] ?: 0.0) < 0.1
    }

    fun allows(item: Anime, taste: Taste = Taste.EMPTY): Boolean = !isBroadcast(item) && !isUnaskedRegional(item, taste)
}

/**
 * Original language, TMDb genres and votes of the sites' cards, which publish none: found once
 * per title by a TMDb title search, then kept on the device ("tmdb_title_facts"). Used to
 * rank and filter suggestions only; the card itself and its sources are left as they are.
 */
internal object TitleFacts {
    private const val PREFS = "tmdb_title_facts"
    /** [year] fills a card that shows none; [id] (TMDb) only finds the IMDb rating of its page. */
    data class Facts(val language: String?, val genreIds: List<Int>, val votes: Int, val rating: Double, val year: Int? = null, val id: Int = 0)

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun kind(item: Anime) = if (item.tag == "Film") "movie" else "tv"
    internal fun key(item: Anime) = "${kind(item)}|${CatalogIdentity.title(item.title)}|${CatalogIdentity.effectiveYear(item) ?: ""}"

    /** Cards that already say what they are need no lookup. */
    fun needs(item: Anime) = item.provider != "TMDB" && !item.isLiveContent() &&
        (item.originalLanguage == null || item.genres.isEmpty() || CatalogIdentity.effectiveYear(item) == null)

    // "Not found" is written with its day ("-@20441") and tried again a fortnight later: TMDb
    // fills in, and a better title match may find it.
    internal fun encode(facts: Facts?, today: Long = java.time.LocalDate.now().toEpochDay()) = if (facts == null) "-@$today" else
        "${facts.language.orEmpty()}|${facts.genreIds.joinToString(",")}|${facts.votes}|${facts.rating}|${facts.year ?: ""}|${facts.id}"
    internal fun settled(value: String?, today: Long = java.time.LocalDate.now().toEpochDay()): Boolean {
        if (value == null) return false
        // The first entries had four fields, without year nor id: looked up again once.
        if (!value.startsWith("-")) return value.count { it == '|' } >= 5
        val day = value.substringAfter("-@", "").toLongOrNull() ?: return false
        return today - day < 14
    }
    internal fun decode(value: String?): Facts? {
        if (value == null || value.startsWith("-")) return null
        val parts = value.split('|')
        if (parts.size != 4 && parts.size != 6) return null
        return Facts(parts[0].ifBlank { null }, parts[1].split(',').mapNotNull { it.toIntOrNull() }, parts[2].toIntOrNull() ?: 0,
            parts[3].toDoubleOrNull() ?: 0.0, parts.getOrNull(4)?.toIntOrNull(), parts.getOrNull(5)?.toIntOrNull() ?: 0)
    }

    fun known(context: Context, item: Anime): Facts? {
        val prefs = prefs(context)
        decode(prefs.getString(key(item), null))?.let { return it }
        // A card looked up without its year, opened once the site has given it one.
        val year = CatalogIdentity.effectiveYear(item) ?: return null
        return decode(prefs.getString(key(item.copy(year = null, firstAired = null)), null))?.takeIf { it.year == year }
    }

    /** The card as the suggestions see it: its own fields first, TMDb's where it has none. */
    fun apply(item: Anime, facts: Facts?): Anime {
        if (facts == null) return item
        return item.copy(originalLanguage = item.originalLanguage ?: facts.language,
            year = item.year ?: facts.year.takeIf { CatalogIdentity.effectiveYear(item) == null },
            genres = item.genres.ifEmpty { facts.genreIds.flatMap(Genres::ofTmdb).distinct().mapNotNull { Genres.frenchLabel[it] } },
            voteCount = if (item.voteCount > 0) item.voteCount else facts.votes,
            rating = if (item.voteCount > 0) item.rating else facts.rating)
    }
    fun apply(context: Context, item: Anime): Anime = if (needs(item)) apply(item, known(context, item)) else item

    /**
     * Same title: equal, or, for a title of six letters or more with a known year, one letter
     * apart (the sites' transliterations: "Eshref Tek" for "Eşref Tek", "Recep Ivedik" for "Recep İvedik").
     */
    internal fun sameTitle(card: String, result: String, yearKnown: Boolean): Boolean {
        if (card.isEmpty() || result.isEmpty()) return false
        if (card == result) return true
        if (!yearKnown || minOf(card.length, result.length) < 6 || kotlin.math.abs(card.length - result.length) > 1) return false
        return oneEditApart(card, result)
    }
    private fun oneEditApart(a: String, b: String): Boolean {
        var i = 0; var j = 0; var edits = 0
        while (i < a.length && j < b.length) {
            if (a[i] == b[j]) { i++; j++; continue }
            if (++edits > 1) return false
            when {
                a.length > b.length -> i++
                a.length < b.length -> j++
                else -> { i++; j++ }
            }
        }
        return edits + (a.length - i) + (b.length - j) <= 1
    }

    /** The result whose title (French or original) is the card's, the most popular of them. */
    internal fun pick(results: org.json.JSONArray?, item: Anime): Facts? {
        val wanted = CatalogIdentity.title(item.title)
        val year = CatalogIdentity.effectiveYear(item)
        val candidates = (0 until (results?.length() ?: 0)).mapNotNull { results!!.optJSONObject(it) }.filter { result ->
            listOf("title", "name", "original_title", "original_name").any { sameTitle(wanted, CatalogIdentity.title(result.optString(it)), year != null) } &&
                (year == null || result.optString(if (item.tag == "Film") "release_date" else "first_air_date").take(4).toIntOrNull()
                    ?.let { kotlin.math.abs(it - year) <= 1 } != false)
        }
        val best = candidates.maxByOrNull { it.optDouble("popularity", 0.0) } ?: return null
        val ids = best.optJSONArray("genre_ids")
        return Facts(best.optString("original_language").takeIf { it.matches(Regex("[a-z]{2}")) },
            (0 until (ids?.length() ?: 0)).map { ids!!.optInt(it) }.filter { it > 0 },
            best.optInt("vote_count", 0), best.optDouble("vote_average", 0.0), releaseYear(best), best.optInt("id", 0))
    }

    /** The facts of a TMDb movie or TV sheet. */
    internal fun details(sheet: org.json.JSONObject): Facts? {
        if (sheet.optInt("id") <= 0) return null
        val genres = sheet.optJSONArray("genres")
        return Facts(sheet.optString("original_language").takeIf { it.matches(Regex("[a-z]{2}")) },
            (0 until (genres?.length() ?: 0)).mapNotNull { genres!!.optJSONObject(it)?.optInt("id")?.takeIf { id -> id > 0 } },
            sheet.optInt("vote_count", 0), sheet.optDouble("vote_average", 0.0), releaseYear(sheet), sheet.optInt("id", 0))
    }

    private fun releaseYear(result: org.json.JSONObject) =
        (result.optString("release_date").ifBlank { result.optString("first_air_date") }).take(4).toIntOrNull()?.takeIf { it in 1880..2100 }

    /** The TMDb page a card stands for: its own id, otherwise the one its title search found. */
    fun tmdbId(context: Context, item: Anime): Int? = item.tmdbId?.takeIf { it > 0 } ?: known(context, item)?.id?.takeIf { it > 0 }

    /** Looks up, two at a time, the cards never looked up; at most [limit] per call. */
    suspend fun fill(context: Context, items: List<Anime>, limit: Int = 40) = withContext(Dispatchers.IO) {
        val token = tmdbToken()
        if (token.isBlank()) return@withContext
        val prefs = prefs(context)
        val missing = items.filter { needs(it) && !settled(prefs.getString(key(it), null)) }.distinctBy(::key).take(limit)
        if (missing.isEmpty()) return@withContext
        val gate = Semaphore(2)
        coroutineScope {
            missing.map { item -> async { gate.withPermit {
                try {
                    // A card that carries its TMDb id needs no title match: its own sheet answers.
                    val facts = item.tmdbId?.takeIf { it > 0 }?.let { id -> details(getJson("/3/${kind(item)}/$id?language=fr-FR", token)) } ?: run {
                        val year = CatalogIdentity.effectiveYear(item)?.let { if (item.tag == "Film") "&year=$it" else "&first_air_date_year=$it" }.orEmpty()
                        pick(getJson("/3/search/${kind(item)}?language=fr-FR&query=${Uri.encode(item.title)}$year&page=1", token).optJSONArray("results"), item)
                    }
                    prefs.edit().putString(key(item), encode(facts)).apply()
                } catch (e: CancellationException) { throw e } catch (_: Exception) { }
            } } }.awaitAll()
        }
    }
}
