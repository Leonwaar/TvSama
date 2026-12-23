package fr.nekotv

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * "Voir des titres similaires": the same saga, the same director (or creator), the lead actor's
 * best titles and TMDb's "people also loved" — Batman Begins leads to Nolan's other films.
 */
internal class SimilarTitles(context: Context) {
    private val ids = TmdbTitleIds.prefs(context)

    suspend fun rows(anime: Anime): List<ThemedCatalog.Row> = withContext(Dispatchers.IO) {
        val token = tmdbToken()
        if (token.isBlank() || anime.isLiveContent()) return@withContext emptyList()
        val kind = if (anime.tag == "Film") "movie" else "tv"
        val id = anime.tmdbId ?: TmdbTitleIds.resolve(ids, anime.title, kind, CatalogIdentity.effectiveYear(anime), token)
            ?: return@withContext emptyList()
        val details = getJson("/3/$kind/$id?language=fr-FR&append_to_response=credits,recommendations", token)
        val plan = Similar.plan(details, kind)
        val self = setOf(CatalogIdentity.title(anime.title), CatalogIdentity.title(details.optString(if (kind == "movie") "title" else "name")))
        // After a row's own titles, "Voir plus" goes on without end, one page at a time: TMDb's
        // recommendations, its similar titles, then the best-known titles of the same genres.
        val genres = Similar.genres(details)
        fun list(path: String, page: Int, cardKind: String = kind) = Similar.cards(getJson("$path${if ('?' in path) '&' else '?'}language=fr-FR&page=$page", token).optJSONArray("results"), cardKind)
        val recommended: suspend (Int) -> List<Anime> = { list("/3/$kind/$id/recommendations", it) }
        val alikePages: suspend (Int) -> List<Anime> = { list("/3/$kind/$id/similar", it) }
        val sameGenres: suspend (Int) -> List<Anime> = { if (genres.isEmpty()) emptyList() else list("/3/discover/$kind?sort_by=vote_count.desc&with_genres=${genres.joinToString(",")}", it) }
        val anyGenre: suspend (Int) -> List<Anime> = { if (genres.size < 2) emptyList() else list("/3/discover/$kind?sort_by=vote_count.desc&with_genres=${genres.joinToString("|")}", it) }
        fun ThemedCatalog.Row?.endless(vararg sources: suspend (Int) -> List<Anime>) =
            this?.copy(more = SimilarPager(all, sources.toList(), self + all.map { CatalogIdentity.title(it.title) })::page)
        val tail = arrayOf(recommended, alikePages, sameGenres, anyGenre)
        coroutineScope {
            val saga = plan.collection?.let { (collectionId, name) -> async { safely {
                Similar.row("La saga · $name", "Tous les films de la série", Similar.saga(getJson("/3/collection/$collectionId?language=fr-FR", token)), self, sortByVotes = false)
                    .endless(*tail)
            } } }
            val maker = plan.maker?.let { (personId, name, isDirector) -> async { safely {
                val credits = getJson("/3/person/$personId/${if (isDirector) "movie_credits" else "combined_credits"}?language=fr-FR", token)
                Similar.row(if (isDirector) "Réalisé par $name" else "Par $name", if (isDirector) "Les autres films du réalisateur" else "Les autres œuvres du créateur",
                    Similar.made(credits, if (isDirector) "movie" else null), self).endless(*tail)
            } } }
            val actor = plan.actor?.let { (personId, name) -> async { safely {
                Similar.row("Avec $name", "Ses titres les plus marquants", Similar.played(getJson("/3/person/$personId/combined_credits?language=fr-FR", token)), self)
                    .endless(*tail)
            } } }
            val alike = async { Similar.row("Dans le même esprit", "Ceux qui ont aimé ce titre ont aussi aimé", Similar.cards(details.optJSONObject("recommendations")?.optJSONArray("results"), kind), self, sortByVotes = false)
                .endless({ recommended(it + 1) }, alikePages, sameGenres, anyGenre) }
            listOfNotNull(saga, maker, actor, alike).awaitAll().filterNotNull()
        }
    }

    private inline fun safely(block: () -> ThemedCatalog.Row?): ThemedCatalog.Row? =
        try { block() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
}

/** Pure parsing and ranking of TMDb answers (tested without network). */
internal object Similar {
    const val ROW_SIZE = 20

    data class Plan(val collection: Pair<Int, String>?, val maker: Triple<Int, String, Boolean>?, val actor: Pair<Int, String>?)

