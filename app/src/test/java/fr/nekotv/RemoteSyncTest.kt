package fr.nekotv

import android.app.Application
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The phone does the work, the TV answers: nothing is rewritten on the TV while nothing changes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class RemoteSyncTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val show = Anime("Saiki Kusuo", "Série", listOf(Episode("Un", "", emptyList(), id = "e1", number = 1, seasonNumber = 1),
        Episode("Deux", "", emptyList(), id = "e2", number = 2, seasonNumber = 1)), id = "saiki", provider = "Test")

    @After fun cleanup() {
        RemoteLink.stop()
        RemoteLink.disconnect(context)
        RemoteLink.playback = RemotePlayback()
        while (RemoteLink.commands.tryReceive().isSuccess) { }
        context.getSharedPreferences("tvsama_library", 0).edit().clear().commit()
    }

    @Test fun anUnchangedLibraryIsNeitherResentNorRewritten() = runBlocking {
        RemoteLink.pair(context, RemoteLink.start(context))
        LibraryStore(context).mergeHistory(listOf(SavedPlayback(show, "e1", "Un", 60_000, 1_200_000, 1, 1, 1_000)))
        RemoteLink.sync(context)
        val library = context.getSharedPreferences("tvsama_library", 0)
        val settings = context.getSharedPreferences("tvsama_settings", 0)
        assertEquals(LibraryStore(context).libraryHash(), settings.getLong("remote_known", 0))
        val writes = java.util.concurrent.atomic.AtomicInteger()
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> writes.incrementAndGet() }
        library.registerOnSharedPreferenceChangeListener(listener)
        repeat(3) { RemoteLink.sync(context) }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        library.unregisterOnSharedPreferenceChangeListener(listener)
        assertEquals("nothing new: no write on either side", 0, writes.get())
    }

    @Test fun historyMergeWritesOnlyWhatIsNew() {
        val store = LibraryStore(context)
        val entry = SavedPlayback(show, "e1", "Un", 60_000, 1_200_000, 1, 1, 1_000)
        store.mergeHistory(listOf(entry))
        val before = context.getSharedPreferences("tvsama_library", 0).getString("history", "")
        store.mergeHistory(listOf(entry))
        store.mergeHistory(emptyList())
        assertSame("the same history string: nothing was rewritten", before, context.getSharedPreferences("tvsama_library", 0).getString("history", ""))
        store.mergeHistory(listOf(entry.copy(position = 90_000, updatedAt = 2_000)))
        assertEquals(90_000L, store.history().single().position)
    }

    @Test fun maListeIsJoinedOnFirstPairingThenTheNewerListWins() {
        val store = LibraryStore(context)
        val dune = Anime("Dune", "Film", emptyList(), id = "dune", provider = "Test")
        val alien = Anime("Alien", "Film", emptyList(), id = "alien", provider = "Test")
        val heat = Anime("Heat", "Film", emptyList(), id = "heat", provider = "Test")
        context.getSharedPreferences("tvsama_library", 0).edit().putString("favorites", "[]").commit()
        store.setFavorite(dune, true)
        context.getSharedPreferences("tvsama_library", 0).edit().remove("favorites_at").commit()
        // Neither list dated yet: both are kept.
        store.mergeFavorites(listOf(alien), 0)
        assertEquals(setOf("Dune", "Alien"), store.favorites().map { it.title }.toSet())
        assertTrue(store.favoritesAt() > 0)
        // A newer list from the other device replaces this one (a removal there is a removal here).
        store.mergeFavorites(listOf(heat), store.favoritesAt() + 10)
        assertEquals(listOf("Heat"), store.favorites().map { it.title })
        // An older one changes nothing.
        store.mergeFavorites(listOf(alien), 5)
        assertEquals(listOf("Heat"), store.favorites().map { it.title })
    }

    @Test fun theStatePollCarriesTheTitleOnceAndKeepsIt() = runBlocking {
        RemoteLink.pair(context, RemoteLink.start(context))
        RemoteLink.playback = RemotePlayback("Saiki Kusuo", 30_000, 1_200_000, true, false, true, show, show.episodes[0], "VOSTFR")
        val first = RemoteLink.poll(context)
        assertEquals(remoteMediaKey(show, show.episodes[0]), first.playback.mediaKey)
        assertEquals(2, first.playback.anime?.episodes?.size)
        assertEquals("VOSTFR", first.playback.language)
        RemoteLink.playback = RemoteLink.playback.copy(position = 31_000)
        val second = RemoteLink.poll(context)
        assertEquals(31_000L, second.playback.position)
        assertEquals("the phone keeps the details it already received", "e1", second.playback.episode?.id)
        assertNotNull(second.playback.anime)
        assertEquals(true, RemoteLink.reachable.value)
    }

    @Test fun theTvServersTravelOnceAndThePhoneSwitchesBetweenThem() = runBlocking {
        RemoteLink.pair(context, RemoteLink.start(context))
        val web = VideoSource("Purstream", "https://cdn.example/a.m3u8", "VF", "1080p", "Purstream")
        val torrent = VideoSource("Torrentio", "magnet:?xt=urn:btih:abc", "VF", "1080p", "Torrentio", mimeType = "application/x-bittorrent", seeders = 45)
        RemoteLink.playerSources = listOf(web, torrent); RemoteLink.playingUrl = web.url
        RemoteLink.playback = RemotePlayback("Saiki Kusuo", 30_000, 1_200_000, true, false, true, show, show.episodes[0], "VF", sleepLeft = 1_500_000)
        val first = RemoteLink.poll(context)
        assertEquals(listOf("Purstream · 1080p · VF", "Torrentio · 1080p · VF · 45 pairs"), first.playback.sources)
        assertEquals(0, first.playback.sourceIndex)
        assertEquals(1_500_000L, first.playback.sleepLeft)
        RemoteLink.playingUrl = torrent.url
        val second = RemoteLink.poll(context)
        assertEquals("the phone keeps the list it already holds", first.playback.sources, second.playback.sources)
        assertEquals(1, second.playback.sourceIndex)
        RemoteLink.playerSources = listOf(web)
        assertEquals("a changed list travels again", listOf("Purstream · 1080p · VF"), RemoteLink.poll(context).playback.sources)
        RemoteLink.send(context, RemoteCommand(action = "source", position = 1, query = "Torrentio · 1080p · VF · 45 pairs"))
        assertEquals("source", RemoteLink.commands.tryReceive().getOrNull()?.action)
        assertTrue(runCatching { RemoteLink.send(context, RemoteCommand(action = "source", position = 40)) }.isFailure)
        RemoteLink.playerSources = emptyList(); RemoteLink.playingUrl = ""
    }

    @Test fun theSleepTimerCanBeTurnedOffFromThePhone() {
        assertEquals(0, RemoteCommand(action = "sleep", position = SLEEP_OFF).sleepMinutes())
        assertEquals("an older phone without a duration still gets 30 min", 30, RemoteCommand(action = "sleep").sleepMinutes())
        assertEquals(90, RemoteCommand(action = "sleep", position = 90).sleepMinutes())
        assertEquals(30, RemoteCommand(action = "sleep", position = 7).sleepMinutes())
    }

    @Test fun theTvIsFoundAgainOnTheWifiByItsFingerprint() = runBlocking {
        val payload = RemoteLink.start(context)
        RemoteLink.pair(context, payload)
        val token = android.net.Uri.parse(payload).getQueryParameter("token")!!
        val fingerprint = RemoteLink.fingerprint(token)
        assertEquals(16, fingerprint.length)
        assertFalse("the token itself never travels", fingerprint.contains(token))
        assertTrue(RemoteLink.discoveryAnswer("TVSAMA?$fingerprint", token))
        assertFalse(RemoteLink.discoveryAnswer("TVSAMA?0000000000000000", token))
        RemoteLink.resetDiscoveryPace()
        assertEquals("127.0.0.1", RemoteLink.rediscover(context, listOf(java.net.InetAddress.getByName("127.0.0.1"))))
        // At most one search every 20 s.
        assertNull(RemoteLink.rediscover(context, listOf(java.net.InetAddress.getByName("127.0.0.1"))))
    }

    @Test fun olderPhonesStillGetAFullSnapshot() {
        val snapshot = RemoteLink.decodeSnapshot("""{"playback":{"title":"T"},"history":[],"hidden":{}}""")
        assertFalse(snapshot.unchanged)
        assertNull(snapshot.favorites)
        val command = RemoteLink.decodeCommand("""{"action":"sync","history":[],"hidden":{}}""")
        assertEquals(0L, command.known)
        assertNull(command.favorites)
    }

    @Test fun aMinimalFrameFromAnotherClientDecodes() {
        val command = RemoteLink.decodeCommand("""{"token":"abc","action":"pair"}""")
        assertEquals("pair", command.action)
        assertTrue(command.history.isEmpty())
    }

    @Test fun webStreamsTravelFirstAndTorrentsOnlyAsMagnets() {
        val web = VideoSource("Purstream", "https://cdn.example/master.m3u8", "VF", "1080p", "Purstream")
        val torrent = VideoSource("Torrentio", "magnet:?xt=urn:btih:abc", "VF", "1080p", "Torrentio", mimeType = "application/x-bittorrent")
        val local = VideoSource("Local", "file:///sdcard/film.mp4", "VF", "1080p", "Personnel")
        assertTrue(remoteTransportable(web)); assertTrue(remoteTransportable(torrent)); assertFalse(remoteTransportable(local))
        assertFalse("a magnet must be declared as a torrent", remoteTransportable(torrent.copy(mimeType = "video/mp4")))
        assertEquals(listOf(web, torrent), remoteSources(torrent, listOf(local, web)))
        val command = RemoteLink.decodeCommand("""{"action":"play","anime":{"title":"T","tag":"Film"},"sources":[{"name":"T","url":"magnet:?xt=urn:btih:abc","language":"VF","quality":"Auto","provider":"Torrentio","mimeType":"application/x-bittorrent"}]}""")
        assertEquals("magnet:?xt=urn:btih:abc", command.sources.single().url)
        assertTrue(runCatching { RemoteLink.decodeCommand("""{"action":"play","anime":{"title":"T","tag":"Film"},"sources":[{"name":"T","url":"file:///x","language":"VF","quality":"Auto","provider":"P"}]}""") }.isFailure)
    }

    @Test fun remoteTimesReadLikeAPlayer() {
        assertEquals("0:05", remoteClock(5_000))
        assertEquals("12:05", remoteClock(725_000))
        assertEquals("1:02:05", remoteClock(3_725_000))
        assertEquals("0:00", remoteClock(-1))
    }
}
