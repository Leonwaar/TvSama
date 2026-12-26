package fr.nekotv.torrent

import fr.nekotv.VideoSource
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.ByteBuffer

class TorrentHealthTest {
    private val hashA = "4272fc749cdbefdc0bc66227cc3862653fc27289"
    private val hashB = "94ba730d432341349a906291dfe492b36da2697d"

    @Before fun reset() = TorrentHealth.resetForTests()
    @After fun clean() = TorrentHealth.resetForTests()

    private fun torrent(hash: String, seeders: Int) = VideoSource("Doctor Who VF", "magnet:?xt=urn:btih:$hash&tr=udp://tracker.example.org:1337/announce",
        "VF", "1080p", "Torrentio", mimeType = "application/x-bittorrent", seeders = seeders)

    @Test fun buildsBep15Requests() {
        val connect = TorrentHealth.connectRequest(0x01020304)
        assertEquals(16, connect.size)
        ByteBuffer.wrap(connect).run { assertEquals(0x41727101980L, long); assertEquals(0, int); assertEquals(0x01020304, int) }
        val scrape = TorrentHealth.scrapeRequest(77L, 9, listOf(hashA, hashB))
        assertEquals(16 + 40, scrape.size)
        ByteBuffer.wrap(scrape).run { assertEquals(77L, long); assertEquals(2, int); assertEquals(9, int) }
        assertArrayEquals(ByteArray(20) { hashA.substring(it * 2, it * 2 + 2).toInt(16).toByte() }, scrape.copyOfRange(16, 36))
    }

    @Test fun parsesAnswersAndRejectsForeignOnes() {
        val connect = ByteBuffer.allocate(16).putInt(0).putInt(5).putLong(1234L).array()
        assertEquals(1234L, TorrentHealth.parseConnect(connect, 16, 5))
        assertNull(TorrentHealth.parseConnect(connect, 16, 6))
        val scrape = ByteBuffer.allocate(32).putInt(2).putInt(8).putInt(13).putInt(400).putInt(10).putInt(0).putInt(3).putInt(0).array()
        assertEquals(mapOf(hashA to (13 to 10), hashB to (0 to 0)), TorrentHealth.parseScrape(scrape, 32, 8, listOf(hashA, hashB)))
        // Error answer (action 3) or a reply to another request.
        val error = ByteBuffer.allocate(32).putInt(3).putInt(8).array()
        assertNull(TorrentHealth.parseScrape(error, 32, 8, listOf(hashA, hashB)))
        assertNull(TorrentHealth.parseScrape(scrape, 32, 9, listOf(hashA, hashB)))
        assertNull(TorrentHealth.parseScrape(scrape, 20, 8, listOf(hashA, hashB)))
    }

    @Test fun trackersOfTheMagnetComeFirstAndOnlyUdp() {
        val trackers = TorrentHealth.udpTrackers(listOf("magnet:?xt=urn:btih:$hashA&tr=udp%3A%2F%2Fown.example.org%3A6969%2Fannounce&tr=http://web.example.org/announce"),
            public = listOf("udp://tracker.opentrackr.org:1337/announce", "http://tracker.dler.org:6969/announce"))
        assertEquals(listOf("own.example.org" to 6969, "tracker.opentrackr.org" to 1337), trackers)
    }

    @Test fun liveCountsReplacePublishedOnes() = runBlocking {
        // Doctor Who S01, 26/12/2026: the add-on said 4 and 7, the trackers 13 and 1.
        val answers = mapOf("a.example" to mapOf(hashA to (13 to 10), hashB to (1 to 0)), "b.example" to mapOf(hashA to (9 to 4), hashB to (0 to 0)))
        val refreshed = TorrentHealth.refresh(listOf(torrent(hashA, 4), torrent(hashB, 7)), budgetMs = 500,
            public = listOf("udp://a.example:1/announce", "udp://b.example:2/announce", "udp://c.example:3/announce")) { host, _, _, _ ->
            answers[host] ?: error("hors ligne")
        }
        assertEquals(listOf(13, 1), refreshed.map { it.seeders })
        assertEquals(listOf(10, 0), refreshed.map { it.leechers })
        assertEquals(TorrentHealth.Swarm(13, 10, 2), TorrentHealth.check(listOf(hashA), emptyList())[hashA])
    }

    @Test fun deadOnlyWhenTwoTrackersAgreeAndKeptWhenUnreachable() = runBlocking {
        val published = torrent(hashA, 7)
        // A single answer is not enough to call a torrent dead.
        val oneAnswer = TorrentHealth.refresh(listOf(published), budgetMs = 500, public = emptyList()) { _, _, hashes, _ -> hashes.associateWith { 0 to 0 } }
        assertEquals(7, oneAnswer.single().seeders)

        TorrentHealth.resetForTests()
        val confirmed = TorrentHealth.refresh(listOf(published), budgetMs = 500, public = listOf("udp://other.example.org:80/announce")) { _, _, hashes, _ ->
            hashes.associateWith { 0 to 1 }
        }
        assertEquals(0, confirmed.single().seeders)
        assertEquals(1, confirmed.single().leechers)

        TorrentHealth.resetForTests()
        val blocked = TorrentHealth.refresh(listOf(published), budgetMs = 500, public = listOf("udp://other.example.org:80/announce")) { _, _, _, _ ->
            throw java.net.SocketTimeoutException()
        }
        assertEquals(7, blocked.single().seeders)
    }

    @Test fun directSourcesAreLeftAlone() = runBlocking {
        val direct = VideoSource("Uqload", "https://example.org/v.mp4", "VF", "720p", "Frembed")
        assertEquals(listOf(direct), TorrentHealth.refresh(listOf(direct)) { _, _, _, _ -> error("aucun tracker ne doit être appelé") })
    }

    @Test fun slowTrackersDoNotHoldTheSearch() = runBlocking {
        val started = System.currentTimeMillis()
        val live = TorrentHealth.check(listOf(hashA), listOf("slow.example" to 1, "fast.example" to 2), budgetMs = 300,
            scrape = { host, _, hashes, _ -> if (host == "slow.example") Thread.sleep(5_000); hashes.associateWith { 3 to 2 } })
        assertTrue("attente ${System.currentTimeMillis() - started} ms", System.currentTimeMillis() - started < 1_500)
        assertEquals(TorrentHealth.Swarm(3, 2, 1), live[hashA])
    }

    @Test fun answersAreCachedForTheNextEpisode() = runBlocking {
        var calls = 0
        val scrape: (String, Int, List<String>, Int) -> Map<String, Pair<Int, Int>> = { _, _, hashes, _ -> calls++; hashes.associateWith { 5 to 1 } }
        TorrentHealth.check(listOf(hashA), listOf("a.example" to 1), budgetMs = 300, scrape = scrape, now = 1_000_000)
        TorrentHealth.check(listOf(hashA), listOf("a.example" to 1), budgetMs = 300, scrape = scrape, now = 1_000_000 + 60_000)
        assertEquals(1, calls)
        TorrentHealth.check(listOf(hashA), listOf("a.example" to 1), budgetMs = 300, scrape = scrape, now = 1_000_000 + 20 * 60_000)
        assertEquals(2, calls)
    }
}
