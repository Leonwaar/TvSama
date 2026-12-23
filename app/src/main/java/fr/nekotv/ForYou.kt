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
import kotlin.math.exp
import kotlin.math.ln

/**
 * "Rien que pour vous": what people who loved the titles you watched, kept in "Ma liste" or
 * downloaded also loved (TMDb recommendations), voted on by all of those titles at once, and
 * kept only when they are widely acclaimed. Other genres are welcome: the profile decides, not
 * the style.
 */
internal object ForYou {
    const val TITLE = "Rien que pour vous"

    /** A title the viewer showed real interest in. */
    data class Seed(val title: String, val tag: String, val year: Int?, val tmdbId: Int?, val weight: Double)

    private const val HALF_LIFE_DAYS = 60.0
    private fun decay(at: Long, now: Long) =
        if (at <= 0) 0.5 else exp(-ln(2.0) * ((now - at).coerceAtLeast(0) / 86_400_000.0) / HALF_LIFE_DAYS)

    /**
     * Watched (more when finished), listed and downloaded titles, newest first by weight. Clicks
     * alone are not enough: opening a card is not liking it.
     */
    fun seeds(history: List<SavedPlayback>, favorites: List<Anime>, events: List<TasteProfile.Event>,
        now: Long = System.currentTimeMillis(), limit: Int = 12): List<Seed> {
        val byTitle = LinkedHashMap<String, Seed>()
        fun add(title: String, tag: String, year: Int?, tmdbId: Int?, weight: Double) {
            if (title.isBlank() || weight <= 0) return
            val key = CatalogIdentity.title(title)
            val old = byTitle[key]
            byTitle[key] = if (old == null) Seed(title, tag, year, tmdbId, weight)
                else old.copy(weight = old.weight + weight, year = old.year ?: year, tmdbId = old.tmdbId ?: tmdbId)
        }
        history.filterNot { it.anime.isLiveContent() || it.anime.isAnimeTitle() }.forEach { entry ->
            val done = if (entry.duration > 0) (entry.position.toDouble() / entry.duration).coerceIn(0.0, 1.0) else 0.3
            add(entry.anime.title, entry.anime.tag, CatalogIdentity.effectiveYear(entry.anime), entry.anime.tmdbId,
                (1.5 + 1.5 * done) * decay(entry.updatedAt, now))
        }
        favorites.filterNot { it.isLiveContent() || it.isAnimeTitle() }.forEach {
            add(it.title, it.tag, CatalogIdentity.effectiveYear(it), it.tmdbId, 2.5)
        }
        events.filter { it.signal in setOf("WATCH", "FAVORITE", "DOWNLOAD") && "animation" !in it.genres.map(String::lowercase) }
            .forEach { add(it.title, it.tag, it.year, null, (TasteProfile.Signal.entries.firstOrNull { s -> s.name == it.signal }?.weight ?: 1.0) * decay(it.at, now)) }
        return byTitle.values.sortedByDescending { it.weight }.take(limit)
    }

    /** True for an acclaimed title: high average on many votes (series collect fewer votes). */
    fun isBanger(item: Anime, relaxed: Boolean = false): Boolean {
        val minRating = if (relaxed) 6.8 else 7.2
        val minVotes = when { item.tag == "Film" && relaxed -> 500; item.tag == "Film" -> 1500; relaxed -> 150; else -> 400 }
        return item.rating >= minRating && item.voteCount >= minVotes
    }

    /**
     * Ranks the recommendations: a title proposed by several of the viewer's titles, high in
     * their lists, comes first; then its acclaim. Known titles, anime, kids and music are left out.
     */
    fun rank(recommended: List<Pair<Seed, List<Anime>>>, known: Set<String>, taste: Taste = Taste.EMPTY): List<Anime> {
        val votes = HashMap<String, Double>()
        val cards = LinkedHashMap<String, Anime>()
        recommended.forEach { (seed, list) ->
            list.forEachIndexed { index, item ->
                val key = CatalogIdentity.title(item.title)
                votes[key] = (votes[key] ?: 0.0) + seed.weight * (1.0 - index / 40.0).coerceAtLeast(.2)
                cards.putIfAbsent(key, item)
            }
        }
        val pool = cards.filter { (key, item) ->
            key !in known && !item.isAnimeTitle() && Genres.of(item).none { it == Genres.KIDS || it == Genres.MUSIC } &&
                SuggestionGate.allows(item, taste)
        }.values.toList()
        val strict = pool.filter { isBanger(it) }
        val chosen = if (strict.size >= 15) strict else pool.filter { isBanger(it, relaxed = true) }
        val top = votes.values.maxOrNull()?.takeIf { it > 0 } ?: 1.0
        fun score(item: Anime): Double {
            val consensus = (votes[CatalogIdentity.title(item.title)] ?: 0.0) / top
            return .5 * consensus + .4 * ThemeRanker.bayes(item) + .1 * taste.strength * taste.affinity(Genres.of(item))
        }
        // Varied on purpose: never a whole row of the same genre.
        return ThemeRanker.diversify(chosen, ::score)
    }

