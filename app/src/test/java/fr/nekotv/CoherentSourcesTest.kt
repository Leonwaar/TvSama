package fr.nekotv

import com.streamflixreborn.streamflix.providers.Provider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CoherentSourcesTest {
    @Test fun onlyFrenchSourcesFrenchTvAndOriginalVersionsRemain() {
        val kept = Provider.providers.keys.filter { CoherentSources.keep(it.name, it.language) }.map { it.name }.toSet()
        for (french in listOf("Wiflix", "FrenchStream", "Frembed", "FrenchAnime", "FrenchManga", "Kidraz", "Pluto TV FR")) assertTrue(french, french in kept)
        for (vo in CoherentSources.ORIGINAL_VERSION) assertTrue("VO gardée : $vo", vo in kept)
        for (foreign in listOf("Fanpelis", "SerienStream", "CB01", "AniWorld", "Zaluknij", "IPTV-All World", "Pluto TV Us", "Pluto TV De", "Tv Libre Futbol"))
            assertFalse("source incohérente retirée : $foreign", foreign in kept)
        assertTrue("toutes les sources gardées sont françaises ou VO", Provider.providers.keys.filter { it.name in kept }
            .all { it.language.lowercase().startsWith("fr") || it.language == "multi" || it.name in CoherentSources.ORIGINAL_VERSION })
    }
}