    fun plan(details: JSONObject, kind: String): Plan {
        val collection = details.optJSONObject("belongs_to_collection")?.let { c ->
            c.optInt("id").takeIf { it > 0 }?.let { it to c.optString("name").removeSuffix(" - Saga").removeSuffix(" - Collection").trim() }
        }
        val credits = details.optJSONObject("credits")
        val crew = credits?.optJSONArray("crew").objects()
        val maker = if (kind == "movie") crew.firstOrNull { it.optString("job") == "Director" }?.let { Triple(it.optInt("id"), it.optString("name"), true) }
            else details.optJSONArray("created_by").objects().firstOrNull()?.let { Triple(it.optInt("id"), it.optString("name"), false) }
        val actor = credits?.optJSONArray("cast").objects().firstOrNull()?.let { it.optInt("id") to it.optString("name") }
        return Plan(collection, maker?.takeIf { it.first > 0 && it.second.isNotBlank() }, actor?.takeIf { it.first > 0 && it.second.isNotBlank() })
    }

    fun saga(collection: JSONObject): List<Anime> =
        cards(collection.optJSONArray("parts"), "movie").sortedBy { it.firstAired ?: "9999" }

    /** Titles directed (movie_credits) or created/written (combined_credits) by the person. */
    fun made(credits: JSONObject, kind: String?): List<Anime> =
        credits.optJSONArray("crew").objects().filter { it.optString("job") in setOf("Director", "Creator", "Writer", "Screenplay", "Novel") }
            .mapNotNull { discoverCard(it, kind ?: it.optString("media_type", "movie")) }

    /** The actor's acclaimed roles, talk shows and cameos aside. */
    fun played(credits: JSONObject): List<Anime> =
        credits.optJSONArray("cast").objects()
            .filter { (it.optInt("order", 99) <= 6 || it.optString("media_type") == "tv") && it.optInt("episode_count", 99) >= 3 }
            .filterNot { it.optJSONArray("genre_ids").let { g -> g != null && (0 until g.length()).any { i -> g.optInt(i) in setOf(10767, 10763, 99) } } }
            .mapNotNull { discoverCard(it, it.optString("media_type", "movie")) }
            .filter { it.voteCount >= 150 }

    // An actor's talk-show visits and award ceremonies are not "titles like this one".
    fun cards(results: JSONArray?, kind: String): List<Anime> = results.objects().mapNotNull { discoverCard(it, kind) }
        .filterNot(SuggestionGate::isBroadcast)

    fun genres(details: JSONObject): List<Int> = details.optJSONArray("genres").objects().map { it.optInt("id") }.filter { it > 0 }.take(3)

    /** A row without the title itself or duplicates, best known first; null when too thin. */
    fun row(title: String, tagline: String, items: List<Anime>, self: Set<String>, sortByVotes: Boolean = true): ThemedCatalog.Row? {
        val clean = items.filter { CatalogIdentity.title(it.title) !in self }.distinctBy { CatalogIdentity.title(it.title) }
            .let { list -> if (sortByVotes) list.sortedByDescending { it.voteCount } else list }
        return if (clean.size < 2) null else ThemedCatalog.Row(null, title, tagline, clean.take(ROW_SIZE), clean)
    }

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
}

/**
 * Endless pages for a similar row: the rest of its own titles in chunks, then each source page
 * after page (an empty or exhausted source hands over to the next). One page per call: nothing
 * is fetched before the viewer scrolls near the end.
 */
internal class SimilarPager(known: List<Anime>, private val sources: List<suspend (Int) -> List<Anime>>, private val exclude: Set<String>,
    private val maxPages: Int = 30) {
    private val rest = known.drop(Similar.ROW_SIZE).chunked(Similar.ROW_SIZE)
    private var source = 0
    private var sourcePage = 0
    private val lock = kotlinx.coroutines.sync.Mutex()

    suspend fun page(n: Int): List<Anime> = lock.withLock {
        if (n in 1..rest.size) return rest[n - 1]
        while (source < sources.size) {
            val next = sourcePage + 1
            val found = try { sources[source](next) } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
            sourcePage = next
            if (found.isEmpty() || next >= maxPages) { source++; sourcePage = 0 }
            val fresh = found.filter { CatalogIdentity.title(it.title) !in exclude }
            if (fresh.isNotEmpty()) return fresh
        }
        emptyList()
    }
}