    /** "D'après Interstellar, Breaking Bad et 4 autres titres". */
    fun reason(seeds: List<Seed>): String = when (seeds.size) {
        0 -> "Selon vos goûts"
        1 -> "D'après ${seeds[0].title}"
        2 -> "D'après ${seeds[0].title} et ${seeds[1].title}"
        else -> "D'après ${seeds[0].title}, ${seeds[1].title} et ${seeds.size - 2} autre${if (seeds.size > 3) "s" else ""} titre${if (seeds.size > 3) "s" else ""}"
    }
}

/** Loads "Rien que pour vous" from TMDb: ids of the viewer's titles, then their recommendations. */
internal class ForYouCatalog(context: Context) {
    private val ids = context.applicationContext.getSharedPreferences("tmdb_title_ids", Context.MODE_PRIVATE)
    private val lowResource = runCatching { LowResourceDevice.isLowResource(context.applicationContext) }.getOrDefault(false)

    suspend fun row(history: List<SavedPlayback>, favorites: List<Anime>, events: List<TasteProfile.Event>, taste: Taste): ThemedCatalog.Row? =
        withContext(Dispatchers.IO) {
            val token = tmdbToken()
            if (token.isBlank()) return@withContext null
            val seeds = ForYou.seeds(history, favorites, events, limit = if (lowResource) 8 else 12)
            if (seeds.isEmpty()) return@withContext null
            val gate = Semaphore(if (lowResource) 2 else 4)
            val recommended = coroutineScope {
                seeds.map { seed -> async { gate.withPermit { seed to safely { recommendations(seed, token) } } } }.awaitAll()
            }.filter { it.second.isNotEmpty() }
            val known = (history.map { it.anime.title } + favorites.map { it.title } + events.filter { it.signal != "CLICK" }.map { it.title })
                .map(CatalogIdentity::title).toSet()
            val ranked = ForYou.rank(recommended, known, taste)
            if (ranked.size < 6) return@withContext null
            ThemedCatalog.Row(null, ForYou.TITLE, ForYou.reason(recommended.map { it.first }), ranked.take(ThemedCatalog.PRELOADED), ranked)
        }

    private fun recommendations(seed: ForYou.Seed, token: String): List<Anime> {
        val kind = if (seed.tag == "Film") "movie" else "tv"
        val id = seed.tmdbId ?: resolve(seed, kind, token) ?: return emptyList()
        fun list(endpoint: String) = getJson("/3/$kind/$id/$endpoint?language=fr-FR&page=1", token).optJSONArray("results")?.let { results ->
            (0 until results.length()).mapNotNull { results.optJSONObject(it)?.let { item -> discoverCard(item, kind) } }
        }.orEmpty()
        return list("recommendations").ifEmpty { list("similar") }
    }

    private fun resolve(seed: ForYou.Seed, kind: String, token: String): Int? = TmdbTitleIds.resolve(ids, seed.title, kind, seed.year, token)

    private inline fun safely(block: () -> List<Anime>): List<Anime> =
        try { block() } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
}

/** TMDb ids of site titles, found once by title and year, then kept (prefs "tmdb_title_ids"). */
internal object TmdbTitleIds {
    fun prefs(context: Context) = context.applicationContext.getSharedPreferences("tmdb_title_ids", Context.MODE_PRIVATE)

    fun resolve(ids: android.content.SharedPreferences, title: String, kind: String, year: Int?, token: String): Int? {
        val key = "$kind|${CatalogIdentity.title(title)}|${year ?: ""}"
        ids.getInt(key, 0).takeIf { it != 0 }?.let { return it.takeIf { id -> id > 0 } }
        val yearParam = year?.let { if (kind == "movie") "&year=$it" else "&first_air_date_year=$it" }.orEmpty()
        val results = getJson("/3/search/$kind?language=fr-FR&query=${Uri.encode(title)}$yearParam&page=1", token).optJSONArray("results")
        val wanted = CatalogIdentity.title(title)
        val candidates = (0 until (results?.length() ?: 0)).mapNotNull { results!!.optJSONObject(it) }
        val match = candidates.firstOrNull { item ->
            listOf("title", "name", "original_title", "original_name").any { CatalogIdentity.title(item.optString(it)) == wanted }
        } ?: candidates.firstOrNull()?.takeIf { year != null }
        val id = match?.optInt("id")?.takeIf { it > 0 } ?: -1
        ids.edit().putInt(key, id).apply()
        return id.takeIf { it > 0 }
    }
}
