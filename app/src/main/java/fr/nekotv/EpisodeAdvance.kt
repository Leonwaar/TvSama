package fr.nekotv

/** A single advance per episode, even while a replacement server is resolving. */
internal class EpisodeAdvance {
    var triggered = false
        private set
    private var postCreditsReached = false

    fun claimPostCredits(position: Long, duration: Long, segments: EpisodeSegments?, eligible: Boolean): Long? {
        val scene = boundedSegment(segments?.postCredits, duration, true) ?: return null
        if (position >= scene.start) { postCreditsReached = true; return null }
        if (!eligible || postCreditsReached) return null
        val outro = segments.skipSegments(duration).filter { it.ending && it.range.start < scene.start }.minByOrNull { it.range.start }?.range ?: return null
        if (position < outro.start || outro.start >= scene.start) return null
        postCreditsReached = true
        return scene.start
    }

    fun claim(position: Long, duration: Long, outro: IntroSegment?, eligible: Boolean): Boolean {
        if (triggered || !eligible || duration <= 0 || position < 0) return false
        // Déclencher dès le début de l'outro (générique de fin) pour passer à l'épisode suivant AVANT le générique
        val outroSegment = boundedSegment(outro, duration, ending = true)
        val threshold = outroSegment?.start ?: duration
        if (position < threshold) return false
        triggered = true
        return true
    }
}

internal fun boundedSegment(segment: IntroSegment?, duration: Long, ending: Boolean): IntroSegment? {
    if (segment == null || duration <= 0 || segment.start < 0 || segment.end <= segment.start ||
        segment.end != Long.MAX_VALUE && segment.end > duration + 15_000) return null
    if (ending && segment.start < duration / 2 || !ending && segment.end > minOf(duration / 2, 900_000)) return null
    return segment.copy(end = minOf(segment.end, duration)).takeIf { it.end > it.start }
}

internal fun showNextEpisodePrompt(position: Long, duration: Long, outro: IntroSegment?, postCredits: IntroSegment? = null): Boolean {
    if (duration < 300_000 || position < 0 || position >= duration) return false
    val scene = boundedSegment(postCredits, duration, true)
    if (scene != null && position < scene.end) return false
    val start = boundedSegment(outro, duration, true)?.start?.minus(30_000) ?: (duration - 120_000)
    return position >= start
}

internal fun EpisodeSegments?.skipSegments(duration: Long): List<SkipSegment> {
    if (this == null) return emptyList()
    return (listOfNotNull(intro?.let { SkipSegment("Passer le générique du début", it) },
        outro?.let { SkipSegment("Passer le générique de fin", it, true) }) + additional)
        .mapNotNull { part -> boundedSegment(part.range, duration, part.ending)?.let { range ->
            val scene = boundedSegment(postCredits, duration, true)
            when {
                part.ending && scene != null && range.start in scene.start until scene.end -> null
                part.ending && scene != null && range.start < scene.start -> part.copy(
                    label = "Passer à la scène après le générique", range = range.copy(end = minOf(range.end, scene.start)))
                else -> part.copy(range = range)
            }
        } }
        .distinctBy { "${it.range.start / 5_000}:${it.ending}" }.sortedBy { it.range.start }
}

internal fun EpisodeSegments?.autoOutro(duration: Long): IntroSegment? {
    if (this == null || duration <= 0) return null
    val lastStart = skipSegments(duration).filter { it.ending }.maxOfOrNull { it.range.start } ?: return null
    val start = maxOf(lastStart, boundedSegment(postCredits, duration, true)?.end ?: 0)
    return IntroSegment(start, duration).takeIf { start < duration }
}

/**
 * Intro/outro handling: during the [window] before a segment a countdown offers « Ne pas passer ».
 * Without an answer the intro is skipped and the outro starts the next episode (prefetched as soon
 * as the countdown appears). A segment the viewer jumped into, or declined, plays normally.
 */
internal class SegmentCountdown(private val window: Long = 6_000) {
    companion object {
        /** The skip leaves this early: the position is read every 100 ms and a seek takes a moment. */
        const val LEAD_MS = 250L
    }
    sealed interface Outcome {
        object None : Outcome
        object Prefetch : Outcome
        object NextEpisode : Outcome
        data class Seek(val to: Long) : Outcome
    }
    data class Prompt(val segment: SkipSegment, val secondsLeft: Int, val nextEpisode: Boolean)

    private val armed = mutableSetOf<Long>()
    private val handled = mutableSetOf<Long>()
    private var prefetched = false
    var prompt: Prompt? = null
        private set

    /** When the skip happens: right at the segment's start, never inside it (the countdown is shorter near the start). */
    fun deadline(segment: SkipSegment): Long = segment.range.start

    private fun openingIntro(segment: SkipSegment) = !segment.ending && segment.range.start < 2_000

    fun decline() { prompt?.let { handled += it.segment.range.start }; prompt = null }

    /** The skip target of [segment], or null when nothing would follow it. */
    private fun target(segment: SkipSegment, duration: Long, hasNext: Boolean, postCredits: IntroSegment?): Outcome? = when {
        !segment.ending -> Outcome.Seek(segment.range.end)
        // Credits before a post-credits scene: go to the scene, the next episode comes after it.
        postCredits != null && segment.range.end <= postCredits.start -> Outcome.Seek(segment.range.end)
        hasNext -> Outcome.NextEpisode
        else -> null
    }

    fun update(position: Long, duration: Long, segments: List<SkipSegment>, hasNext: Boolean, postCredits: IntroSegment? = null): Outcome {
        prompt = null
        if (duration <= 0 || position < 0) return Outcome.None
        var outcome: Outcome = Outcome.None
        for (segment in segments) {
            val key = segment.range.start
            val deadline = deadline(segment)
            val start = (deadline - window).coerceAtLeast(0)
            // Going back before the countdown makes the segment eligible again.
            if (position < start - 1_000) { handled -= key; armed -= key; continue }
            val action = target(segment, duration, hasNext, postCredits) ?: continue
            if (key in handled) continue
            // An intro at the very start is skipped straight away, without a countdown. Only while
            // playback is in its first seconds: a seek deep into it stays the viewer's choice.
            if (openingIntro(segment)) {
                if (position < segment.range.end - 1_000) { handled += key; if (position < segment.range.start + window) return action }
                continue
            }
            if (position < deadline - LEAD_MS) {
                if (position >= start) {
                    armed += key
                    val next = action == Outcome.NextEpisode
                    prompt = Prompt(segment, ((deadline - position + 999) / 1_000).toInt(), next)
                    if (next && !prefetched) { prefetched = true; outcome = Outcome.Prefetch }
                }
            } else if (position < segment.range.end) {
                handled += key
                // A jump straight into the segment is the viewer's choice: no automatic skip.
                if (armed.remove(key)) return action
            } else handled += key
        }
        return outcome
    }
}
