package fr.nekotv

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import kotlin.math.ln

/**
 * One TMDb "discover" query. [genres] are all required, [anyGenres] at least one of them;
 * [keywords] are TMDb keyword names, resolved to ids at runtime (any of them).
 */
internal data class DiscoverFilter(
    val genres: Set<Int> = emptySet(), val anyGenres: Set<Int> = emptySet(), val withoutGenres: Set<Int> = emptySet(),
    val keywords: List<String> = emptyList(), val minRating: Double = 6.0, val minVotes: Int = 150,
    val fromYear: Int? = null, val toYear: Int? = null, val yearsBack: Int? = null, val maxRuntime: Int? = null,
    val language: String? = null, val sort: String = "popularity.desc")

/** A home row: catchy French title, a short promise, and what it means for films and series. */
internal data class Theme(val id: String, val title: String, val tagline: String, val movie: DiscoverFilter?, val tv: DiscoverFilter?,
    val mood: Set<String>, val months: Set<Int>? = null) {
    fun inSeason(month: Int) = months == null || month in months
}

internal object Themes {
    private fun m(vararg genres: Int, any: Set<Int> = emptySet(), without: Set<Int> = emptySet(), keywords: List<String> = emptyList(),
        rating: Double = 6.5, votes: Int = 400, from: Int? = null, to: Int? = null, back: Int? = null, runtime: Int? = null,
        language: String? = null, sort: String = "popularity.desc") =
        DiscoverFilter(genres.toSet(), any, without, keywords, rating, votes, from, to, back, runtime, language, sort)
    private fun tv(vararg genres: Int, keywords: List<String> = emptyList(), rating: Double = 7.4, votes: Int = 200,
        back: Int? = null, language: String? = null, sort: String = "popularity.desc", without: Set<Int> = emptySet()) =
        DiscoverFilter(genres.toSet(), withoutGenres = without, keywords = keywords, minRating = rating, minVotes = votes, yearsBack = back, language = language, sort = sort)
    private const val ACTION = 28; private const val ADVENTURE = 12; private const val ANIMATION = 16; private const val COMEDY = 35
    private const val CRIME = 80; private const val DOCUMENTARY = 99; private const val DRAMA = 18; private const val FAMILY = 10751
    private const val FANTASY = 14; private const val HISTORY = 36; private const val HORROR = 27; private const val MUSIC = 10402
    private const val MYSTERY = 9648; private const val ROMANCE = 10749; private const val SCIFI = 878; private const val THRILLER = 53
    private const val WAR = 10752; private const val WESTERN = 37
    private const val TV_ACTION = 10759; private const val TV_SCIFI = 10765; private const val TV_WAR = 10768
    private val g = Genres

    private const val ASIAN_LANGUAGES = "ko|ja|zh|th"
    private val ASIAN_LOVE = listOf("romance", "love", "romantic comedy", "first love", "love triangle")

