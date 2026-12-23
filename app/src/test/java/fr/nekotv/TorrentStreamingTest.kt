package fr.nekotv

import fr.nekotv.torrent.TorrentSession
import org.junit.Assert.*
import org.junit.Test

class TorrentStreamingTest {
    @Test fun publicTrackersAreAddedOnceToAMagnet() {
        val magnet = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567&tr=udp%3A%2F%2Ftracker.opentrackr.org%3A1337%2Fannounce"
        val enriched = TorrentSession.withPublicTrackers(magnet)
        assertTrue(enriched.startsWith(magnet))
        assertEquals("tracker déjà présent non dupliqué", 1, Regex("opentrackr").findAll(enriched).count())
        assertEquals(TorrentSession.publicTrackers.size, Regex("&tr=").findAll(enriched).count())
        assertEquals("https://x/a.torrent", TorrentSession.withPublicTrackers("https://x/a.torrent"))
    }

    @Test fun readAheadCoversAboutTwentyFourMegabytes() {
        assertEquals(12, TorrentSession.readAheadWindow(100, 2 * 1024 * 1024, 5_000).count())
        assertEquals(64, TorrentSession.readAheadWindow(0, 16 * 1024, 5_000).count())
        assertEquals(8, TorrentSession.readAheadWindow(0, 16 * 1024 * 1024, 5_000).count())
        assertEquals(4990 until 5_000, TorrentSession.readAheadWindow(4990, 1024 * 1024, 5_000))
    }

    @Test fun torrentNativeCallsNeverRunOnTheMainThread() {
        // libtorrent calls block on the session lock; on the main thread they froze the app for 14 s.
        val source = java.io.File("src/main/java/fr/nekotv/torrent/TorrentSession.kt").readText()
        org.junit.Assert.assertFalse("MainScope", "MainScope()" in source)
        org.junit.Assert.assertTrue("CoroutineScope(SupervisorJob() + Dispatchers.IO)" in source)
    }
}
