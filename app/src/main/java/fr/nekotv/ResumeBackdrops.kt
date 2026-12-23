package fr.nekotv

import android.content.Context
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
 * Landscape images for the Reprendre cards. A poster cut to 16:9 shows only its top (titles and
 * faces cut off), so the TMDb backdrop is used: the one saved with the title, otherwise looked up
 * once per title and kept on the device. Without one, the card shows the whole poster.
 */
internal object ResumeBackdrops {
    private const val PREFS = "tmdb_backdrops"
    private const val NONE = "-"

    fun key(item: Anime) = "${item.tag}|${CatalogIdentity.title(item.title)}|${CatalogIdentity.effectiveYear(item) ?: ""}"

    /** A landscape image already known for this title, or null. */
    fun known(context: Context, item: Anime): String? = item.banner.takeIf { it.startsWith("http") }
        ?: context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(key(item), null)?.takeIf { it.startsWith("https://") }

    fun backdropIn(details: JSONObject): String? =
        details.optString("backdrop_path").takeIf { it.startsWith("/") }?.let { "https://image.tmdb.org/t/p/w780$it" }

    private fun needs(context: Context, item: Anime): Boolean = !item.isLiveContent() && item.tag != "Flux personnel" &&
        known(context, item) == null &&
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(key(item), null) != NONE

    /** Looks up the missing backdrops, two at a time, and reports each one found. */
    suspend fun fill(context: Context, items: List<Anime>, onFound: (String, String) -> Unit) = withContext(Dispatchers.IO) {
        val token = tmdbToken()
        if (token.isBlank()) return@withContext
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ids = TmdbTitleIds.prefs(context)
        val gate = Semaphore(2)
        coroutineScope {
            items.filter { needs(context, it) }.distinctBy(::key).take(40).map { item -> async { gate.withPermit {
                val kind = if (item.tag == "Film") "movie" else "tv"
                val found = try {
                    val id = item.tmdbId?.takeIf { it > 0 }
                        ?: TmdbTitleIds.resolve(ids, CatalogIdentity.numberedBase(item.title), kind, CatalogIdentity.effectiveYear(item), token)
                    id?.let { backdropIn(getJson("/3/$kind/$it?language=fr-FR", token)) }
                } catch (e: CancellationException) { throw e } catch (_: Exception) { return@withPermit }
                prefs.edit().putString(key(item), found ?: NONE).apply()
                if (found != null) withContext(Dispatchers.Main) { onFound(key(item), found) }
            } } }.awaitAll()
        }
    }
}
