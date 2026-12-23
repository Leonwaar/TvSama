package fr.nekotv

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [28])
class DownloadSelectionTest {
    private val magnet = "magnet:?xt=urn:btih:f9c77c4d7d97e1ad0d09eba348d62ca206c4d265"

    @Test fun aTorrentBeingPlayedIsSavedFromItsMagnetNotTheLoopbackServer() {
        val playing = VideoSource("DragsterPS", "http://127.0.0.1:8080/stream", "VF", "1080p", "Local Torrent", serverId = magnet, fileIndex = 2)
        val saved = OfflineDownloads.downloadableSource(playing)!!
        assertEquals("Torrentio", saved.provider)
        assertEquals(magnet, saved.url)
        assertEquals(2, saved.fileIndex)
    }

    @Test fun livesOfflineCopiesAndLoopbackUrlsAreNotOffered() {
        assertNull(OfflineDownloads.downloadableSource(VideoSource("TF1", "https://cdn.example/live.m3u8", "VF", "Auto", "TVradioZap")))
        assertNull(OfflineDownloads.downloadableSource(VideoSource("Copie", "file:///data/x.mkv", "VF", "1080p", "Torrent hors ligne")))
        assertNull(OfflineDownloads.downloadableSource(VideoSource("Local", "http://127.0.0.1/x.m3u8", "VF", "1080p", "Movix")))
        assertNull(OfflineDownloads.downloadableSource(VideoSource("Sans magnet", "https://x.example/t", "VF", "1080p", "Torrentio")))
    }

    @Test fun seasonDownloadPicksAReachableSourceInTheRequestedVersion() {
        val sources = listOf(
            VideoSource("PurStream VOSTFR", "https://cdn.example/a.m3u8", "VOSTFR", "1080p", "Movix", latencyMs = 100),
            VideoSource("Mort", "https://cdn.example/b.m3u8", "VF", "1080p", "Movix", reachable = false),
            VideoSource("Torrent", magnet, "VF", "1080p", "Torrentio", seeders = 40),
            VideoSource("Wiflix", "https://cdn.example/c.mp4", "VF", "720p", "Movix", latencyMs = 200))
        val best = OfflineDownloads.chooseDownloadSource(sources, "VF")!!
        assertEquals("VF", best.language)
        assertTrue(best.reachable)
        assertNull(OfflineDownloads.chooseDownloadSource(sources, "VO"))
    }

    @Test fun torrentSpeedIsReadable() {
        assertEquals("2,5 Mo/s", fr.nekotv.torrent.formatSpeed(2_500_000))
        assertEquals("640 ko/s", fr.nekotv.torrent.formatSpeed(640_000))
        assertEquals("En attente de pairs", fr.nekotv.torrent.formatSpeed(0))
    }
}
