package fr.nekotv.torrent

import fr.nekotv.VideoSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Choice of a torrent the swarm and the connection can sustain (Doctor Who S01E01, 26/12/2026). */
class TorrentPlayabilityTest {
    private val gb = 1L shl 30
    private val mb = 1L shl 20
    private fun torrent(name: String, quality: String, size: Long, seeders: Int, leechers: Int = -1) =
        VideoSource(name, "magnet:?xt=urn:btih:$name", "VF", quality, "Torrentio", mimeType = "application/x-bittorrent",
            seeders = seeders, leechers = leechers, sizeBytes = size)

    // Live tracker counts measured on 26/12/2026.
    private val imperium = torrent("IMPERIUM", "1080p", (3.34 * gb).toLong(), 13, 10)
    private val saisonVf = torrent("SaisonVF", "Non précisée", (319.49 * mb).toLong(), 6, 3)
    private val hdtv = torrent("HDTV", "Non précisée", (319.49 * mb).toLong(), 1, 0)
    private val bluray720 = torrent("Bluray720", "720p", (1.75 * gb).toLong(), 0, 0)

    @Test fun parsesPublishedSizes() {
        val parser = StremioManifestParser(null)
        assertEquals((1.75 * gb).toLong(), parser.sizeBytes("Doctor Who Saison 1\n👤 0 💾 1.75 GB ⚙️ Torrent9"))
        assertEquals((319.49 * mb).toLong(), parser.sizeBytes("👤 7 💾 319.49 MB ⚙️ Cpasbien"))
        assertEquals((1.5 * gb).toLong(), parser.sizeBytes("💾 1,5 GiB"))
        assertEquals(-1L, parser.sizeBytes("Doctor Who sans taille"))
    }

    @Test fun goodConnectionGetsTheBestQualityTheSwarmCanFeed() {
        val ranked = StreamQualityPicker.filterAndRank(listOf(saisonVf, hdtv, bluray720, imperium), connectionBytesPerSecond = 3_000_000)
        assertEquals(listOf("IMPERIUM", "SaisonVF", "HDTV"), ranked.map { it.name })
        assertTrue(ranked.first().playability >= 2)
    }

    @Test fun lightConnectionStartsALighterCopyFirst() {
        // 4 Mbit/s: the 1080p (≈10 Mbit/s) would stop every minute; the 319 MB copy (≈1 Mbit/s) plays.
        val ranked = StreamQualityPicker.filterAndRank(listOf(imperium, hdtv, saisonVf), connectionBytesPerSecond = 500_000)
        assertEquals(listOf("SaisonVF", "HDTV", "IMPERIUM"), ranked.map { it.name })
        assertEquals(0, ranked.last().playability)
    }

    @Test fun aSingleSeederCannotFeedA1080pEpisode() {
        val lonely = torrent("TRUNKDU92", "1080p", (5.85 * gb).toLong(), 1, 8)
        assertEquals(0, StreamQualityPicker.fit(lonely, 3_000_000, StreamQualityPicker.EPISODE_SECONDS))
        assertTrue(StreamQualityPicker.fit(lonely.copy(seeders = 40), 3_000_000, StreamQualityPicker.EPISODE_SECONDS) >= 2)
    }

    @Test fun aSingleSourceComesAfterAWellSharedCopy() {
        // S01E01, 26/12/2026: TARDiS 1080p H265 (876 MB) had 1 source and 4 clients.
        val tardis = torrent("TARDiS", "1080p", 876 * mb, 1, 4)
        assertEquals(1, StreamQualityPicker.fit(tardis, 3_000_000, StreamQualityPicker.EPISODE_SECONDS))
        val ranked = StreamQualityPicker.filterAndRank(listOf(tardis, hdtv, saisonVf, imperium), connectionBytesPerSecond = 3_000_000)
        assertEquals(listOf("IMPERIUM", "SaisonVF", "HDTV", "TARDiS"), ranked.map { it.name })
    }

    @Test fun deadTorrentsAreDroppedButAnActiveSwarmIsKept() {
        assertTrue(StreamQualityPicker.isDead(bluray720))
        assertTrue(StreamQualityPicker.isDead(bluray720.copy(leechers = -1)))
        assertFalse(StreamQualityPicker.isDead(bluray720.copy(leechers = 8)))
        assertFalse(StreamQualityPicker.isDead(hdtv))
        assertFalse(StreamQualityPicker.isDead(hdtv.copy(seeders = -1)))
    }

    @Test fun filmsAreComparedOverAFilmsLength() {
        val film = torrent("Film", "1080p", 8 * gb, 30)
        val asEpisode = StreamQualityPicker.fit(film, 2_500_000, StreamQualityPicker.EPISODE_SECONDS)
        val asFilm = StreamQualityPicker.fit(film, 2_500_000, StreamQualityPicker.runtimeSeconds("Film", emptyList()))
        assertTrue("$asFilm > $asEpisode", asFilm > asEpisode)
        assertEquals(StreamQualityPicker.ANIME_EPISODE_SECONDS, StreamQualityPicker.runtimeSeconds("Série", listOf("Animation")))
    }

    @Test fun connectionEstimateRisesFastAndFallsSlowly() {
        assertEquals(TorrentBandwidth.DEFAULT_BYTES_PER_SECOND, TorrentBandwidth.estimate(null))
        assertEquals(800_000L, TorrentBandwidth.blend(-1, 800_000))
        assertEquals(1_400_000L, TorrentBandwidth.blend(800_000, 2_000_000))
        // A weak swarm (100 KB/s) only lowers a 2 MB/s estimate by a fifth of the gap.
        assertEquals(1_620_000L, TorrentBandwidth.blend(2_000_000, 100_000))
    }

    @Test fun startWaitFollowsTheData() {
        assertTrue(TorrentSession.keepWaitingForStart(10_000, 0, 16 * 1024 * 1024))
        // 18 s with a single peer at 50 KB/s: give up and offer the next source.
        assertFalse(TorrentSession.keepWaitingForStart(18_500, 50_000, 512 * 1024))
        // 14 MB/s with 16 MB pieces (24/12/2026, 42 seeds): keep waiting, up to 45 s.
        assertTrue(TorrentSession.keepWaitingForStart(30_000, 14_000_000, 16 * 1024 * 1024))
        assertFalse(TorrentSession.keepWaitingForStart(45_000, 14_000_000, 16 * 1024 * 1024))
        // Metadata: 12 s without any peer, 20 s while peers are connected.
        assertFalse(TorrentSession.keepWaitingForMetadata(12_500, 0, false))
        assertTrue(TorrentSession.keepWaitingForMetadata(15_000, 2, false))
        assertFalse(TorrentSession.keepWaitingForMetadata(20_000, 2, false))
        assertTrue(TorrentSession.keepWaitingForMetadata(60_000, 0, true))
    }
}
