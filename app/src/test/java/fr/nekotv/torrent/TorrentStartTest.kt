package fr.nekotv.torrent

import fr.nekotv.torrent.TorrentSession.Companion.PeerRate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Start of a torrent: pieces asked for at once, and peers that hold back the piece the player needs. */
class TorrentStartTest {
    @Test fun mp4IndexAtTheEndIsAskedForAtOnce() {
        // Sintel: 129 MB MP4, 128 KB pieces, index (moov, 600 KB) in the last 5 pieces 981–986.
        val (head, tail) = TorrentSession.startPieces(0, 986, 131_072, 129_241_752, mp4 = true)
        assertEquals(1..7, head)
        assertTrue("$tail", 977 in tail && tail.last == 986)
        // A 4 GB film with 8 MB pieces: one piece of the tail (8 MB cap), two of the head.
        val (filmHead, filmTail) = TorrentSession.startPieces(10, 500, 8 shl 20, 4L shl 30, mp4 = true)
        assertEquals(11..11, filmHead)
        assertEquals(499..500, filmTail)
        // Matroska: only the last two pieces (cues).
        assertEquals(985..986, TorrentSession.startPieces(0, 986, 131_072, 129_241_752, mp4 = false).second)
        // A file of three pieces: head and tail never overlap.
        val (smallHead, smallTail) = TorrentSession.startPieces(0, 2, 131_072, 300_000, mp4 = true)
        assertTrue(smallHead.last < smallTail.first || smallTail.isEmpty())
    }

    private fun swarm(fast: Int, slow: Int, slowRate: Int = 2_000) =
        List(fast) { PeerRate("10.0.0.$it", 300_000, 4) } + List(slow) { PeerRate("10.0.1.$it", slowRate, 2) }

    @Test fun tricklingPeersAreDroppedAfterThreeSeconds() {
        val strikes = HashMap<String, Int>()
        val peers = swarm(fast = 10, slow = 6)
        assertEquals(emptyList<String>(), TorrentSession.tricklers(peers, strikes))
        assertEquals(emptyList<String>(), TorrentSession.tricklers(peers, strikes))
        val dropped = TorrentSession.tricklers(peers, strikes)
        assertEquals(4, dropped.size) // a quarter of 16 peers at once
        assertTrue(dropped.all { it.startsWith("10.0.1.") })
    }

    @Test fun aFastPeerWithAQueueItCannotSendIsDroppedToo() {
        // 120 KB/s with 200 blocks (3.2 MB) asked: 27 s before the last one arrives.
        val peers = swarm(fast = 10, slow = 0) + PeerRate("10.0.3.1", 120_000, 200)
        val strikes = HashMap<String, Int>()
        repeat(2) { assertEquals(emptyList<String>(), TorrentSession.tricklers(peers, strikes)) }
        assertEquals(listOf("10.0.3.1"), TorrentSession.tricklers(peers, strikes))
        // The same peer with 3 s of requests is fine.
        val normal = swarm(fast = 10, slow = 0) + PeerRate("10.0.3.1", 120_000, 20)
        repeat(4) { assertEquals(emptyList<String>(), TorrentSession.tricklers(normal, HashMap())) }
    }

    @Test fun aPeerThatRecoversIsForgiven() {
        val strikes = HashMap<String, Int>()
        val slow = swarm(fast = 10, slow = 1)
        TorrentSession.tricklers(slow, strikes)
        TorrentSession.tricklers(slow, strikes)
        TorrentSession.tricklers(swarm(fast = 10, slow = 1, slowRate = 200_000), strikes)
        assertEquals(emptyList<String>(), TorrentSession.tricklers(slow, strikes))
    }

    @Test fun idlePeersWithoutOurRequestsAndSmallSwarmsAreKept() {
        val idle = swarm(fast = 10, slow = 0) + List(6) { PeerRate("10.0.2.$it", 0, 0) }
        val strikes = HashMap<String, Int>()
        repeat(4) { assertEquals(emptyList<String>(), TorrentSession.tricklers(idle, strikes)) }
        // Eight peers or fewer (Doctor Who S01 VF, 26/12/2026: 6 sources and 2 clients): nobody is dropped.
        val small = swarm(fast = 4, slow = 4)
        repeat(4) { assertEquals(emptyList<String>(), TorrentSession.tricklers(small, strikes)) }
        // Too few peers deliver to judge the others.
        val starting = swarm(fast = 2, slow = 12)
        repeat(4) { assertEquals(emptyList<String>(), TorrentSession.tricklers(starting, strikes)) }
    }

    @Test fun theStartBufferGrowsWhenTheSwarmBarelyKeepsUp() {
        val episode = 350L shl 20 // 350 Mo pour 45 min : environ 136 Ko/s
        val fast = TorrentSession.startBuffer(episode, 45 * 60, 1_000_000)
        val slow = TorrentSession.startBuffer(episode, 45 * 60, 84_000)
        assertEquals("6 s de vidéo, au moins 1 Mo", 1L shl 20, fast)
        assertTrue("30 s quand le débit est sous celui de la vidéo", slow in (3L shl 20)..(5L shl 20))
        // Un gros fichier : jamais plus de 48 Mo d'attente.
        assertEquals(48L shl 20, TorrentSession.startBuffer(30L shl 30, 110 * 60, 100_000))
        // Un tout petit fichier n'attend pas plus que lui-même.
        assertEquals(200_000L, TorrentSession.startBuffer(200_000L, 45 * 60, 0))
    }

    @Test fun aSmallSwarmNeverMakesTheConnectionLookSlower() {
        assertTrue(TorrentBandwidth.learns(2_500_000, 3_000_000, peers = 2))
        assertTrue(!TorrentBandwidth.learns(2_500_000, 84_000, peers = 2))
        assertTrue(TorrentBandwidth.learns(2_500_000, 1_200_000, peers = 25))
    }
}
