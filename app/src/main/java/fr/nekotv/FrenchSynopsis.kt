package fr.nekotv

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.streamflixreborn.streamflix.utils.NetworkClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.util.concurrent.TimeUnit

/**
 * French synopsis for titles whose metadata only came in English/Japanese (TVmaze, anime
 * sites) when no TMDb API key is built in: TMDb's public fr-FR search page carries the
 * French overview on each result card, so one anonymous request is enough.
 */
internal object FrenchSynopsis {
    private val cache = BoundedCache<String, String>(300)
    private val client by lazy { NetworkClient.default.newBuilder().callTimeout(8, TimeUnit.SECONDS).build() }

    private fun key(anime: Anime) = "${anime.tag}|${CatalogIdentity.title(anime.title)}|${CatalogIdentity.effectiveYear(anime)}"

    fun cached(anime: Anime): String? = cache[key(anime)]?.takeIf { it.isNotBlank() }

    suspend fun find(anime: Anime): String? = withContext(Dispatchers.IO) {
        val key = key(anime)
        cache[key]?.let { return@withContext it.ifBlank { null } }
        val kind = if (anime.tag == "Film") "movie" else "tv"
        val queries = (listOf(anime.title) + anime.localizedTitles.values + anime.aliases)
            .map { it.trim() }.filter { it.length >= 2 }.distinctBy(CatalogIdentity::title).take(2)
        for (query in queries) {
            try {
                val url = "https://www.themoviedb.org/search/$kind?query=${android.net.Uri.encode(query)}&language=fr-FR"
                val html = client.newCall(Request.Builder().url(url).header("Accept-Language", "fr-FR,fr;q=0.9").build()).execute().use { response ->
                    if (!response.isSuccessful) null else response.body?.string()
                } ?: continue
                pick(html, anime)?.let { cache[key] = it; return@withContext it }
            } catch (e: CancellationException) { throw e } catch (_: Exception) { }
        }
        cache[key] = ""
        null
    }

    /** Best matching result card's French overview: same title (or alias) and a compatible year. */
    internal fun pick(html: String, anime: Anime): String? {
        val wanted = (listOf(anime.title) + anime.localizedTitles.values + anime.aliases)
            .map(CatalogIdentity::title).filter { it.isNotBlank() }.toSet()
        if (wanted.isEmpty()) return null
        val year = CatalogIdentity.effectiveYear(anime)
        return Jsoup.parse(html).select(".media-card-list [data-object-id]").mapNotNull { card ->
            val h2 = card.selectFirst("h2") ?: return@mapNotNull null
            val names = listOfNotNull(h2.selectFirst("span")?.text(), h2.text()) +
                h2.select("span.font-light").map { it.text().trim().removeSurrounding("(", ")") }
            val titles = names.map(CatalogIdentity::title).filter { it.isNotBlank() }
            val cardYear = CatalogIdentity.titleYear(card.selectFirst(".release_date")?.text().orEmpty())
            if (year != null && cardYear != null && kotlin.math.abs(year - cardYear) > 1) return@mapNotNull null
            val exact = titles.any { it in wanted }
            val prefix = titles.any { title -> wanted.any { it.length >= 4 && (title.startsWith("$it ") || it.startsWith("$title ")) } }
            val score = (if (exact) 3 else if (prefix) 1 else 0) + when {
                year == null || cardYear == null -> 0
                year == cardYear -> 2
                else -> 1
            }
            if (!exact && !(prefix && year != null && year == cardYear)) return@mapNotNull null
            val overview = SynopsisResolver.clean(card.select("p").joinToString(" ") { it.text() })
            if (overview.length < 40 || !SynopsisResolver.isFrench(overview)) return@mapNotNull null
            score to overview
        }.maxByOrNull { it.first }?.second
    }
}
