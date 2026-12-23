package fr.nekotv

import android.app.Application
import android.content.Context
import com.streamflixreborn.streamflix.StreamFlixApp
import com.streamflixreborn.streamflix.models.*
import com.streamflixreborn.streamflix.providers.*
import com.streamflixreborn.streamflix.utils.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

/** Anime-Sama now publishes `lien:<n>` placeholders resolved by /api/lien.php (no episodes.js). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class SaikiAnimeSamaNetworkTest {
    @Test(timeout = 300_000) fun saikiSeasonsEpisodesAndServers() = runBlocking {
        assumeTrue(System.getProperty("tvsama.networkAudit") == "true")
        val app = StreamFlixApp()
        ReflectionHelpers.callInstanceMethod<Void>(app, "attach", ReflectionHelpers.ClassParameter.from(Context::class.java, RuntimeEnvironment.getApplication()))
        StreamFlixApp::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, app)
        UserPreferences.setup(app)
        val cards = AnimeSamaProvider.search("Saiki").filterIsInstance<TvShow>()
        println("SAIKI cards=${cards.map { it.id }}")
        val show = AnimeSamaProvider.getTvShow(cards.first { it.id.contains("saiki-kusuo") }.id)
        println("SAIKI seasons=${show.seasons.map { it.number to it.id }}")
        assertTrue(show.seasons.size >= 2)
        val eps = AnimeSamaProvider.getEpisodesBySeason(show.seasons.first().id)
        println("SAIKI s1 episodes=${eps.size} first=${eps.firstOrNull()?.id}")
        assertTrue(eps.size > 10)
        val servers = AnimeSamaProvider.getServers(eps.first().id, Video.Type.Episode(eps.first().id, 1, "", null, null,
            Video.Type.Episode.TvShow(show.id, show.title, null, null, null, null), Video.Type.Episode.Season(1, "Saison 1")))
        println("SAIKI servers=${servers.map { it.src }}")
        assertTrue(servers.isNotEmpty())

        val target = Anime("The Disastrous Life of Saiki K.", "Série", emptyList(), "saiki", provider = "TMDb")
        val manager = StreamFlixProviderManager.getInstance()
        val searchResults = kotlinx.coroutines.withTimeout(60_000) {
            manager.searchAllProviders("Saiki", "Anime", includePopularity = false)
        }
        val matching = searchResults.filter { titleMatchesAliases(target, it.title) }
        val sourceProviders = matching.flatMap { listOf(it.provider) + it.references.map { ref -> ref.provider } }.distinct()
        println("SAIKI merged sources=$sourceProviders results=${searchResults.size}")
        assertTrue("Saiki : Anime-Sama absent de la recherche globale", sourceProviders.any { it == "Anime-Sama" })
        assertTrue("Saiki : moins de trois catalogues distincts : $sourceProviders", sourceProviders.size >= 3)

        val fallbackCards = AnimesSamaProvider.search("One Piece").filterIsInstance<TvShow>()
        assertTrue("Animes-Sama : la recherche de secours ne retrouve pas One Piece", fallbackCards.any { it.title.contains("One Piece", true) })
    }
}
