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
        return (0 until results.length()).mapNotNull { results.optJSONObject(it) }
            .filter { item -> listOf("name", "original_name").any { CatalogIdentity.title(item.optString(it)) == wanted } }
            .maxByOrNull { it.optDouble("popularity", 0.0) }
            ?.optString("first_air_date")?.take(4)?.toIntOrNull()?.takeIf { it in 1930..2100 }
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
