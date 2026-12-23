package fr.nekotv

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [28])
class HomeDiscoveryCacheTest {
    @Test fun feedSurvivesARestartWithoutEpisodesAndCappedForTheFirstScreens() {
        val context = RuntimeEnvironment.getApplication()
        val cards = (1..60).map { Anime("Titre $it", "Film", listOf(Episode("E1", "", emptyList())), "id$it", "https://img/$it.jpg",
            description = "x".repeat(900), provider = "Movix", references = listOf(MediaReference("Movix", "id$it", "Film"))) }
        HomeDiscoveryCache(context).save(cards)
        val restored = HomeDiscoveryCache(context).load()
        assertEquals(HomeDiscoveryCache.LIMIT, restored.size)
        assertEquals("Titre 1", restored.first().title)
        assertTrue(restored.all { it.episodes.isEmpty() && it.description.length <= 400 })
        assertEquals("Movix", restored.first().references.single().provider)
    }

    @Test fun olderEntriesWithMissingFieldsAreUsable() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("home_discovery", 0).edit()
            .putString("cards", """[{"title":"Ancien","tag":"Série","id":"a"}]""").commit()
        val restored = HomeDiscoveryCache(context).load().single()
        assertEquals("", restored.provider)
        assertTrue(restored.references.isEmpty() && restored.aliases.isEmpty() && restored.episodes.isEmpty())
    }

    @Test fun firstWindowCoversTheFirstScreensOnly() {
        assertTrue(HOME_FIRST_WINDOW in 18..36)
        assertTrue(HOME_NEXT_WINDOW > 0)
    }
}
