package fr.nekotv.torrent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Session torrent gardée d'un épisode à l'autre du même pack, et préchargement de l'épisode suivant. */
class TorrentKeeperTest {
    private val sintel = "08ada5a7a6183aae1e09d831df6748d566095a10"

    @Test fun twoLinksOfOnePackShareTheirHashWhateverTheirTrackers() {
        val first = "magnet:?xt=urn:btih:${sintel.uppercase()}&tr=udp://a.example:80/announce"
        val second = "magnet:?xt=urn:btih:$sintel&dn=Episode+2&tr=udp://b.example:6969/announce"
        assertEquals(sintel, TorrentKeeper.infoHash(first))
        assertEquals(TorrentKeeper.infoHash(first), TorrentKeeper.infoHash(second))
        // Base32 form of the same hash (older clients and some trackers).
        assertEquals(sintel, TorrentKeeper.infoHash("magnet:?xt=urn:btih:BCW2LJ5GDA5K4HQJ3AY56Z2I2VTASWQQ"))
        assertNull(TorrentKeeper.infoHash("https://example.com/video.mp4"))
        assertNull(TorrentKeeper.infoHash("magnet:?xt=urn:btih:zz${sintel.drop(2)}"))
    }

    @Test fun onlyALiveSessionOfTheSameTorrentIsReused() {
        assertTrue(TorrentKeeper.reusable(sintel, sintel, TorrentState.Downloading))
        assertTrue(TorrentKeeper.reusable(sintel, sintel, TorrentState.Idle))
        assertFalse(TorrentKeeper.reusable(sintel, "1".repeat(40), TorrentState.Downloading))
        assertFalse(TorrentKeeper.reusable(sintel, sintel, TorrentState.Stopped))
        assertFalse(TorrentKeeper.reusable(sintel, sintel, TorrentState.Error))
        assertFalse(TorrentKeeper.reusable(null, null, TorrentState.Downloading))
    }

    @Test fun aProjectorKeepsTheSessionLessLongAndPreloadsLater() {
        assertTrue(TorrentKeeper.graceMs(lowResource = true) < TorrentKeeper.graceMs(lowResource = false))
        assertTrue(TorrentKeeper.preloadThreshold(lowResource = true) > TorrentKeeper.preloadThreshold(lowResource = false))
    }

    @Test fun preloadWaitsForTheCurrentEpisodeToBeWellAlong() {
        val size = 400L shl 20
        assertFalse(TorrentSession.preloadReady(size / 2, size, .60f))
        assertTrue(TorrentSession.preloadReady(size * 2 / 3, size, .60f))
        assertFalse(TorrentSession.preloadReady(size * 2 / 3, size, .85f))
        assertFalse(TorrentSession.preloadReady(0, 0, .60f))
    }

    @Test fun preloadTakesTheNextStartAndTailButNeverThePiecesOfTheEpisodeWatched() {
        // Episode 2 starts in piece 120, which it shares with the end of episode 1 (100..120).
        val (head, tail) = TorrentSession.startPieces(120, 240, 1 shl 20, 120L shl 20, mp4 = false)
        val pieces = TorrentSession.preloadPieces(120, 130, head, tail, current = 100..120)
        assertFalse(120 in pieces)
        assertTrue("$pieces", (121..130).all { it in pieces })
        assertTrue("$pieces", tail.all { it in pieces })
        assertEquals(pieces.distinct(), pieces)
    }
}