    val all: List<Theme> = listOf(
        Theme("horror", "Soirée horreur", "À regarder lumières éteintes", m(HORROR, rating = 6.2), null, setOf(g.HORROR)),
        Theme("lovers", "Entre amoureux", "Comédies romantiques pour une soirée à deux", m(ROMANCE, COMEDY, without = setOf(HORROR, THRILLER), rating = 6.4), null, setOf(g.ROMANCE, g.COMEDY)),
        Theme("romance", "Romance", "Des histoires d'amour qui marquent", m(ROMANCE, without = setOf(HORROR, THRILLER, COMEDY), rating = 6.8), tv(DRAMA, keywords = listOf("romance")), setOf(g.ROMANCE)),
        Theme("twist", "Plot Twist", "Vous ne l'aurez pas vu venir",
            m(any = setOf(THRILLER, MYSTERY, SCIFI, DRAMA), keywords = listOf("twist ending", "plot twist"), rating = 7.0, votes = 800), null, setOf(g.THRILLER, g.MYSTERY)),
        Theme("scifi", "Science-fiction", "Futurs possibles et mondes lointains", m(SCIFI, votes = 800), tv(TV_SCIFI, rating = 7.5, votes = 300), setOf(g.SCIFI)),
        Theme("adrenaline", "Action", "Ça explose, ça court, ça ne s'arrête jamais", m(ACTION, rating = 6.6, votes = 1000), tv(TV_ACTION, rating = 7.5, votes = 300), setOf(g.ACTION)),
        Theme("laughs", "Comédies", "Pour décompresser", m(COMEDY, without = setOf(HORROR, DRAMA), votes = 500), tv(COMEDY, rating = 7.5, votes = 300), setOf(g.COMEDY)),
        Theme("frenchcomedy", "Comédies françaises", "Les rires made in France", m(COMEDY, rating = 6.3, votes = 300, language = "fr"), null, setOf(g.COMEDY)),
        Theme("friends", "Entre potes", "Les valeurs sûres quand on est nombreux sur le canapé",
            m(any = setOf(COMEDY, ACTION, ADVENTURE), rating = 7.0, votes = 3000, sort = "vote_count.desc"), null, setOf(g.COMEDY, g.ACTION, g.ADVENTURE)),
        Theme("drama", "Drames", "Des histoires fortes", m(DRAMA, without = setOf(COMEDY, ROMANCE), rating = 7.2, votes = 1000), tv(DRAMA, rating = 7.8, votes = 500), setOf(g.DRAMA)),
        Theme("kdrama", "K-drama", "Les séries coréennes qui font craquer", null,
            tv(DRAMA, rating = 7.2, votes = 30, language = "ko", without = setOf(ANIMATION, TV_ACTION, TV_WAR)), setOf(g.DRAMA, g.ROMANCE)),
        // Love stories only: no sabres, samurai or palace wars (action, war and history are left out).
        Theme("asian", "Dramas asiatiques", "Histoires d'amour venues de Corée, du Japon, de Chine…",
            m(ROMANCE, without = setOf(ANIMATION, ACTION, WAR, HISTORY, HORROR), rating = 6.6, votes = 40, language = ASIAN_LANGUAGES),
            tv(DRAMA, keywords = ASIAN_LOVE, rating = 7.0, votes = 15, language = ASIAN_LANGUAGES, without = setOf(ANIMATION, TV_ACTION, TV_WAR, TV_SCIFI)),
            setOf(g.ROMANCE, g.DRAMA)),
        Theme("korea", "Cinéma coréen", "Thrillers et drames venus de Séoul", m(without = setOf(ANIMATION), rating = 7.0, votes = 300, language = "ko"), null, setOf(g.THRILLER, g.DRAMA)),
        Theme("mystery", "Enquêtes et mystères", "Qui a fait le coup ?", m(MYSTERY, rating = 6.8, votes = 500), tv(MYSTERY, rating = 7.5, votes = 300), setOf(g.MYSTERY, g.CRIME)),
        Theme("crime", "Policiers", "Flics, voyous et zones grises", m(CRIME, rating = 7.0, votes = 1000), tv(CRIME, rating = 7.6, votes = 300), setOf(g.CRIME)),
        Theme("suspense", "Thrillers", "Impossible de décrocher", m(THRILLER, without = setOf(HORROR), rating = 6.8, votes = 800), null, setOf(g.THRILLER)),
        Theme("mindgames", "Thrillers psychologiques", "Rien n'est ce qu'il semble être",
            m(keywords = listOf("psychological thriller"), rating = 7.0, votes = 500), tv(keywords = listOf("psychological thriller")), setOf(g.THRILLER, g.MYSTERY)),
        Theme("killers", "Tueurs en série", "Profilers, traques et suspects",
            m(keywords = listOf("serial killer"), rating = 6.6, votes = 500), tv(keywords = listOf("serial killer")), setOf(g.CRIME, g.THRILLER)),
        Theme("truestory", "Histoires vraies", "La réalité dépasse la fiction",
            m(keywords = listOf("based on true story", "biography"), rating = 7.0, votes = 500), tv(keywords = listOf("based on true story"), rating = 7.5), setOf(g.DRAMA, g.HISTORY)),
        Theme("heist", "Braquages", "Le plan parfait… ou presque", m(keywords = listOf("heist", "bank robbery"), votes = 300), null, setOf(g.CRIME, g.THRILLER)),
        Theme("heroes", "Super-héros", "Des pouvoirs et de grandes responsabilités",
            m(keywords = listOf("superhero", "based on comic"), rating = 6.3, votes = 1000), tv(keywords = listOf("superhero"), rating = 7.3), setOf(g.ACTION, g.SCIFI)),
        Theme("epic", "Aventure", "Des mondes immenses à explorer", m(ADVENTURE, rating = 6.8, votes = 1000), tv(TV_ACTION, rating = 7.5, votes = 300), setOf(g.ADVENTURE)),
        Theme("magic", "Fantastique", "Magie, créatures et royaumes oubliés", m(FANTASY, votes = 800), tv(TV_SCIFI, keywords = listOf("magic")), setOf(g.FANTASY)),
        Theme("time", "Voyages dans le temps", "Un paradoxe temporel, et tout bascule",
            m(keywords = listOf("time travel", "time loop"), votes = 500), tv(keywords = listOf("time travel"), rating = 7.3), setOf(g.SCIFI)),
        Theme("apocalypse", "Fin du monde", "Survivre quand tout s'écroule",
            m(keywords = listOf("post-apocalyptic future", "dystopia", "apocalypse"), rating = 6.3, votes = 500), tv(keywords = listOf("post-apocalyptic future", "dystopia"), rating = 7.3), setOf(g.SCIFI)),
        Theme("war", "Films de guerre", "Au cœur de l'Histoire", m(WAR, rating = 7.0, votes = 800), tv(TV_WAR, rating = 7.5, votes = 150), setOf(g.WAR, g.HISTORY)),
        Theme("docs", "Documentaires", "Apprendre sans s'ennuyer", m(DOCUMENTARY, rating = 7.3, votes = 200), tv(DOCUMENTARY, rating = 7.8, votes = 100), setOf(g.DOCUMENTARY)),
        Theme("family", "Soirée en famille", "Des films à regarder tous ensemble", m(FAMILY, without = setOf(ANIMATION), rating = 6.6, votes = 800), null, setOf(g.FAMILY)),
        Theme("feelgood", "Feel good", "Pour se remonter le moral", m(COMEDY, without = setOf(HORROR, THRILLER, CRIME, DRAMA), rating = 6.8, votes = 800), null, setOf(g.COMEDY)),
        Theme("french", "Cinéma français", "Made in France", m(rating = 7.0, votes = 500, language = "fr"), tv(rating = 7.2, votes = 100, language = "fr"), setOf(g.DRAMA, g.COMEDY)),
        Theme("classics", "Grands classiques", "Ceux qu'il faut avoir vus au moins une fois",
            m(rating = 7.8, votes = 3000, to = 1999, sort = "vote_average.desc"), null, setOf(g.DRAMA)),
        Theme("2000s", "Années 90-2000", "Nostalgie garantie", m(rating = 7.0, votes = 2000, from = 1990, to = 2009), null, setOf(g.ADVENTURE, g.COMEDY)),
        Theme("fresh", "Nouveautés", "Les sorties récentes qui valent le coup", m(rating = 6.5, votes = 150, back = 2), tv(rating = 7.0, votes = 100, back = 2), emptySet()),
        Theme("short", "Films courts", "Moins de 1 h 40, pour ne pas finir trop tard", m(rating = 7.0, votes = 1000, runtime = 100), null, emptySet()),
        Theme("binge", "Séries addictives", "Un épisode, puis un autre…", null, tv(rating = 8.0, votes = 1500, sort = "vote_count.desc"), setOf(g.DRAMA)),
        Theme("christmas", "Films de Noël", "Plaids, chocolat chaud et bons sentiments", m(keywords = listOf("christmas"), rating = 6.0, votes = 200), null, setOf(g.FAMILY, g.COMEDY), months = setOf(12)),
        Theme("halloween", "Halloween", "Citrouilles et sueurs froides", m(keywords = listOf("halloween"), rating = 6.0, votes = 200), null, setOf(g.HORROR), months = setOf(10)),
    )

    fun byId(id: String) = all.firstOrNull { it.id == id }
}

/**
 * Anime (Japanese-style animation), kept out of every suggestion: rows, mixer and "À découvrir".
 * Search, the Animation category and "Reprendre" still show them. Western animation stays.
 */
