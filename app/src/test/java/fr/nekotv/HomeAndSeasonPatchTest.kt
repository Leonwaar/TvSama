package fr.nekotv

import org.junit.Assert.*
import org.junit.Test

class HomeAndSeasonPatchTest {

    @Test fun browseLoadsEveryProviderBeforeTheirSecondPage() {
        assertEquals(0 to 1, browseProviderPage(13, 1))
        assertEquals(6 to 1, browseProviderPage(13, 2))
        assertEquals(12 to 1, browseProviderPage(13, 3))
        assertEquals(0 to 2, browseProviderPage(13, 4))
        assertEquals(0 to 1, browseProviderPage(0, 1))
    }

    @Test
    fun seasonsInAnimationAndSeriesMergeIntoParentWithoutLeakingStandaloneCards() {
        val items = listOf(
            Anime("Kimetsu no Yaiba", "Animation", emptyList(), "kny-1", provider = "Anime-Sama"),
            Anime("Kimetsu no Yaiba S2", "Animation", emptyList(), "kny-2", provider = "Anime-Sama"),
            Anime("Kimetsu no Yaiba Saison 3 VF", "Animation", emptyList(), "kny-3", provider = "Animes-Sama"),
            Anime("Solo Leveling Part 2", "Animation", emptyList(), "sl-2", provider = "Anime-Sama"),
            Anime("Solo Leveling Cour 2 (VOSTFR)", "Animation", emptyList(), "sl-2-vostfr", provider = "Animes-Sama"),
            Anime("Solo Leveling", "Série", emptyList(), "sl-1", provider = "Voiranime"),
            Anime("Brooklyn 99", "Série", emptyList(), "b99", provider = "Wiflix")
        )
        val merged = CatalogIdentity.merge(items)
        assertEquals(3, merged.size)
        val kny = merged.first { it.title.contains("Kimetsu", true) }
        assertEquals(3, kny.references.size)
        val solo = merged.first { it.title.contains("Solo Leveling", true) }
        assertEquals(3, solo.references.size)
        assertTrue(merged.any { it.title == "Brooklyn 99" })
    }

    @Test
    fun fuzzyAnimeQuerySaikuMatchesSaikiKusuoAcrossGateAndRanking() {
        val saiki = Anime(
            title = "Saiki Kusuo no Psi-nan",
            tag = "Animation",
            episodes = emptyList(),
            id = "saiki-kusuo",
            provider = "Anime-Sama",
            genres = listOf("Comédie", "Animation")
        )
        val unrelated = Anime(
            title = "One Piece",
            tag = "Animation",
            episodes = emptyList(),
            id = "one-piece",
            provider = "Anime-Sama",
            popularity = 9999.0
        )

        assertTrue("Gate must match 'saiku' to 'Saiki Kusuo'", isCatalogueMatch(saiki, "saiku"))
        assertFalse(isCatalogueMatch(unrelated, "saiku"))
        val ranked = rankCatalogue(listOf(unrelated, saiki), "saiku")
        assertEquals("saiki-kusuo", ranked.first().id)

        val variants = TitleAliases.variants("saiku")
        assertTrue(variants.any { it.contains("Saiki", true) })
    }

    @Test fun fuzzyTitleAliasDoesNotTurnSailorMoonIntoMario() {
        val unrelated = Anime("Bishoujo Senshi Sailor Moon SuperS", "Série", emptyList(), "sailor")
        val movie = Anime("Super Mario Galaxy - Il film", "Film", emptyList(), "mario")
        assertFalse(isCatalogueMatch(unrelated, "Super Mario Galaxy"))
        assertTrue(isCatalogueMatch(movie, "Super Mario Galaxy"))
    }

    @Test
    fun searchHighlightingHandlesAccentsArticlesAndLengthChangesWithoutCrashing() {
        val samples = listOf(
            "L’Attaque des Titans" to "attaque",
            "Le Château ambulant" to "chateau",
            "Été 2026" to "ete",
            "Saiki Kusuo no Ψ-nan" to "saiki",
            "Dune : Deuxième Partie" to "deuxieme partie"
        )
        samples.forEach { (title, query) ->
            val annotated = SearchHighlighting.highlight(title, query)
            assertEquals(title, annotated.text)
            assertTrue("Expected highlight span for '$query' in '$title'", annotated.spanStyles.isNotEmpty())
        }
    }

    @Test
    fun cinemaReleasesSectionsAppearAtTopOfHomeWithValidRows() {
        val weekFilm = Anime("Nouveau Film", "Film", emptyList(), "tmdb:10", poster = "https://img.example/1.jpg", firstAired = java.time.LocalDate.now().toString())
        val nowFilm = Anime("À l'affiche Film", "Film", emptyList(), "tmdb:11", poster = "https://img.example/2.jpg", firstAired = java.time.LocalDate.now().minusDays(5).toString())
        val orderedSections = HomeConfig.homeSectionOrder(
            cinemaRows = listOf(CinemaRow("Cette semaine", listOf(weekFilm)), CinemaRow("À l'affiche", listOf(nowFilm))),
            hasResume = true
        )
        assertEquals(listOf("Cette semaine", "À l'affiche", "Reprendre", "À découvrir"), orderedSections)
    }
}
