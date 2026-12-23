package fr.nekotv

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ResumeBackdropsTest {
    @Test fun aSavedLandscapeImageIsUsedAndPostersAreNeverTakenForOne() {
        val context = RuntimeEnvironment.getApplication()
        val withBanner = Anime("Inception", "Film", emptyList(), "i", poster = "https://img/p.jpg", banner = "https://image.tmdb.org/t/p/w780/b.jpg", year = 2010)
        assertEquals("https://image.tmdb.org/t/p/w780/b.jpg", ResumeBackdrops.known(context, withBanner))
        assertNull(ResumeBackdrops.known(context, withBanner.copy(banner = "", id = "j", title = "Sans image")))
        assertEquals("https://image.tmdb.org/t/p/w780/x.jpg", ResumeBackdrops.backdropIn(JSONObject("""{"backdrop_path":"/x.jpg"}""")))
        assertNull(ResumeBackdrops.backdropIn(JSONObject("""{"backdrop_path":null}""")))
    }
}
