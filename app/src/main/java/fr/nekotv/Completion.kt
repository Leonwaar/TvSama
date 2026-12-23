package fr.nekotv

/**
 * When a title counts as watched.
 *
 * - The end credits' start is known (IntroDB): watched from one minute before it.
 * - Otherwise, an estimate of the credits' length:
 *   films: 7 % of the runtime, between 4 and 10 min. End credits run 4 min 26 s at the median
 *   over 6,515 films, and 5 min 43 s on average for 2020s films, longer for big productions
 *   (Stephen Follows' study). Netflix counts a "completer" at 90 %, credits not needed.
 *   Episodes: 8 % of the runtime, between 1 min 30 and 2 min 30 (series credits run 1 to 2 min;
 *   anime add a preview of the next episode after the ending).
 * - Never more than 15 % of a very short title, never less than the last 30 s.
 */
internal object Completion {
    const val CREDITS_MARGIN_MS = 60_000L
    private const val ALWAYS_MS = 30_000L

    fun finished(position: Long, duration: Long, film: Boolean, creditsAt: Long = 0): Boolean {
        if (duration <= 0 || position < 0) return false
        if (duration - position <= ALWAYS_MS) return true
        if (creditsAt > duration / 2 && creditsAt < duration) return position >= creditsAt - CREDITS_MARGIN_MS
        return duration - position <= endMargin(duration, film)
    }

    fun endMargin(duration: Long, film: Boolean): Long {
        val estimate = if (film) (duration * 0.07).toLong().coerceIn(240_000L, 600_000L)
            else (duration * 0.08).toLong().coerceIn(90_000L, 150_000L)
        return maxOf(ALWAYS_MS, minOf(estimate, (duration * 0.15).toLong()))
    }
}
