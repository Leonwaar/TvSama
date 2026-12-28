package fr.nekotv

import java.time.LocalDate

/**
 * A copy filmed in a cinema stops before the credits (Digger: 121–122 min of 129). A 25 fps
 * release is only 4 % shorter than the film, so it stays above this ratio.
 */
internal const val SHORT_COPY_RATIO = .955

/** 0: as long as the film, 1: not measured, 2: clearly shorter than the film. */
internal fun VideoSource.completeness(): Int = when {
    durationMs <= 0 || fullLengthMs <= 0 -> 1
    durationMs < fullLengthMs * SHORT_COPY_RATIO -> 2
    else -> 0
}

internal val VideoSource.isShortCopy: Boolean get() = completeness() == 2

/** Less than half the film (a trailer, a waiting screen): never offered as the film itself. */
internal val VideoSource.isClip: Boolean get() = durationMs > 0 && fullLengthMs > 0 && durationMs < fullLengthMs / 2

/** A film's length in ms from TMDb; -1 for a series, a missing or implausible length. */
internal fun filmLengthMs(anime: Anime): Long = anime.runtimeMinutes?.takeIf { anime.tag == "Film" && it >= 40 }?.let { it * 60_000L } ?: -1L

/**
 * Length and home release of the films whose sources were looked up in this session, by TMDb
 * id: the details page of a release card (« Au cinéma ») has neither.
 */
internal object FilmFacts {
    private data class Facts(val runtimeMinutes: Int?, val homeRelease: String?)
    private val known = java.util.concurrent.ConcurrentHashMap<Int, Facts>()
    fun remember(anime: Anime) {
        val id = anime.tmdbId ?: return
        if (anime.tag == "Film" && (anime.runtimeMinutes != null || anime.homeRelease != null))
            known[id] = Facts(anime.runtimeMinutes, anime.homeRelease)
    }
    fun complete(anime: Anime): Anime {
        val facts = anime.tmdbId?.takeIf { anime.tag == "Film" }?.let(known::get) ?: return anime
        return anime.copy(runtimeMinutes = anime.runtimeMinutes ?: facts.runtimeMinutes, homeRelease = anime.homeRelease ?: facts.homeRelease)
    }
}

/**
 * A film shown in cinemas and not yet released anywhere at home (TMDb release dates): copies
 * online are then filmed in a theatre. Unknown home release: only in the usual window.
 */
internal fun Anime.onlyInCinemas(today: LocalDate = LocalDate.now()): Boolean {
    if (tag != "Film" || homeRelease == null) return false
    val cinema = firstAired?.take(10)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return false
    if (cinema.isAfter(today) || cinema.isBefore(today.minusYears(1))) return false
    val home = homeRelease.take(10).takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        ?: return !cinema.isBefore(today.minusDays(90))
    // Copies of the home release appear the day after it.
    return !home.isBefore(today)
}

/**
 * One line above the sources when nothing complete is offered for a film still in cinemas,
 * or when every measured copy is cut short; null otherwise.
 */
internal fun cinemaCopyNotice(anime: Anime, sources: List<VideoSource>, today: LocalDate = LocalDate.now()): String? {
    val home = anime.homeRelease?.take(10)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    // A complete copy may be the home release itself only once it is out (that day, for Digger);
    // before, a copy as long as the film is still filmed in a cinema, credits included.
    if (sources.any { it.completeness() == 0 } && (home == null && anime.homeRelease == null || home != null && !home.isAfter(today))) return null
    val measured = sources.filter { it.completeness() != 1 }
    val allShort = measured.isNotEmpty() && measured.all { it.isShortCopy }
    if (!anime.onlyInCinemas(today) && !allShort) return null
    val next = home?.takeIf { it.isAfter(today) }?.let { " Version numérique le ${it.dayOfMonth} ${MONTHS[it.monthValue - 1]}." }.orEmpty()
    return "Encore au cinéma : les copies en ligne sont filmées en salle (image recadrée, son de salle, publicités possibles).$next"
}

private val MONTHS = listOf("janv.", "févr.", "mars", "avr.", "mai", "juin", "juil.", "août", "sept.", "oct.", "nov.", "déc.")
