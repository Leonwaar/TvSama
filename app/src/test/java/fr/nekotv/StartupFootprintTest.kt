package fr.nekotv

import com.streamflixreborn.streamflix.providers.Provider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Startup/footprint rules: foreign catalogue sites are off by default, French and anime
 *  sources stay eligible, and the streaming read-ahead cache stays small on TV hardware. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class)
class StartupFootprintTest {
    @Test fun foreignOnlyLanguagesAreDisabledByDefault() {
        listOf("es", "it", "de", "pl", "ES").forEach {
            assertTrue(it, StreamFlixProviderManager.defaultDisabledLanguage(it))
        }
        // English sites may carry French subtitle tracks (VOSTFR), French sites are the core.
        listOf("fr", "en").forEach { assertFalse(it, StreamFlixProviderManager.defaultDisabledLanguage(it)) }
    }

    @Test fun frenchAndAnimeProvidersRemainEnabledByDefault() {
        val required = setOf("Movix", "Anime-Sama", "Animes-Sama", "FRAnime", "FrenchAnime", "AnimeKO", "AnimeSite",
            "AnimeUltime", "Vostfree", "VoirAnime", "Papadustream", "FrenchManga", "Wiflix", "Frembed", "WarFlix")
        val byName = Provider.providers.keys.associateBy { it.name }
        required.filter { it in byName }.forEach { name ->
            assertFalse("$name must stay enabled", StreamFlixProviderManager.defaultDisabledLanguage(byName.getValue(name).language))
        }
    }

    @Test fun streamCacheIsBoundedForProjectors() {
        assertTrue(OfflineDownloads.streamCacheBytes(lowResource = true) <= 256L * 1024 * 1024)
        assertTrue(OfflineDownloads.streamCacheBytes(lowResource = false) <= 1024L * 1024 * 1024)
    }
}