internal fun Anime.isAnimeTitle(): Boolean {
    val animeSite = provider in FRENCH_ANIME_PROVIDERS || provider.contains("anime", true) ||
        references.any { it.provider in FRENCH_ANIME_PROVIDERS || it.provider.contains("anime", true) }
    if (animeSite) return true
    val folded = genres.map { Genres.fold(it) }
    if (folded.any { it in setOf("anime", "animes", "manga", "shonen", "shounen", "seinen", "shojo", "isekai") }) return true
    val animated = Genres.ANIMATION in Genres.of(this) || tag == "Animation"
    if (animated && originalLanguage in setOf("ja", "ko", "zh")) return true
    // Unknown language: a title the anime aliases know (romaji…) is an anime.
    return animated && originalLanguage == null && runCatching { TitleAliases.exactVariants(title).isNotEmpty() }.getOrDefault(false)
}

/** TMDb genres left out everywhere: musicals (films) and children's series. Family titles stay. */
internal val NO_KIDS_MOVIE = setOf(10402)
internal val NO_KIDS_TV = setOf(10762)

/** Builds the TMDb discover request; pure so the query can be checked without network. */
internal fun discoverPath(kind: String, filter: DiscoverFilter, page: Int, keywordIds: List<Int>, currentYear: Int, language: String = "fr-FR"): String {
    val dateField = if (kind == "tv") "first_air_date" else "primary_release_date"
    val params = linkedMapOf("language" to language, "include_adult" to "false", "sort_by" to filter.sort,
        "vote_average.gte" to filter.minRating.toString(), "vote_count.gte" to filter.minVotes.toString(), "page" to page.toString())
    if (kind == "movie") params["region"] = "FR"
    if (filter.genres.isNotEmpty()) params["with_genres"] = filter.genres.sorted().joinToString(",")
    else if (filter.anyGenres.isNotEmpty()) params["with_genres"] = filter.anyGenres.sorted().joinToString("|")
    // No children's series or musicals in the rows or the mixer.
    val excluded = filter.withoutGenres + (if (kind == "tv") NO_KIDS_TV else NO_KIDS_MOVIE) - filter.genres
    if (excluded.isNotEmpty()) params["without_genres"] = excluded.sorted().joinToString(",")
    if (keywordIds.isNotEmpty()) params["with_keywords"] = keywordIds.distinct().joinToString("|")
    val from = filter.yearsBack?.let { currentYear - it } ?: filter.fromYear
    from?.let { params["$dateField.gte"] = "$it-01-01" }
    filter.toYear?.let { params["$dateField.lte"] = "$it-12-31" }
    // Not yet released titles have no source to play.
    if (filter.toYear == null) params["$dateField.lte"] = java.time.LocalDate.now().toString()
    filter.maxRuntime?.let { params["with_runtime.lte"] = it.toString() }
    filter.language?.let { params["with_original_language"] = it }
    return "/3/discover/$kind?" + params.entries.joinToString("&") { (k, v) -> "$k=${Uri.encode(v, "|,")}" }
}

/** Parses one discover result into a catalogue card opened like the cinema rows (sources searched on open). */
internal fun discoverCard(item: JSONObject, kind: String): Anime? {
    val id = item.optInt("id").takeIf { it > 0 } ?: return null
    if (item.optBoolean("adult", false)) return null
    val title = (if (kind == "tv") item.optString("name") else item.optString("title")).trim()
        .ifBlank { item.optString(if (kind == "tv") "original_name" else "original_title").trim() }
    val poster = item.optString("poster_path").takeIf { it.startsWith("/") }?.let { "https://image.tmdb.org/t/p/w342$it" } ?: return null
    if (title.isBlank()) return null
    val date = item.optString(if (kind == "tv") "first_air_date" else "release_date").takeIf { it.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) }
    val ids = item.optJSONArray("genre_ids")
    val genres = (0 until (ids?.length() ?: 0)).flatMap { Genres.ofTmdb(ids!!.optInt(it)) }.distinct()
        .mapNotNull { Genres.frenchLabel[it] }
    val original = item.optString(if (kind == "tv") "original_name" else "original_title").ifBlank { title }
    return Anime(title, if (kind == "tv") "Série" else "Film", emptyList(), if (kind == "tv") "tmdb:tv:$id" else "tmdb:$id", poster,
        description = item.optString("overview").trim(), year = date?.take(4)?.toIntOrNull(), genres = genres, provider = "TMDB",
        banner = item.optString("backdrop_path").takeIf { it.startsWith("/") }?.let { "https://image.tmdb.org/t/p/w780$it" }.orEmpty(),
        firstAired = date, popularity = item.optDouble("popularity", 0.0), rating = item.optDouble("vote_average", 0.0),
        voteCount = item.optInt("vote_count", 0), tmdbId = id, originalLanguage = item.optString("original_language").ifBlank { null },
        localizedTitles = mapOf("fr" to title, "original" to original))
}

/** Scores a themed card: quality first, then the viewer's taste, with a little per-launch variety. */
internal object ThemeRanker {
    fun bayes(item: Anime, prior: Double = 6.6, weight: Double = 400.0): Double {
        val votes = item.voteCount.coerceAtLeast(0).toDouble()
        val rating = item.rating.takeIf { it.isFinite() }?.coerceIn(0.0, 10.0) ?: 0.0
        return (((rating * votes + prior * weight) / (votes + weight)) - 5.0).div(4.0).coerceIn(0.0, 1.0)
    }
    fun popularity(item: Anime) = (ln(1.0 + item.popularity.coerceAtLeast(0.0)) / ln(501.0)).coerceIn(0.0, 1.0)
    fun jitter(seed: Long, item: Anime): Double {
        var h = seed xor (item.tmdbId ?: item.id.hashCode()).toLong() * -0x61c8864680b583ebL
        h = (h xor (h ushr 31)) * -0x4b47d5b1bd7b0a9bL
        return ((h ushr 11) and 0xFFFF).toDouble() / 0xFFFF
    }

    fun score(item: Anime, taste: Taste, seed: Long): Double {
        val strength = taste.strength
        val genres = Genres.of(item)
        val format = ((if (item.tag == "Film") taste.films else 1 - taste.films) - .5) * .3
        val language = (taste.languages[item.originalLanguage] ?: 0.0) * .3
        val seen = if (CatalogIdentity.title(item.title) in taste.known) .6 else 0.0
        return .45 * bayes(item) + .25 * popularity(item) + strength * (.45 * taste.affinity(genres) + format + language) +
            .15 * jitter(seed, item) - seen
    }

