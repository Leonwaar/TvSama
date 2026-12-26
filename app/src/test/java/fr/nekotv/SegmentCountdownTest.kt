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

    @Test fun theCountdownShowsDuringTheSixSecondsBeforeTheIntroThenSkipsItRightAtItsStart() {
        val c = SegmentCountdown()
        val steps = (50_000L..60_000L step 250).map { it to (c.update(it, duration, segments, true) to c.prompt) }
        val prompts = steps.filter { it.second.second != null }
        assertEquals("rien avant les 6 s", 54_000L, prompts.first().first)
        assertTrue(prompts.all { it.second.second!!.segment == intro })
        assertEquals(6, SegmentCountdown().apply { update(54_000, duration, segments, true) }.prompt!!.secondsLeft)
        assertNull("pas pendant le générique", SegmentCountdown().apply { update(54_000, duration, segments, true); update(61_000, duration, segments, true) }.prompt)
        val skip = steps.first { it.second.first is SegmentCountdown.Outcome.Seek }
        assertEquals(SegmentCountdown.Outcome.Seek(150_000), skip.second.first)
        assertTrue("le saut part juste avant le début, jamais après", skip.first in 59_500L until 60_000L)
    }

    @Test fun anIntroAFewSecondsInIsSkippedAtItsStartNotLater() {
        val c = SegmentCountdown()
        val soon = SkipSegment("Passer le générique du début", IntroSegment(4_000, 60_000))
        val steps = (0L..6_000L step 100).map { it to c.update(it, duration, listOf(soon), true) }
        assertNotNull("le compte à rebours commence tout de suite", SegmentCountdown().apply { update(0, duration, listOf(soon), true) }.prompt)
        val skip = steps.first { it.second is SegmentCountdown.Outcome.Seek }
        assertTrue(skip.first in 3_700L until 4_000L)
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
        assertTrue(steps.any { it.first == SegmentCountdown.Outcome.NextEpisode })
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
        assertTrue(SegmentCountdown.Outcome.Seek(1_340_000) in result)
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
        assertTrue(play(c, 55_000, 60_000).any { it.first == SegmentCountdown.Outcome.Seek(150_000) })
    }
}

class SeekStepTest {
    @Test fun rewindAndForwardUseTheSameFifteenSeconds() = assertEquals(15_000L, PLAYER_SEEK_STEP_MS)
}

class SegmentsForTest {
    private val found = EpisodeSegments(intro = IntroSegment(166_020, 197_000))

    @Test fun lesReperesRestentQuandOnChangeDeSource() = kotlinx.coroutines.runBlocking {
        var asked = 0
        val kept = segmentsFor(found, null, "tt0436992", 7, 12, false) { _, _, _, _ -> asked++; null }
        assertEquals(found, kept)
        assertEquals("pas de nouvelle demande", 0, asked)
    }

    @Test fun sansReperesUnChangementDeSourceLesRedemande() = kotlinx.coroutines.runBlocking {
        assertEquals(found, segmentsFor(null, null, "tt0436992", 7, 12, false) { imdb, season, episode, _ ->
            found.takeIf { imdb == "tt0436992" && season == 7 && episode == 12 } })
    }
}
