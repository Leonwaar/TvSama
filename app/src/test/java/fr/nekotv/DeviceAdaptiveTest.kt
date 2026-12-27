package fr.nekotv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Tampons, préchargements et mesures selon la puissance de l'appareil. */
class DeviceAdaptiveTest {
    private val gb = 1024L * 1024 * 1024

    @Test fun playbackBufferFollowsTheDevice() {
        val projector = PlayerBuffers.plan(2 * gb, lowResource = true, torrent = true)
        assertEquals(32 shl 20, projector.bytes)
        assertEquals(30_000, projector.maxMs)
        val mid = PlayerBuffers.plan(3 * gb, lowResource = false, torrent = false)
        val strong = PlayerBuffers.plan(8 * gb, lowResource = false, torrent = false)
        assertTrue(mid.bytes < strong.bytes && mid.maxMs < strong.maxMs)
        // A torrent read locally keeps more time ahead, with the same memory ceiling.
        val strongTorrent = PlayerBuffers.plan(8 * gb, lowResource = false, torrent = true)
        assertTrue(strongTorrent.maxMs > strong.maxMs)
        assertEquals(strong.bytes, strongTorrent.bytes)
        // Unknown memory: the roomy plan, as before (ExoPlayer's own defaults were larger still).
        assertEquals(strong, PlayerBuffers.plan(0, lowResource = false, torrent = false))
        for (plan in listOf(projector, mid, strong, strongTorrent)) assertTrue(plan.playbackMs <= plan.rebufferMs && plan.rebufferMs <= plan.minMs)
    }

    @Test fun nextEpisodePrefetchIsLargerWhereThereIsRoom() {
        assertEquals(2L shl 20, PlaybackCache.prefetchBytes(lowResource = true))
        assertTrue(PlaybackCache.prefetchBytes(lowResource = false) > PlaybackCache.prefetchBytes(lowResource = true))
    }

    @Test fun deviceIsBusyWithoutAMeasureOrWhenTheAppTakesMostCores() {
        assertTrue(DeviceLoad.overloaded(0, 5_000, 4, powerSave = false, lowMemory = false, measured = false))
        assertTrue(DeviceLoad.overloaded(0, 5_000, 4, powerSave = true, lowMemory = false, measured = true))
        assertTrue(DeviceLoad.overloaded(0, 5_000, 4, powerSave = false, lowMemory = true, measured = true))
        assertFalse(DeviceLoad.overloaded(4_000, 5_000, 4, powerSave = false, lowMemory = false, measured = true))
        assertTrue(DeviceLoad.overloaded(16_000, 5_000, 4, powerSave = false, lowMemory = false, measured = true))
    }

    @Test fun isoDaysParseWithoutExceptions() {
        assertEquals(LocalDate.of(2026, 12, 16), isoDay("2026-12-16"))
        assertEquals(LocalDate.of(2024, 2, 29), isoDay("2024-02-29"))
        for (bad in listOf(null, "", "2026", "2026-13-01", "2026-02-30", "2025-02-29", "2026-1-05", "2026-12-16T10:00", "abcd-ef-gh"))
            assertNull(bad, isoDay(bad))
        assertEquals(LocalDate.of(2026, 12, 16), isoDay("2026-12-16T10:00".take(10)))
    }

    @Test fun cinemaRowStaysOutOfSeriesAndAnimation() {
        assertTrue("Tous" in CINEMA_CATEGORIES && "Films" in CINEMA_CATEGORIES)
        assertFalse("Séries" in CINEMA_CATEGORIES || "Animation" in CINEMA_CATEGORIES)
    }
}