    /** Greedy re-ranking that avoids several near-identical cards in a row (same genres). */
    fun diversify(items: List<Anime>, score: (Anime) -> Double, limit: Int = items.size): List<Anime> {
        val scored = items.associateWith(score)
        val genres = items.associateWith { Genres.of(it) }
        val remaining = items.sortedByDescending { scored[it] }.toMutableList()
        val result = mutableListOf<Anime>()
        while (remaining.isNotEmpty() && result.size < limit) {
            val recent = result.takeLast(3)
            val next = remaining.take(24).maxByOrNull { item ->
                val overlap = recent.maxOfOrNull { other ->
                    val a = genres[item].orEmpty(); val b = genres[other].orEmpty()
                    if (a.isEmpty() || b.isEmpty()) 0.0 else a.intersect(b).size.toDouble() / a.union(b).size
                } ?: 0.0
                (scored[item] ?: 0.0) - .12 * overlap
            } ?: break
            result += next; remaining.remove(next)
        }
        return result
    }

    /** Crowd-pleasers for a group: well rated by many people, matched to the viewer, varied genres. */
    fun tonight(pool: List<Anime>, taste: Taste, seed: Long, limit: Int = 20): List<Anime> {
        val candidates = pool.filter { it.rating >= 7.0 && it.voteCount >= 1000 }.distinctBy { CatalogIdentity.title(it.title) }
        val perGenre = mutableMapOf<String, Int>()
        return diversify(candidates, { item ->
            .55 * bayes(item) + .3 * (ln(1.0 + item.voteCount) / ln(30_001.0)).coerceAtMost(1.0) +
                .35 * taste.strength * taste.affinity(Genres.of(item)) + .2 * jitter(seed, item) -
                (if (CatalogIdentity.title(item.title) in taste.known) .5 else 0.0)
        }).filter { item ->
            val primary = Genres.of(item).firstOrNull() ?: "other"
            (perGenre[primary] ?: 0) < 3 && perGenre.put(primary, (perGenre[primary] ?: 0) + 1).let { true }
        }.take(limit)
    }
}

/** Chooses the rows of this launch: never twice in a launch, avoiding the previous launches. */
internal object ThemeRotation {
    fun pick(themes: List<Theme>, taste: Taste, previous: List<Set<String>>, count: Int, seed: Long, month: Int): List<Theme> {
        val penalty = listOf(3.0, 1.2, .5)
        val scored = themes.filter { it.inSeason(month) }.associateWith { theme ->
            val recentPenalty = previous.withIndex().sumOf { (index, ids) -> if (theme.id in ids) penalty.getOrElse(index) { 0.0 } else 0.0 }
            val seasonal = if (theme.months != null) 1.5 else 0.0
            .9 * ThemeRanker.jitter(seed, Anime(theme.id, "", emptyList(), theme.id)) +
                .8 * taste.strength * taste.affinity(theme.mood) + seasonal - recentPenalty
        }
        val ordered = scored.entries.sortedByDescending { it.value }.map { it.key }
        // At most one row per main mood until every mood has had one, so the home stays varied.
        val chosen = mutableListOf<Theme>(); val moods = mutableSetOf<String>()
        ordered.forEach { theme -> val mood = theme.mood.firstOrNull() ?: theme.id
            if (chosen.size < count && mood !in moods) { chosen += theme; moods += mood } }
        ordered.forEach { if (chosen.size < count && it !in chosen) chosen += it }
        return chosen
    }
}

internal enum class MixFormat(val label: String) { ALL("Films et séries"), FILMS("Films"), SERIES("Séries") }
/** Eras of the mixer, in chronological order; several can be chosen at once. */
internal enum class MixEra(val label: String) {
    CLASSIC("Avant 1990"), Y1990("Années 90-2000"), Y2010("Années 2010"), RECENT("Récent");
    fun range(currentYear: Int): Pair<Int?, Int?> = when (this) {
        CLASSIC -> null to 1989; Y1990 -> 1990 to 2009; Y2010 -> 2010 to 2019; RECENT -> currentYear - 3 to null
    }
}
/** Average TMDb rating, out of 10. */
internal enum class MixQuality(val label: String, val rating: Double?) {
    ANY("Toutes les notes", null), GOOD("Bien noté · 7/10 et +", 7.0)
}

