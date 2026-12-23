package fr.nekotv

import org.junit.Assert.*
import org.junit.Test

class SegmentCountdownTest {
    private val intro = SkipSegment("Passer le générique du début", IntroSegment(60_000, 150_000))
    private val outro = SkipSegment("Passer le générique de fin", IntroSegment(1_300_000, 1_390_000), ending = true)
    private val duration = 1_400_000L
    private val segments = listOf(intro, outro)

    private fun play(c: SegmentCountdown, from: Long, to: Long, hasNext: Boolean = true) =
        (from..to step 250).map { c.update(it, duration, segments, hasNext) to c.prompt }

    @Test fun theCountdownShowsOnlyDuringTheSixSecondsBeforeTheIntroThenSkipsIt() {
        val c = SegmentCountdown()
        val steps = play(c, 50_000, 60_000)
        assertTrue("rien avant les 6 s", steps.filter { (_, prompt) -> prompt != null }.size == (6_000 / 250))
        assertTrue(steps.filter { it.second != null }.all { it.second!!.segment == intro })
        assertEquals(6, c.let { SegmentCountdown().apply { update(54_000, duration, segments, true) }.prompt!!.secondsLeft })
        assertNull("pas pendant le générique", SegmentCountdown().apply { update(54_000, duration, segments, true); update(61_000, duration, segments, true) }.prompt)
        assertEquals(SegmentCountdown.Outcome.Seek(150_000), steps.last().first)
    }

    @Test fun declinedIntroPlaysNormally() {
        val c = SegmentCountdown()
        play(c, 55_000, 56_000)
        c.decline()
        assertTrue(play(c, 56_250, 70_000).all { it.first == SegmentCountdown.Outcome.None && it.second == null })
    }

    @Test fun aJumpIntoTheIntroIsNotSkipped() {
        val c = SegmentCountdown()
        c.update(10_000, duration, segments, true)
        assertEquals(SegmentCountdown.Outcome.None, c.update(70_000, duration, segments, true))
        assertNull(c.prompt)
    }

    @Test fun outroPrefetchesWhenTheCountdownAppearsThenStartsTheNextEpisode() {
        val c = SegmentCountdown()
        val steps = play(c, 1_290_000, 1_300_000)
        val prefetch = steps.indexOfFirst { it.first == SegmentCountdown.Outcome.Prefetch }
        assertTrue(prefetch >= 0 && steps[prefetch].second!!.nextEpisode)
        assertEquals("une seule précharge", 1, steps.count { it.first == SegmentCountdown.Outcome.Prefetch })
        assertEquals(SegmentCountdown.Outcome.NextEpisode, steps.last().first)
    }

    @Test fun withoutNextEpisodeTheOutroIsLeftAlone() {
        val c = SegmentCountdown()
        assertTrue(play(c, 1_290_000, 1_310_000, hasNext = false).all { it.first == SegmentCountdown.Outcome.None && it.second == null })
    }

    @Test fun creditsBeforeAPostCreditsSceneJumpToTheScene() {
        val c = SegmentCountdown()
        val scene = IntroSegment(1_340_000, 1_370_000)
        val credits = outro.copy(range = IntroSegment(1_300_000, 1_340_000))
        val result = (1_294_000L..1_300_000L step 250).map { c.update(it, duration, listOf(credits), true, scene) }
        assertEquals(SegmentCountdown.Outcome.Seek(1_340_000), result.last())
    }

    @Test fun anIntroAtTheVeryStartIsSkippedAtOnce() {
        val c = SegmentCountdown()
        val early = SkipSegment("Passer le générique du début", IntroSegment(0, 90_000))
        assertEquals(SegmentCountdown.Outcome.Seek(90_000), c.update(0, duration, listOf(early), true))
        assertEquals(null, c.prompt)
        // Coming back to the start afterwards plays the intro: it was already skipped once.
        assertEquals(SegmentCountdown.Outcome.None, c.update(0, duration, listOf(early), true))
        // A seek deep into an opening intro is left alone.
        assertEquals(SegmentCountdown.Outcome.None, SegmentCountdown().update(40_000, duration, listOf(early), true))
    }

    @Test fun seekingBackBeforeTheCountdownReArmsIt() {
        val c = SegmentCountdown()
        play(c, 55_000, 60_000)
        assertNotNull(SegmentCountdown().apply { update(55_000, duration, segments, true) }.prompt)
        c.update(20_000, duration, segments, true)
        assertEquals(SegmentCountdown.Outcome.Seek(150_000), play(c, 55_000, 60_000).last().first)
    }
}

class SeekStepTest {
    @Test fun rewindAndForwardUseTheSameFifteenSeconds() = assertEquals(15_000L, PLAYER_SEEK_STEP_MS)
}
