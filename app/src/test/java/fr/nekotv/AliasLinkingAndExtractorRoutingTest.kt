package fr.nekotv

import com.streamflixreborn.streamflix.extractors.Extractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AliasLinkingAndExtractorRoutingTest {
    private fun card(title: String, provider: String) = Anime(title, "Série", emptyList(), "$provider:$title", provider = provider)

    @Test fun curatedAliasLinksSameWorkAcrossProviders() {
        val target = card("The Disastrous Life of Saiki K.", "WarFlix")
        val matched = relatedCatalogueMatches(target, listOf(card("Saiki Kusuo", "Anime-Sama")))
        assertEquals(listOf("Anime-Sama"), matched.map { it.provider })
        assertTrue(titleMatchesAliases(target, "Saiki Kusuo"))
        assertTrue(TitleAliases.exactVariants("The Super Mario Galaxy Movie").contains("Super Mario Galaxy, le film"))
    }

    @Test fun fuzzyNeighbourIsNeverLinked() {
        assertTrue(TitleAliases.exactVariants("Mattaku Saikin no Tantei to Kitara").isEmpty())
        val target = card("Mattaku Saikin no Tantei to Kitara", "AnimeKO")
        assertTrue(relatedCatalogueMatches(target, listOf(card("Saiki Kusuo", "Anime-Sama"))).isEmpty())
    }

    @Test fun seriesAliasesKeepProviderReferencesAcrossSeasonYears() {
        val target = card("The Disastrous Life of Saiki K.", "TMDb")
        val matched = relatedCatalogueMatches(target, listOf(
            card("Saiki Kusuo", "Anime-Sama").copy(year = 2016),
            card("The Disastrous Life of Saiki K.: Reawakened", "WarFlix").copy(year = 2019)
        ))
        assertEquals(listOf("Anime-Sama", "WarFlix"), matched.map { it.provider }.sorted())
    }

    @Test fun publishedHostsRouteToNativeExtractors() {
        assertEquals("VOE", Extractor.find("https://caseyseemavoid.com/e/7coh0wjsyp7w")?.name)
        assertEquals("Uqload", Extractor.find("https://uqload.vc/embed-k9uopocxiglo.html")?.name)
        assertEquals("VidMoLy", Extractor.find("https://vidmoly.me/embed-wf5mmvf2dxqw.html")?.name)
        assertEquals("Vidzy", Extractor.find("https://vidzy.org/embed-x4cv98nvuw0k.html")?.name)
        assertNotNull(Extractor.find("https://frembed.cyou/api/film.php?id=27205"))
        assertNull(Extractor.find("https://example.invalid/page"))
    }
}

class AliasMergeTest {
    @Test fun sameWorkUnderTwoNamesIsOneCard() {
        val merged = CatalogIdentity.merge(listOf(
            Anime("Saiki Kusuo", "Série", emptyList(), "as", provider = "Anime-Sama"),
            Anime("The Disastrous Life of Saiki K.", "Série", emptyList(), "wf", provider = "WarFlix", year = 2016),
            Anime("Saiki Kusuo no Ψ-nan", "Série", emptyList(), "fa", provider = "FRAnime", year = 2025),
            Anime("The Disastrous Life of Saiki K.: Reawakened", "Série", emptyList(), "wr", provider = "WarFlix", year = 2019),
            Anime("Mattaku Saikin no Tantei to Kitara", "Série", emptyList(), "ak", provider = "AnimeKO", year = 2025)))
        org.junit.Assert.assertEquals(2, merged.size)
    }
}