internal data class MixSelection(val themes: List<Theme> = emptyList(), val format: MixFormat = MixFormat.ALL, val eras: Set<MixEra> = emptySet(),
    val quality: MixQuality = MixQuality.ANY, val short: Boolean = false) {
    val isEmpty get() = themes.isEmpty() && format == MixFormat.ALL && eras.isEmpty() && quality == MixQuality.ANY && !short

    fun summary(): String = (themes.map { it.title } + listOfNotNull(format.takeIf { it != MixFormat.ALL }?.label,
        eras.sorted().joinToString(" ou ") { it.label }.ifBlank { null }, quality.takeIf { it != MixQuality.ANY }?.label,
        "Moins de 1 h 40".takeIf { short }))
        .joinToString(" + ").ifBlank { "Tout le catalogue" }

    /**
     * The chosen eras as year ranges, neighbours merged ("Années 2010" + "Récent" with no gap is one
     * range). An empty list means every era.
     */
    fun yearRanges(currentYear: Int): List<Pair<Int?, Int?>> {
        val ranges = eras.sorted().map { it.range(currentYear) }
        val merged = mutableListOf<Pair<Int?, Int?>>()
        ranges.forEach { range ->
            val last = merged.lastOrNull()
            if (last != null && last.second != null && range.first != null && range.first!! <= last.second!! + 1)
                merged[merged.lastIndex] = last.first to range.second
            else if (last != null && last.second != null && range.first == null) merged[merged.lastIndex] = last.first to range.second
            else merged += range
        }
        return merged
    }

    /** Combined movie and series queries for one year range, null when that format cannot satisfy the selection. */
    fun filters(currentYear: Int, relaxed: Boolean = false, years: Pair<Int?, Int?>? = yearRanges(currentYear).singleOrNull()): Pair<DiscoverFilter?, DiscoverFilter?> {
        fun combine(parts: List<DiscoverFilter?>): DiscoverFilter? {
            if (parts.any { it == null }) return null
            val list = parts.filterNotNull().ifEmpty { listOf(DiscoverFilter(minRating = 6.5, minVotes = 300)) }
            val required = list.flatMap { it.genres }.toSet()
            val any = list.flatMap { it.anyGenres }.toSet()
            var merged = DiscoverFilter(
                genres = if (relaxed) emptySet() else required,
                anyGenres = if (relaxed) required + any else if (required.isEmpty()) any else emptySet(),
                withoutGenres = list.flatMap { it.withoutGenres }.toSet() - required - any,
                keywords = if (relaxed) emptyList() else list.flatMap { it.keywords }.distinct(),
                // Each extra ambience narrows the results: keep the most lenient thresholds.
                minRating = list.minOf { it.minRating }, minVotes = list.minOf { it.minVotes },
                fromYear = list.mapNotNull { it.yearsBack?.let { back -> currentYear - back } ?: it.fromYear }.maxOrNull(),
                toYear = list.mapNotNull { it.toYear }.minOrNull(), maxRuntime = list.mapNotNull { it.maxRuntime }.minOrNull(),
                language = list.mapNotNull { it.language }.distinct().singleOrNull(),
                sort = list.map { it.sort }.distinct().singleOrNull() ?: "popularity.desc")
            years?.let { (from, to) -> merged = merged.copy(fromYear = from, toYear = to, yearsBack = null) }
            quality.rating?.let { merged = merged.copy(minRating = it, minVotes = maxOf(merged.minVotes, 300)) }
            // Recent titles have had little time to collect votes.
            if (years != null && years.second == null && years.first != null && years.first!! >= currentYear - 3)
                merged = merged.copy(minVotes = minOf(merged.minVotes, 100))
            return merged
        }
        val movie = if (format == MixFormat.SERIES) null else combine(themes.map { it.movie }).let { if (short) it?.copy(maxRuntime = 100) else it }
        val series = if (format == MixFormat.FILMS || short) null else combine(themes.map { it.tv })
        return movie to series
    }
}

/** Network side: keyword ids (cached), discover pages, and the rows of a launch. */
internal class ThemedCatalog(context: Context) {
    private val themedContext: Context = context.applicationContext ?: context
    private val keywordPrefs = context.getSharedPreferences("tmdb_keywords", Context.MODE_PRIVATE)
    private val rotationPrefs = context.getSharedPreferences("theme_rotation", Context.MODE_PRIVATE)
    private val currentYear get() = java.time.LocalDate.now().year

    /** [all] holds every match when the rows come from the local catalogue ("Voir plus" without TMDb). */
    /** [more] gives page n (from 1) of titles after [items], for rows that are not a theme (endless "Voir plus"). */
    data class Row(val theme: Theme?, val title: String, val tagline: String, val items: List<Anime>, val all: List<Anime> = items,
        val more: (suspend (Int) -> List<Anime>)? = null)

    // The endless home feed: which rows come next, and the titles already on screen.
    private var feed: Iterator<RowSpec>? = null
    private val used = mutableSetOf<String>()
    private var localPool: List<Anime> = emptyList()
    private val feedLock = kotlinx.coroutines.sync.Mutex()
    /** False once every theme, variant and deeper page has been shown. */
    @Volatile var hasMoreRows = true
        private set
    /** Weak projectors: fewer rows fetched at once, so the interface stays fluid. */
    private val lowResource by lazy { runCatching { LowResourceDevice.isLowResource(themedContext) }.getOrDefault(false) }

    val available get() = tmdbToken().isNotBlank()

    private fun keywordId(name: String, token: String): Int? {
        val key = name.lowercase()
        if (keywordPrefs.contains(key)) return keywordPrefs.getInt(key, -1).takeIf { it > 0 }
        val results = runCatching { getJson("/3/search/keyword?query=${Uri.encode(name)}&page=1", token).optJSONArray("results") }.getOrNull()
            ?: return null
        val found = (0 until results.length()).mapNotNull { results.optJSONObject(it) }
            .firstOrNull { it.optString("name").equals(name, true) }?.optInt("id")
        keywordPrefs.edit().putInt(key, found ?: -1).apply()
        return found
    }

    private fun fetch(kind: String, filter: DiscoverFilter, page: Int, token: String): List<Anime> {
        val keywords = filter.keywords.mapNotNull { keywordId(it, token) }
        // A theme defined by keywords that TMDb does not know would show unrelated titles.
        if (filter.keywords.isNotEmpty() && keywords.isEmpty()) return emptyList()
        val data = getJson(discoverPath(kind, filter, page, keywords, currentYear), token)
        val results = data.optJSONArray("results") ?: return emptyList()
        return (0 until results.length()).mapNotNull { results.optJSONObject(it)?.let { item -> discoverCard(item, kind) } }
            .filterNot { it.isAnimeTitle() }.filter { SuggestionGate.allows(it, suggestionTaste) }
    }

    /** One page of a theme or of a mix, movies and series together. */
    suspend fun page(movie: DiscoverFilter?, tv: DiscoverFilter?, page: Int): List<Anime> = withContext(Dispatchers.IO) {
        val token = tmdbToken()
        if (token.isBlank()) return@withContext emptyList()
        coroutineScope {
            listOfNotNull(movie?.let { async { safely { fetch("movie", it, page, token) } } },
                tv?.let { async { safely { fetch("tv", it, page, token) } } }).awaitAll().flatten()
        }
    }

    /**
     * Endless lists: stage 0 is the exact filter; stage 1 keeps genres, keywords and language but
     * accepts slightly lower ratings; stage 2 (mixes of several ambiences) accepts any of them.
     */
    suspend fun mixPage(selection: MixSelection, page: Int, stage: Int): List<Anime> = coroutineScope {
        val ranges = selection.yearRanges(currentYear).ifEmpty { listOf(null) }
        ranges.map { range -> async {
            val (movie, tv) = selection.filters(currentYear, relaxed = stage >= 2, years = range)
            when {
                stage == 0 -> page(movie, tv, page)
                stage >= endlessStages(selection) - 1 -> page(movie?.broadened(), tv?.broadened(), page)
                else -> page(movie?.loosened(), tv?.loosened(), page)
            }
        } }.awaitAll().flatten().distinctBy { it.id }
    }

