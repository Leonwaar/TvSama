package fr.nekotv.torrent

import android.app.Application
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Les trackers se renouvellent depuis la liste communautaire, sans perdre ceux de la version. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class TrackerListTest {
    private val prefs get() = RuntimeEnvironment.getApplication().getSharedPreferences("tvsama_settings", 0)
    private val day = 24 * 60 * 60_000L
    private val list = "udp://tracker.neuf.org:1337/announce\n\nudp://open.stealth.si:80/announce\n\nhttps://tracker.web.example:443/announce\n" +
        "<html>erreur</html>\nudp://127.0.0.1:80/announce\nhttp://bad tracker/announce\n"

    @Before fun reset() { prefs.edit().clear().commit(); TrackerList.resetForTests() }

    @Test fun `the community list comes first and the built-in one stays`() {
        TrackerList.maintain(prefs, { list }, 1_000L)
        val all = TrackerList.all()
        assertEquals("udp://tracker.neuf.org:1337/announce", all.first())
        assertTrue(all.containsAll(TrackerList.BUILT_IN))
        assertFalse(all.any { "127.0.0.1" in it || "bad" in it || "html" in it })
        assertEquals(all.size, all.distinct().size)
    }

    @Test fun `read once a week, kept across launches, never replaced by an error page`() {
        var reads = 0
        TrackerList.maintain(prefs, { reads++; list }, 1_000L)
        TrackerList.maintain(prefs, { reads++; list }, 1_000L + day)
        assertEquals(1, reads)
        TrackerList.resetForTests(); TrackerList.ensureLoaded(prefs)
        assertEquals("udp://tracker.neuf.org:1337/announce", TrackerList.all().first())
        TrackerList.maintain(prefs, { "<html>503</html>" }, 1_000L + 8 * day)
        assertEquals("udp://tracker.neuf.org:1337/announce", TrackerList.all().first())
    }
}
