package fr.nekotv.torrent

import android.app.Application
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Les extensions de torrents se réordonnent et se renouvellent sans intervention. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class StremioAddonsTest {
    private val prefs get() = RuntimeEnvironment.getApplication().getSharedPreferences("tvsama_settings", 0)
    private val day = 24 * 60 * 60_000L
    private val now = 1_900_000_000_000L
    private val torrentio = StremioAddons.base(StremioAddons.SEEDS[0])
    private val peerflix = "https://addon.peerflix.mov"
    private val reference = """{"streams":[{"title":"Inception.2010.MULTi.VFF.1080p","infoHash":"abc123"}]}"""

    @Before fun reset() { prefs.edit().clear().commit() }

    @Test fun `a dead instance moves behind the ones that answer`() {
        repeat(3) { StremioAddons.record(prefs, torrentio, false, now - 1_000) }
        StremioAddons.record(prefs, peerflix, true, now - 1_000)
        val order = StremioAddons.order(StremioAddons.SEEDS[0] + "/manifest.json", StremioAddons.load(prefs), now)
        assertEquals(peerflix, order.first())
        assertFalse("une instance morte n'est pas réessayée avant un jour", torrentio in order)
        // Un jour plus tard, elle est ressondée en dernier recours.
        assertEquals(torrentio, StremioAddons.order(StremioAddons.SEEDS[0], StremioAddons.load(prefs), now + day).last())
    }

    @Test fun `the configured address is tried first while it answers`() {
        StremioAddons.record(prefs, peerflix, true, now)
        assertEquals(torrentio, StremioAddons.order(StremioAddons.SEEDS[0] + "/manifest.json", StremioAddons.load(prefs), now).first())
    }

    @Test fun `a new add-on from the collection joins when it serves real torrents`() {
        val collection = """[
          {"transportUrl":"https://nouveau.example/manifest.json","manifest":{"resources":["stream"],"types":["movie","series"],"idPrefixes":["tt"]}},
          {"transportUrl":"https://notes.example/manifest.json","manifest":{"resources":["stream"],"types":["movie","series"],"idPrefixes":["tt"]}},
          {"transportUrl":"https://reglage.example/manifest.json","manifest":{"resources":["stream"],"types":["movie","series"],"behaviorHints":{"configurationRequired":true}}},
          {"transportUrl":"https://catalogue.example/manifest.json","manifest":{"resources":["catalog","meta"],"types":["movie","series"]}}
        ]"""
        val asked = mutableListOf<String>()
        StremioAddons.maintain(prefs, { url ->
            asked += url
            when {
                url == StremioAddons.COLLECTION_URL -> collection
                url.startsWith("https://nouveau.example/") -> reference
                url.startsWith("https://notes.example/") -> """{"streams":[{"title":"Avis","externalUrl":"https://x"}]}"""
                else -> null
            }
        }, now)
        val health = StremioAddons.load(prefs)
        assertTrue(health["https://nouveau.example"]!!.discovered)
        assertFalse("sans infoHash, ce n'est pas une source de torrents", "https://notes.example" in health)
        assertTrue("extension à configurer ignorée", asked.none { it.startsWith("https://reglage.example") })
        assertTrue("extension de catalogue ignorée", asked.none { it.startsWith("https://catalogue.example") })
        assertTrue("https://nouveau.example" in StremioAddons.order(StremioAddons.SEEDS[0], health, now))
        // Les instances connues qui ne répondent pas ont un échec noté.
        assertEquals(1, health[peerflix]!!.failures)
    }

    @Test fun `the collection is read once a week and probes once a day`() {
        var collectionReads = 0
        val fetch = { url: String -> if (url == StremioAddons.COLLECTION_URL) { collectionReads++; "[]" } else reference }
        StremioAddons.maintain(prefs, fetch, now)
        StremioAddons.maintain(prefs, fetch, now + day / 2)
        assertEquals(1, collectionReads)
        assertTrue(StremioAddons.load(prefs).values.all { it.okAt == now })
        StremioAddons.maintain(prefs, fetch, now + 8 * day)
        assertEquals(2, collectionReads)
    }

    @Test fun `answers from several add-ons are merged without duplicates`() {
        val parser = StremioManifestParser(null)
        val a = parser.parseManifest("""{"streams":[{"title":"Film.2010.FRENCH.1080p","infoHash":"aaa"}]}""")
        val b = parser.parseManifest("""{"streams":[{"title":"Film.2010.FRENCH.1080p","infoHash":"aaa"},{"title":"Film.2010.TRUEFRENCH.720p","infoHash":"bbb"}]}""")
        assertEquals(listOf("aaa", "bbb"), StremioManifestParser.mergeAddonAnswers(listOf(a, b)).map { TorrentStorage.infoHash(it.url) })
    }

    @Test fun `a MULTi release with a French flag on its own line is a French candidate`() {
        val title = "Inception.2010.MULTi.2160p.BluRay.x265\n🇬🇧 🇫🇷\n  👤 38 💾 4.36 GB 🌐 Peerflix"
        val source = StremioManifestParser(null).parseManifest("""{"streams":[{"title":${com.google.gson.Gson().toJson(title)},"infoHash":"ddd"}]}""").single()
        assertEquals("VF", source.language)
        assertTrue("à confirmer par les vraies pistes", source.name.endsWith(UNVERIFIED_FRENCH_AUDIO))
    }

    @Test fun `an interrupted upkeep counts no failure`() {
        var calls = 0
        try {
            StremioAddons.maintain(prefs, { url ->
                if (url == StremioAddons.COLLECTION_URL) "[]"
                else if (++calls > 1) throw kotlinx.coroutines.CancellationException("l'utilisateur revient") else reference
            }, now)
            fail("l'interruption doit remonter")
        } catch (_: kotlinx.coroutines.CancellationException) { }
        val health = StremioAddons.load(prefs)
        assertEquals(1, health.size)
        assertTrue(health.values.all { it.failures == 0 })
    }
}