    /** One page of a theme at a stage (see [mixPage]). */
    suspend fun themePage(theme: Theme, page: Int, stage: Int): List<Anime> =
        when (stage) {
            0 -> page(theme.movie, theme.tv, page)
            1 -> page(theme.movie?.loosened(), theme.tv?.loosened(), page)
            else -> page(theme.movie?.broadened(), theme.tv?.broadened(), page)
        }

    /** A mix page; when the exact combination is too narrow the genres are widened (OR) once. */
    suspend fun mix(selection: MixSelection, page: Int): Pair<List<Anime>, Boolean> = coroutineScope {
        // Several eras that do not touch: one query per range, results merged.
        val ranges = selection.yearRanges(currentYear).ifEmpty { listOf(null) }
        suspend fun fetch(relaxed: Boolean, number: Int) = ranges.map { range -> async {
            val (movie, tv) = selection.filters(currentYear, relaxed, range)
            page(movie, tv, number)
        } }.awaitAll().flatten().distinctBy { it.id }
        val exact = fetch(false, page)
        if (page > 1 || exact.size >= 8 || selection.themes.size < 2) return@coroutineScope exact to false
        val wider = fetch(true, 1)
        (exact + wider).distinctBy { it.id } to wider.isNotEmpty()
    }

    private inline fun safely(block: () -> List<Anime>): List<Anime> =
        try { block() } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }

    /** Every theme of the season in this launch's order, fixed for the whole session. */
    fun sessionOrder(taste: Taste): List<Theme> = synchronized(Companion) {
        session?.let { return it }
        val previous = (rotationPrefs.getString("history", "") ?: "").split('|').filter { it.isNotBlank() }.map { it.split(',').toSet() }
        ThemeRotation.pick(Themes.all, taste, previous, Themes.all.size, launchSeed, java.time.LocalDate.now().monthValue)
            .also { session = it }
    }

    /** Remembers the rows really shown, once per launch, so the next launch shows other ones. */
    private fun rememberShown(rows: List<Row>) = synchronized(Companion) {
        if (remembered || rows.none { it.theme != null }) return
        remembered = true
        val previous = (rotationPrefs.getString("history", "") ?: "").split('|').filter { it.isNotBlank() }
        rotationPrefs.edit().putString("history", (listOf(rows.mapNotNull { it.theme?.id?.substringBefore(':') }.distinct().joinToString(",")) + previous)
            .take(3).joinToString("|")).apply()
    }

    private fun tonightRow(pool: List<Anime>, taste: Taste): Row? = ThemeRanker.tonight(pool, taste, launchSeed).takeIf { it.size >= 8 }?.let { picks ->
        Row(null, TONIGHT_TITLE, "Les incontournables, choisis selon vos goûts", picks)
    }

    /** Without a TMDb key: the same themes, found in the catalogue the sites already listed (playable as is). */
    suspend fun localRows(catalogue: List<Anime>, taste: Taste): List<Row> = withContext(Dispatchers.Default) { feedLock.withLock {
        suggestionTaste = taste
        localPool = catalogue.filterNot { it.isLiveContent() || it.isAnimeTitle() || !SuggestionGate.allows(it, taste) }.distinctBy { CatalogIdentity.title(it.title) }
        feed = RowFeed.specs(sessionOrder(taste), launchSeed, java.time.LocalDate.now().year, deeper = false).iterator()
        used.clear(); hasMoreRows = true
        val rows = mutableListOf<Row>()
        tonightRow(localPool, taste)?.let { row -> rows += row; row.items.forEach { used += CatalogIdentity.title(it.title) } }
        rows += nextRows(taste, HOME_THEMES)
        rememberShown(rows)
        rows
    } }

    /** The next rows of the endless home, as the viewer scrolls. */
    // Ranking (scores, diversity) is CPU work: off the main thread, which a projector needs for frames.
    suspend fun more(taste: Taste, count: Int = if (lowResource) 2 else BATCH): List<Row> = withContext(Dispatchers.Default) { feedLock.withLock {
        suggestionTaste = taste
        if (feed == null) feed = RowFeed.specs(sessionOrder(taste), launchSeed, java.time.LocalDate.now().year, deeper = available).iterator()
        nextRows(taste, count)
    } }

    private suspend fun nextRows(taste: Taste, count: Int): List<Row> {
        val iterator = feed ?: return emptyList()
        val rows = mutableListOf<Row>()
        var attempts = 0
        // A spec with too few new titles is skipped; a bounded number of tries per call.
        while (rows.size < count && iterator.hasNext() && attempts < count * 5) {
            val batch = buildList { while (size < count - rows.size + 1 && iterator.hasNext()) add(iterator.next()) }
            attempts += batch.size
            fetchSpecs(batch).forEach { (spec, items) -> if (rows.size < count) buildRow(spec, items, taste)?.let { rows += it } }
        }
        if (!iterator.hasNext()) hasMoreRows = false
        return rows
    }

    private suspend fun fetchSpecs(batch: List<RowSpec>): List<Pair<RowSpec, List<Anime>>> =
        if (available) coroutineScope {
            batch.map { spec -> async(Dispatchers.IO) { spec to page(spec.theme.movie, spec.theme.tv, spec.page) } }.awaitAll()
        } else batch.map { spec -> spec to LocalThemes.matches(spec.theme, localPool, java.time.LocalDate.now().year) }

    private fun buildRow(spec: RowSpec, items: List<Anime>, taste: Taste): Row? {
        val fresh = items.filter { CatalogIdentity.title(it.title) !in used && SuggestionGate.allows(it, taste) }.distinctBy { CatalogIdentity.title(it.title) }
        val ranked = ThemeRanker.diversify(fresh, { ThemeRanker.score(it, taste, launchSeed) })
        if (ranked.size < 6) return null
        val shown = ranked.take(PRELOADED)
        shown.forEach { used += CatalogIdentity.title(it.title) }
        return Row(spec.theme, spec.theme.title, spec.theme.tagline, shown, if (available) shown else ranked)
    }

    /** The mixer on the local catalogue: every ambience at once, widened to any of them if too narrow. */
    fun localMix(catalogue: List<Anime>, selection: MixSelection, taste: Taste): Pair<List<Anime>, Boolean> {
        val year = java.time.LocalDate.now().year
        val pool = catalogue.filterNot { it.isLiveContent() || it.isAnimeTitle() }.distinctBy { CatalogIdentity.title(it.title) }
            .filter { LocalThemes.fits(it, selection, year) && SuggestionGate.allows(it, taste) }
        fun rank(list: List<Anime>) = ThemeRanker.diversify(list, { ThemeRanker.score(it, taste, launchSeed) })
        if (selection.themes.isEmpty()) return rank(pool) to false
        val sets = selection.themes.map { theme -> LocalThemes.matches(theme, pool, year, applyFilters = false).toSet() }
        val exact = pool.filter { item -> sets.all { item in it } }
        if (exact.size >= 8 || sets.size < 2) return rank(exact) to false
        return rank(exact + pool.filter { item -> item !in exact && sets.any { item in it } }) to true
    }

    /** First rows of the launch: "Ce soir…" from the first themes, then those themes; later rows come from [more]. */
    suspend fun rows(taste: Taste): List<Row> = withContext(Dispatchers.Default) { feedLock.withLock {
        suggestionTaste = taste
        val iterator = RowFeed.specs(sessionOrder(taste), launchSeed, java.time.LocalDate.now().year, deeper = true).iterator()
        feed = iterator; used.clear(); hasMoreRows = true
        // Only what the home shows (plus spares for a theme with too few titles): light on a projector.
        val first = buildList { while (size < (if (lowResource) HOME_THEMES + 1 else HOME_THEMES + 2) && iterator.hasNext()) add(iterator.next()) }
        val fetched = fetchSpecs(first)
        val rows = mutableListOf<Row>()
        tonightRow(fetched.flatMap { it.second }, taste)?.let { row -> rows += row; row.items.forEach { used += CatalogIdentity.title(it.title) } }
        fetched.forEach { (spec, items) -> buildRow(spec, items, taste)?.let { rows += it } }
        rememberShown(rows)
        rows
    } }

    companion object {
        const val ROWS = 7
        const val SPARE = 3
        /** Rows added each time the viewer nears the bottom of the home. */
        const val BATCH = 3
        const val PRELOADED = 20
        const val TONIGHT_TITLE = "Valeurs sûres"
        /** Themes shown on the home under the fixed rows (two or three of them are drawn). */
        const val HOME_THEMES = 3
        /** Different on every launch of the app, stable while it runs. */
        val launchSeed: Long = System.currentTimeMillis()
        @Volatile private var session: List<Theme>? = null
        @Volatile private var remembered = false
        /** The taste the rows were last built for: theme and mixer pages filter with it too. */
        @Volatile internal var suggestionTaste: Taste = Taste.EMPTY
    }
}

