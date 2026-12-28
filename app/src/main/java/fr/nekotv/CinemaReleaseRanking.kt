package fr.nekotv

import java.time.LocalDate

/** Pure release-row policy, kept separate from network/cache code for deterministic tests. */
internal object CinemaReleaseRanking {
    enum class Row { WEEK, NOW, UPCOMING }

    fun filterUsable(films: List<Anime>): List<Anime> = films.filter {
        it.tag == "Film" && it.title.isNotBlank() && it.poster.isNotBlank() &&
            !it.firstAired.isNullOrBlank() && !it.firstAired.equals("null", true)
    }.filterNot { it.provider == "adult" || it.genres.any { genre -> genre.equals("adult", true) } }

    fun partition(films: List<Anime>, today: LocalDate = LocalDate.now(), limit: Int = 20): Map<Row, List<Anime>> {
        val valid = filterUsable(films).distinctBy { it.tmdbId?.let { id -> "tmdb:$id" } ?: it.imdbId ?: it.id }
        val week = valid.filter { parse(it) in today..today.plusDays(7) }
        val now = valid.filter { parse(it) < today }
        val upcoming = valid.filter { parse(it) > today.plusDays(7) }
        val used = mutableSetOf<String>()
        fun key(film: Anime) = film.tmdbId?.let { "tmdb:$it" } ?: film.imdbId ?: film.id
        fun takeUnique(source: List<Anime>): List<Anime> = source.filter { used.add(key(it)) }.take(limit)
        return linkedMapOf(
            Row.WEEK to takeUnique(week.sortedWith(compareBy<Anime> { it.firstAired }.thenByDescending { it.popularity }).also { }),
            Row.NOW to takeUnique(now.sortedWith(compareByDescending<Anime> { score(it) }.thenBy { key(it) })),
            Row.UPCOMING to takeUnique(upcoming.sortedWith(compareBy<Anime> { it.firstAired }.thenByDescending { it.popularity }))
        )
    }

    /** At most this many recent releases in « Au cinéma »: a handful, not a second catalogue. */
    const val RECENT_LIMIT = 8

    /**
     * Recent releases outside cinemas, from TMDb's weekly trends, in their order: new films
     * (released in the last four months) and new series (first aired in the last six months; a new
     * season of an old series is not new). No television formats, programmes for children or
     * untranslated titles; regional catalogues are filtered later with the viewer's taste. Films and series alternate,
     * and what « Au cinéma » already shows ([known], folded titles) is left out.
     */
    fun recent(films: List<Anime>, series: List<Anime>, today: LocalDate = LocalDate.now(), known: Set<String> = emptySet(),
        limit: Int = RECENT_LIMIT): List<Anime> {
        fun fresh(item: Anime, days: Long): Boolean {
            val day = isoDay(item.firstAired) ?: return false
            return !day.isAfter(today) && !day.isBefore(today.minusDays(days))
        }
        // A title TMDb has no French or English name for (still in Korean, Thai…) is not for this home page.
        fun relevant(item: Anime) = item.title.any { it in 'A'..'Z' || it in 'a'..'z' } && item.poster.isNotBlank() && !SuggestionGate.isBroadcast(item) &&
            Genres.KIDS !in Genres.of(item) && item.popularity >= MIN_RECENT_POPULARITY
        val newFilms = films.filter { it.tag == "Film" && fresh(it, 120) && relevant(it) }
        val newSeries = series.filter { it.tag == "Série" && fresh(it, 183) && relevant(it) }
        val seen = known.toMutableSet()
        val mixed = (0 until maxOf(newFilms.size, newSeries.size)).flatMap { listOfNotNull(newFilms.getOrNull(it), newSeries.getOrNull(it)) }
        return mixed.filter { seen.add(CatalogIdentity.title(it.title)) }.take(limit)
    }

    /** TMDb popularity below which a trending title is too obscure for the home page. */
    private const val MIN_RECENT_POPULARITY = 15.0

    private fun parse(film: Anime): LocalDate = isoDay(film.firstAired) ?: LocalDate.MAX
    private fun score(film: Anime): Double = kotlin.math.ln(1.0 + film.popularity.coerceAtLeast(0.0)) *
        (film.rating.coerceIn(0.0, 10.0) / 10.0) * kotlin.math.ln(1.0 + film.voteCount.coerceAtLeast(0))
}
