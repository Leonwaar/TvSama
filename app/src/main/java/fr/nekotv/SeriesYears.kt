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
import org.json.JSONObject

/**
 * Sites list their series without a year; films have one. The first-air year comes from TMDb,
 * once per title (kept on the device), and only for the series on screen. An exact title match
 * is required: a homonym must not lend its year.
 */
internal object SeriesYears {
    private const val PREFS = "tmdb_series_years"

    fun needs(item: Anime) = item.tag != "Film" && !item.isLiveContent() && CatalogIdentity.effectiveYear(item) == null

    fun cached(context: Context, title: String): Int? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(CatalogIdentity.title(title), 0).takeIf { it > 0 }

    /** The first-air year of the result whose name (French or original) is exactly the title. */
    fun yearIn(search: JSONObject, title: String): Int? {
        val wanted = CatalogIdentity.title(title)
        val results = search.optJSONArray("results") ?: return null
        // Several dated series with this exact name (Doctor Who 1963, 2005, 2024): the card cannot be
        // told apart by its name, so it gets no year rather than the most popular homonym's.
        return (0 until results.length()).mapNotNull { results.optJSONObject(it) }
            .filter { item -> listOf("name", "original_name").any { CatalogIdentity.title(item.optString(it)) == wanted } }
            .mapNotNull { it.optString("first_air_date").take(4).toIntOrNull()?.takeIf { year -> year in 1930..2100 } }
            .distinct().singleOrNull()
    }

    /** Looks up the missing years (two at a time) and reports each one found. */
    suspend fun fill(context: Context, titles: List<String>, onYear: (String, Int) -> Unit) = withContext(Dispatchers.IO) {
        val token = tmdbToken()
        if (token.isBlank()) return@withContext
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val gate = Semaphore(2)
        coroutineScope {
            titles.distinctBy(CatalogIdentity::title).map { title -> async { gate.withPermit {
                val key = CatalogIdentity.title(title)
                val known = prefs.getInt(key, 0)
                val year = if (known != 0) known else try {
                    (yearIn(getJson("/3/search/tv?language=fr-FR&query=${Uri.encode(title)}&page=1", token), title) ?: -1)
                        .also { prefs.edit().putInt(key, it).apply() }
                } catch (e: CancellationException) { throw e } catch (_: Exception) { 0 }
                if (year > 0) withContext(Dispatchers.Main) { onYear(key, year) }
            } } }.awaitAll()
        }
    }
}

/**
 * When each season of a series came out (TMDb), for the season buttons: one request per series,
 * kept on the device a week. Only seasons TMDb numbers like the site get a date.
 */
internal object SeasonDates {
    private const val PREFS = "tmdb_season_dates"
    private const val TTL = 7 * 24 * 60 * 60_000L
    private val memory = BoundedCache<Int, Map<Int, String>>(24)

    internal fun parse(details: JSONObject): Map<Int, String> {
        val seasons = details.optJSONArray("seasons") ?: return emptyMap()
        return (0 until seasons.length()).mapNotNull { seasons.optJSONObject(it) }.mapNotNull { season ->
            val date = season.optString("air_date").takeIf { it.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) } ?: return@mapNotNull null
            season.optInt("season_number", -1).takeIf { it >= 0 }?.let { it to date }
        }.toMap()
    }

    internal fun encode(dates: Map<Int, String>, at: Long) = JSONObject().put("at", at)
        .put("dates", JSONObject(dates.mapKeys { it.key.toString() })).toString()
    internal fun decode(raw: String?, now: Long): Map<Int, String>? = runCatching {
        val root = JSONObject(raw ?: return null)
        if (now - root.optLong("at") !in 0 until TTL) return null
        val dates = root.optJSONObject("dates") ?: return null
        dates.keys().asSequence().mapNotNull { key -> key.toIntOrNull()?.let { it to dates.optString(key) } }.toMap()
    }.getOrNull()

    suspend fun of(context: Context, tmdbId: Int): Map<Int, String> = withContext(Dispatchers.IO) {
        memory[tmdbId]?.let { return@withContext it }
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        decode(prefs.getString(tmdbId.toString(), null), now)?.let { return@withContext it.also { memory[tmdbId] = it } }
        val token = tmdbToken().takeIf { it.isNotBlank() } ?: return@withContext emptyMap()
        try {
            val dates = parse(getJson("/3/tv/$tmdbId?language=fr-FR", token))
            prefs.edit().apply { if (prefs.all.size > 300) clear() }.putString(tmdbId.toString(), encode(dates, now)).apply()
            dates.also { memory[tmdbId] = it }
        } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyMap() }
    }

    /** "Saison 2 · 2009": the year only, so the buttons stay short. */
    fun chip(number: Int, date: String?): String {
        val name = if (number == 0) "Épisodes spéciaux" else "Saison $number"
        val year = date?.take(4)?.takeIf { number > 0 && it.length == 4 }
        return if (year != null) "$name · $year" else name
    }

    /** A season still to come: "Sortie prévue le 12 mars 2027". Nothing for a season already out. */
    fun upcoming(date: String?, today: java.time.LocalDate = java.time.LocalDate.now()): String? {
        val day = runCatching { java.time.LocalDate.parse(date.orEmpty()) }.getOrNull()?.takeIf { it.isAfter(today) } ?: return null
        return "Sortie prévue le " + day.format(java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy", java.util.Locale.FRENCH))
    }
}