/**
 * Theme matching on the sites' own cards (genres, title, synopsis, year, rating), used when no TMDb
 * key is set. Thresholds only apply when the site published the value.
 */
internal object LocalThemes {
    private val vocabulary = mapOf(
        "horror" to "horreur epouvante terrifiant possession hante hantee fantome slasher demoniaque",
        "lovers" to "romance romantique amoureux amoureuse coup_de_foudre histoire_d'amour",
        "twist" to "twist retournement machination manipulation faux-semblants",
        "scifi" to "espace spatial spatiale planete astronaute galaxie vaisseau intergalactique futur robot extraterrestre",
        "romance" to "romance romantique amoureux amoureuse histoire_d'amour",
        "drama" to "drame bouleversant",
        "adrenaline" to "commando mercenaire poursuite explosif course-poursuite",
        "laughs" to "hilarant humour drole loufoque",
        "friends" to "potes bande_d'amis entre_amis",
        "mystery" to "enquete mystere disparition detective inspecteur",
        "truestory" to "histoire_vraie faits_reels biopic inspire_de_faits",
        "heist" to "braquage cambriolage braqueur braqueurs casse_du_siecle",
        "apocalypse" to "apocalypse apocalyptique post-apocalyptique dystopie dystopique fin_du_monde pandemie",
        "time" to "voyage_dans_le_temps voyages_dans_le_temps temporel temporelle boucle_temporelle",
        "epic" to "quete royaume epique legendaire",
        "suspense" to "suspense traque",
        "heroes" to "super-heros super-heroine superheros marvel justicier super-pouvoirs",
        "killers" to "tueur_en_serie tueurs_en_serie serial_killer meurtrier profiler",
        "war" to "guerre soldat soldats bataille front",
        "crime" to "gangster mafia cartel flic policier",
        "magic" to "magie magicien sorcier sorciere dragon dragons enchante",
        "mindgames" to "psychologique paranoia obsession",
        "christmas" to "noel",
        "halloween" to "halloween")
        // Folded like the synopsis: accents dropped, hyphens as spaces ("morts-vivants" → "morts vivants").
        .mapValues { (_, words) -> words.split(' ').map { Genres.fold(it.replace('_', ' ')) } }

    private val separators = Regex("[^a-z0-9' -]+")
    private fun text(item: Anime): String = " " + Genres.fold(listOf(item.title, item.description).joinToString(" ")).replace(separators, " ") + " "

    private fun genreKeys(ids: Set<Int>) = ids.flatMap { Genres.ofTmdb(it) }.toSet()

    /** A theme without a usable local definition (length, binge…) yields nothing rather than noise. */
    fun matches(theme: Theme, pool: List<Anime>, currentYear: Int, applyFilters: Boolean = true): List<Anime> {
        val filter = theme.movie ?: theme.tv ?: return emptyList()
        if (filter.maxRuntime != null) return emptyList()
        val required = genreKeys(filter.genres); val any = genreKeys(filter.anyGenres); val banned = genreKeys(filter.withoutGenres)
        // Variants ("crime:series", "laughs:new"…) use the words of their base theme.
        val base = theme.id.substringBefore(':')
        val words = vocabulary[base].orEmpty()
        val byGenre = required.isNotEmpty() || any.isNotEmpty()
        return pool.filter { item ->
            if (theme.movie == null && item.tag == "Film") return@filter false
            if (theme.tv == null && item.tag != "Film") return@filter false
            val genres = Genres.of(item)
            if (genres.any { it in banned } || Genres.MUSIC in genres) return@filter false
            val genreHit = byGenre && genres.isNotEmpty() && genres.containsAll(required) && (any.isEmpty() || genres.any { it in any })
            val body = text(item)
            val wordHit = words.any { " $it " in body || (it.contains(' ') && it in body) }
            val special = when (base) {
                "french" -> item.originalLanguage == "fr"
                "frenchcomedy" -> item.originalLanguage == "fr" && Genres.COMEDY in genres
                "kdrama", "korea" -> item.originalLanguage == "ko" || " coreen" in body || " coree " in body
                "asian" -> item.originalLanguage in setOf("ko", "ja", "zh", "th") && Genres.ANIMATION !in genres &&
                    (Genres.ROMANCE in genres || " amour" in body || " romance" in body) &&
                    genres.none { it in setOf(Genres.ACTION, Genres.WAR, Genres.HISTORY) }
                "binge" -> item.tag != "Film" && item.rating >= 8.0
                "classics", "2000s", "fresh", "friends" -> true
                else -> false
            }
            val themed = special || genreHit || wordHit
            themed && (!applyFilters || fitsFilter(item, filter, currentYear))
        }
    }

    private fun fitsFilter(item: Anime, filter: DiscoverFilter, currentYear: Int): Boolean {
        val year = CatalogIdentity.effectiveYear(item)
        val from = filter.yearsBack?.let { currentYear - it } ?: filter.fromYear
        if (from != null && (year == null || year < from)) return false
        if (filter.toYear != null && (year == null || year > filter.toYear)) return false
        if (item.rating > 0 && item.rating < filter.minRating - 1.0) return false
        // "Les meilleurs"-type rows need a published rating to mean anything.
        if (filter.minRating >= 7.0 && item.rating <= 0 && (filter.sort != "popularity.desc" || filter.genres.isEmpty() && filter.keywords.isEmpty() && filter.language == null && from == null)) return false
        if (filter.language != null && item.originalLanguage != null && item.originalLanguage !in filter.language.split('|')) return false
        return true
    }

    /** Format, era and rating of the mixer on one card. */
    fun fits(item: Anime, selection: MixSelection, currentYear: Int): Boolean {
        if (selection.format == MixFormat.FILMS && item.tag != "Film") return false
        if (selection.format == MixFormat.SERIES && item.tag == "Film") return false
        val ranges = selection.yearRanges(currentYear)
        if (ranges.isNotEmpty()) {
            val year = CatalogIdentity.effectiveYear(item) ?: return false
            if (ranges.none { (from, to) -> (from == null || year >= from) && (to == null || year <= to) }) return false
        }
        selection.quality.rating?.let { if (item.rating < it) return false }
        return true
    }
}

/** One row of the endless home: a theme (or a derived variant) and the TMDb page it shows. */
/** The same filter, less strict on the rating: "more of the same" once the best titles are shown. */
internal fun DiscoverFilter.loosened(): DiscoverFilter =
    copy(minRating = (minRating - 0.8).coerceAtLeast(5.5), minVotes = (minVotes / 4).coerceAtLeast(10), sort = "popularity.desc")

/**
 * Last stage of an endless list ("Voir plus" never ends on "tout vu"): any of the theme's genres,
 * same language and years, far lower thresholds. Keywords stay only when there is no genre.
 */
internal fun DiscoverFilter.broadened(): DiscoverFilter {
    val anyOf = genres + anyGenres
    return copy(genres = emptySet(), anyGenres = anyOf, keywords = if (anyOf.isEmpty()) keywords else emptyList(),
        minRating = 5.0, minVotes = 5, sort = "popularity.desc")
}

/** Pages per stage of an endless list, and how many stages a list has (the last one is [broadened]). */
internal const val ENDLESS_PAGES = 40
internal const val THEME_STAGES = 3
internal fun endlessStages(selection: MixSelection) = if (selection.themes.size >= 2) 4 else 3

internal data class RowSpec(val theme: Theme, val page: Int)

/**
 * Order of the endless home: every theme once, then clear variants of each (its series, its
 * novelties, its decades), then deeper pages. Titles stay simple and never repeat.
 */
internal object RowFeed {
    /** Themes that already are an era, a format or a season: no variants of them. */
    private val fixed = setOf("classics", "2000s", "fresh", "short", "christmas", "halloween", "binge", "friends", "kdrama", "asian")

    fun variants(theme: Theme, kind: String): Theme? {
        if (theme.id in fixed) return null
        fun era(suffix: String, title: String, tagline: String, from: Int?, to: Int?, back: Int?, votes: Int): Theme? {
            val hasOwnYears = listOfNotNull(theme.movie, theme.tv).any { it.fromYear != null || it.toYear != null || it.yearsBack != null }
            if (hasOwnYears) return null
            fun DiscoverFilter.era() = copy(fromYear = from, toYear = to, yearsBack = back, minVotes = minOf(minVotes, votes))
            return theme.copy(id = "${theme.id}:$suffix", title = title, tagline = tagline, movie = theme.movie?.era(), tv = theme.tv?.era())
        }
        return when (kind) {
            "series" -> if (theme.movie != null && theme.tv != null)
                theme.copy(id = "${theme.id}:series", title = "${theme.title} : les séries", tagline = "Les séries les plus appréciées du genre", movie = null) else null
            "new" -> era("new", "${theme.title} : les nouveautés", "Sorties de ces trois dernières années", null, null, 3, 150)
            "2010" -> era("2010", "${theme.title} des années 2010", theme.tagline, 2010, 2019, null, 500)
            "90s" -> era("90s", "${theme.title} des années 90-2000", theme.tagline, 1990, 2009, null, 500)
            "classic" -> era("classic", "${theme.title} : les classiques", "Sortis avant 1990", null, 1989, null, 300)
            else -> null
        }
    }

    fun specs(order: List<Theme>, seed: Long, currentYear: Int, deeper: Boolean): Sequence<RowSpec> = sequence {
        val first = 1 + (seed % 2).toInt()
        order.forEach { yield(RowSpec(it, first)) }
        for (kind in listOf("series", "new", "2010", "90s", "classic")) order.forEach { theme -> variants(theme, kind)?.let { yield(RowSpec(it, 1)) } }
        if (deeper) for (page in 3..6) order.filter { it.id !in setOf("christmas", "halloween") }.forEach { theme ->
            val title = if (page == 3) "${theme.title} : encore plus" else "${theme.title} : à découvrir aussi"
            if (page <= 4) yield(RowSpec(theme.copy(id = "${theme.id}:p$page", title = title), page))
        }
    }
}
