package fr.nekotv

import android.app.Application
import android.content.Context
import com.streamflixreborn.streamflix.StreamFlixApp
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class SearchAndHomonymPatchTest {
    private lateinit var store: LibraryStore

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("tvsama_library", 0).edit().clear().commit()
        val app = StreamFlixApp()
        ReflectionHelpers.callInstanceMethod<Void>(
            app, "attach",
            ReflectionHelpers.ClassParameter.from(Context::class.java, context)
        )
        StreamFlixApp::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, app)
        com.streamflixreborn.streamflix.utils.UserPreferences.setup(app)
        store = LibraryStore(context)
    }

    // --- Bug 1: Search history pollution ---

    @Test
    fun typingLetterByLetterDoesNotSavePrefixesAndExplicitSubmitSavesOnce() {
        val typed = listOf("s", "sc", "scr", "scro", "scroo", "scroog", "scrooge")
        // Debounce / typing path must not record anything into LibraryStore
        typed.forEach { partial ->
            assertFalse("Typing '$partial' must not trigger history save", SearchHistoryPolicy.shouldSaveOnTyping(partial))
        }
        assertTrue(store.searches().isEmpty())
        store.rememberSearch("scrooge")
        assertEquals(listOf("scrooge"), store.searches())
    }

    @Test
    fun strictPrefixIsAbsorbedByCompletedSearch() {
        store.rememberSearch("scro")
        assertEquals(listOf("scro"), store.searches())
        store.rememberSearch("scrooge")
        assertEquals(listOf("scrooge"), store.searches())
    }

    @Test
    fun normalizedDuplicatesMoveToTopWithoutCreatingDuplicates() {
        store.rememberSearch("Scrooge")
        store.rememberSearch("Naruto")
        store.rememberSearch("  scrooge  ")
        assertEquals(listOf("scrooge", "Naruto"), store.searches())

        store.rememberSearch("Été 2026")
        store.rememberSearch("ete 2026")
        assertEquals(listOf("ete 2026", "scrooge", "Naruto"), store.searches())
    }

    @Test
    fun migrationRemovesStrictPrefixesAndTooShortEntriesFromStoredHistory() {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("tvsama_library", 0)
        val polluted = JSONArray(
            listOf("s", "sc", "scr", "scrooge", "!", "a", "nar", "naruto")
                .map { JSONObject().put("query", it) }
        )
        prefs.edit().putString("searches", polluted.toString()).remove("searches_migrated_v1").commit()

        val migrated = LibraryStore(RuntimeEnvironment.getApplication()).searches()
        assertEquals(listOf("scrooge", "naruto"), migrated)
    }

    @Test
    fun invalidAndEmptyResultQueriesAreRejectedAndLimitIsConfigurable() {
        store.rememberSearch("a")
        store.rememberSearch("   ")
        store.rememberSearch("!!!")
        store.rememberSearch("scrooge", hasResults = false)
        assertTrue(store.searches().isEmpty())

        repeat(15) { idx ->
            store.rememberSearch("Requête $idx", maxEntries = 10)
        }
        assertEquals(10, store.searches().size)
        store.removeSearch("Requête 14")
        assertEquals(9, store.searches().size)
        store.clearSearches()
        assertTrue(store.searches().isEmpty())
    }

    // --- Bug 2: Homonyms & remakes confused ---

    @Test
    fun scroogeRemakesAndConflictingExternalIdsNeverMergeAndAllRemainDistinct() {
        val s1951 = Anime("Scrooge", "Film", emptyList(), "id-1951", year = 1951, provider = "P1", tmdbId = 1002, imdbId = "tt0044008", popularity = 70.0)
        val s1970 = Anime("Scrooge", "Film", emptyList(), "id-1970", year = 1970, provider = "P1", tmdbId = 1001, imdbId = "tt0066344", popularity = 80.0)
        val s2022 = Anime("Scrooge: A Christmas Carol", "Film", emptyList(), "id-2022", year = 2022, provider = "P1", tmdbId = 1003, imdbId = "tt20917338", popularity = 95.0)
        val s2026 = Anime("Scrooge", "Film", emptyList(), "id-2026", year = 2026, provider = "P1", tmdbId = 1004, imdbId = "tt9999999", popularity = 15.0)
        val sameYearDifferentTmdb = Anime("Scrooge", "Film", emptyList(), "id-other-2026", year = 2026, provider = "P2", tmdbId = 2004, imdbId = "tt8888888", popularity = 5.0)

        val merged = CatalogIdentity.merge(listOf(s1951, s1970, s2022, s2026, sameYearDifferentTmdb))
        assertEquals(5, merged.size)

        // appendStable must also never merge items with differing external IDs even when year & title match
        val stable = CatalogIdentity.appendStable(listOf(s2026), listOf(sameYearDifferentTmdb))
        assertEquals(2, stable.size)

        // Without external IDs, same title with years > 1 apart never merges, whereas ±1 tolerates provider drift
        val aNoId = Anime("Scrooge", "Film", emptyList(), "no-id-2026", year = 2026, provider = "P1")
        val bNoIdNear = Anime("Scrooge", "Film", emptyList(), "no-id-2025", year = 2025, provider = "P2")
        val cNoIdFar = Anime("Scrooge", "Film", emptyList(), "no-id-1970", year = 1970, provider = "P3")
        val fuzzyMerged = CatalogIdentity.merge(listOf(aNoId, bNoIdNear, cNoIdFar))
        assertEquals(2, fuzzyMerged.size)
    }

    @Test
    fun searchUpdatesKeepTheSelectedHomonymInItsOriginalPosition() {
        val series = Anime("The Walking Dead", "Série", emptyList(), "twd-2010", year = 2010, provider = "P1", tmdbId = 1402)
        val newer = Anime("The Walking Dead: The Return", "Film", emptyList(), "twd-return", year = 2024, provider = "P2")
        val updated = CatalogIdentity.appendStable(listOf(series), listOf(newer, series))
        assertEquals("twd-2010", updated.first().id)
        assertEquals(2, updated.size)
    }

    @Test
    fun tokyoRevengersSeasonCardsMergeEvenWhenBaseCardIsAbsent() {
        val seasons = (2..4).map { season ->
            Anime("Tokyo Revengers $season", "Série", emptyList(), "tokyo-$season", year = 2020 + season,
                provider = "Anime-Sama")
        }
        val merged = CatalogIdentity.merge(seasons).single()
        assertEquals("Tokyo Revengers", merged.title)
        assertEquals(3, merged.references.size)
        assertEquals(setOf(2, 3, 4), seasons.mapNotNull { CatalogIdentity.seasonNumber(it.title, merged.title) }.toSet())
        assertEquals(2, CatalogIdentity.merge(listOf(
            Anime("Tokyo Revengers", "Film", emptyList(), "film-1", year = 2021, provider = "FilmSite"),
            Anime("Tokyo Revengers 2", "Film", emptyList(), "film-2", year = 2023, provider = "FilmSite")
        )).size)
    }

    @Test
    fun metadataRefreshDoesNotRestartSourcesForSameEpisodeWithAnotherProviderId() {
        val before = Episode("Film", "", emptyList(), "catalogue-film", 1, 1)
        val loaded = before.copy(id = "provider-film")
        assertFalse(episodePositionChanged(before, loaded))
        assertTrue(episodePositionChanged(before, loaded.copy(seasonNumber = 2)))
    }

    @Test
    fun searchVariantsRemainForAliasesAndWeakMatches() {
        fun card(title: String) = Anime(title, "Série", emptyList(), title)
        assertFalse(needsSearchVariants("Inception", listOf(card("Inception"))))
        assertFalse(needsSearchVariants("tokyo rev", listOf(card("Tokyo Revengers 2"), card("Tokyo Revengers 3"))))
        assertTrue(needsSearchVariants("Saiki Kusuo", listOf(card("Saiki Kusuo"))))
        assertTrue(needsSearchVariants("Miyazaki", listOf(card("Le Voyage de Chihiro"))))
    }

    @Test
    fun savedSearchCardsAreAvailableOnlyForTheirOwnQuery() {
        val dune = Anime("Dune: Part Two", "Film", emptyList(), "dune", year = 2024)
        val inception = Anime("Inception", "Film", emptyList(), "inception", year = 2010)
        store.rememberSearchMatches("Dune part two", listOf(dune))
        store.rememberSearchMatches("Inception", listOf(inception))
        assertEquals(listOf("dune"), store.cachedSearchMatches("Dune part two").map { it.id })
        assertEquals(listOf("inception"), store.cachedSearchMatches("Inception").map { it.id })
        assertTrue(store.cachedSearchMatches("Dune").isEmpty())
    }

    @Test
    fun scrooge2026BeatsMorePopularScrooge1970WhenQueryIncludesYear() {
        val s1970 = Anime("Scrooge", "Film", emptyList(), "id-1970", year = 1970, provider = "P1", tmdbId = 1001, popularity = 5000.0)
        val s2022 = Anime("Scrooge: A Christmas Carol", "Film", emptyList(), "id-2022", year = 2022, provider = "P1", tmdbId = 1003, popularity = 8000.0)
        val s2026 = Anime("Scrooge", "Film", emptyList(), "id-2026", year = 2026, provider = "P1", tmdbId = 1004, popularity = 5.0)

        val ranked = Recommendations.rankSearchResults(listOf(s1970, s2022, s2026), "scrooge 2026")
        assertEquals("id-2026", ranked.first().id)

        val rankedCatalog = rankCatalogue(listOf(s1970, s2022, s2026), "scrooge 2026", mapOf(CatalogIdentity.title("Scrooge") to 5000.0))
        assertEquals("id-2026", rankedCatalog.first().id)
    }

    @Test
    fun sourceResolutionAndCacheKeysStrictlyIsolateHomonymsAndRemakes() {
        val target2026 = Anime("Scrooge", "Film", emptyList(), "scrooge-slug", year = 2026, provider = "SourceA", tmdbId = 1004)
        val wrong1970 = Anime("Scrooge", "Film", emptyList(), "scrooge-1970-slug", year = 1970, provider = "SourceB", tmdbId = 1001)
        val wrongDifferentTmdbSameYear = Anime("Scrooge", "Film", emptyList(), "scrooge-other", year = 2026, provider = "SourceC", tmdbId = 9999)
        val acceptable2026NoId = Anime("Scrooge", "Film", emptyList(), "scrooge-2026-b", year = 2026, provider = "SourceD")

        val matched = relatedCatalogueMatches(target2026, listOf(wrong1970, wrongDifferentTmdbSameYear, acceptable2026NoId))
        assertEquals(listOf("SourceD"), matched.map { it.provider })

        val manager = StreamFlixProviderManager.getInstance()
        val key1970 = manager.canonicalCacheKey(wrong1970.copy(id = "shared-slug"))
        val key2026 = manager.canonicalCacheKey(target2026.copy(id = "shared-slug"))
        assertNotEquals(key1970, key2026)

        assertFalse(AdapterMatching.decide(target2026, AdapterMatching.Candidate("Scrooge", year = 1970, tag = "Film")).accepted)
        assertTrue(AdapterMatching.decide(target2026, AdapterMatching.Candidate("Scrooge", year = 2025, tag = "Film")).accepted)
        assertFalse(AdapterMatching.decide(target2026, AdapterMatching.Candidate("Scrooge", year = 2026, tag = "Film", tmdbId = 9999)).accepted)
    }

    @Test
    fun sourceCacheKeepsEpisodePositionWhenProviderIdChanges() {
        val manager = StreamFlixProviderManager.getInstance()
        val series = Anime("Tokyo Revengers", "Série", emptyList(), "tokyo-revengers", provider = "Anime-Sama")
        val firstId = Episode("Épisode 4", "", emptyList(), "local-a", 4, 3, "", "VF")
        val replacementId = firstId.copy(id = "local-b")
        val nextEpisode = firstId.copy(number = 5)

        assertEquals(manager.sourceCacheKey(series, firstId, "VF"), manager.sourceCacheKey(series, replacementId, "VF"))
        assertNotEquals(manager.sourceCacheKey(series, firstId, "VF"), manager.sourceCacheKey(series, nextEpisode, "VF"))
        assertNotEquals(manager.sourceCacheKey(series, firstId, "VF"), manager.sourceCacheKey(series, firstId, "VOSTFR"))
    }

    @Test
    fun catalogueSearchStartsWithUsefulFrenchAdaptersWithoutDroppingOthers() {
        val available = listOf("Vostfree", "FrAnime", "WarFlix", "Movix", "Anime-Sama", "Wiflix")
        val home = available.sortedBy { catalogueProviderPriority(it, "Tous") }
        val anime = available.sortedBy { catalogueProviderPriority(it, "Anime") }
        assertEquals(available.toSet(), home.toSet())
        assertEquals(listOf("WarFlix", "Movix", "Anime-Sama"), home.take(3))
        assertEquals(listOf("Anime-Sama", "WarFlix", "Vostfree"), anime.take(3))
    }

    @Test
    fun scrooge2026RejectsOlderHomonymsEvenWithUndatedTitleOrInTitleYear() {
        val target2026 = Anime("Scrooge", "Film", emptyList(), "target-2026", year = 2026, provider = "P1", tmdbId = 1004)
        val candidateTitle1970 = Anime("Scrooge (1970)", "Film", emptyList(), "old-1970", provider = "P2")
        val candidateTitle1951 = Anime("Scrooge - 1951", "Film", emptyList(), "old-1951", provider = "P3")
        val candidateTitle2022 = Anime("Scrooge (2022)", "Film", emptyList(), "carol-2022", provider = "P4")
        val candidate2026 = Anime("Scrooge", "Film", emptyList(), "valid-2026", year = 2026, provider = "P5")

        val matched = relatedCatalogueMatches(target2026, listOf(candidateTitle1970, candidateTitle1951, candidateTitle2022, candidate2026))
        assertEquals(listOf("P5"), matched.map { it.provider })
    }

    @Test
    fun saikiKusuoEpisodeCandidateFallbackMatchesSeparateSeasonPages() {
        // Provider having Season 2 on its own page with local seasonNumber == 1
        val providerS2Episodes = listOf(
            Episode("Épisode 1", "", emptyList(), "ep1", number = 1, seasonNumber = 1),
            Episode("Épisode 2", "", emptyList(), "ep2", number = 2, seasonNumber = 1)
        )
        // User requesting Season 2 Episode 1 from merged show
        val selectedS2E1 = Episode("Épisode 1", "", emptyList(), "sel1", number = 1, seasonNumber = 2)
        val candidates = episodeCandidates(providerS2Episodes, selectedS2E1, "VOSTFR")
        assertEquals(1, candidates.size)
        assertEquals("ep1", candidates.first().id)
    }

    @Test
    fun seasonPagesDoNotSupplyEpisodesFromAnotherSeason() {
        assertEquals(false, referenceMatchesSeason(MediaReference("Wiflix", "breaking-bad-saison-1", "Série"), "Breaking Bad", 3))
        assertEquals(true, referenceMatchesSeason(MediaReference("Wiflix", "breaking-bad-saison-3", "Série"), "Breaking Bad", 3))
        assertEquals(true, referenceMatchesSeason(MediaReference("Frembed", "1396", "Série"), "Breaking Bad", 3))
        assertEquals(false, referenceMatchesSeason(MediaReference("AnimeSite", "opaque-123", "Série", seasonHint = 4), "Saiki Kusuo", 1))
        assertEquals(true, referenceMatchesSeason(MediaReference("AnimeSite", "opaque-123", "Série", seasonHint = 4), "Saiki Kusuo", 4))
        val series = Anime("Breaking Bad", "Série", emptyList(), "bb", year = 2008)
        assertEquals(null, editionYear(series, series.copy(title = "Breaking Bad - Saison 3", year = 2005)))
        assertEquals(2005, editionYear(series, series.copy(title = "Breaking Bad Wolf - Saison 3", year = 2005)))
    }

    @Test
    fun aLateSeasonPageKeepsTheSeriesYearItNames() {
        // Wiflix dates "Doctor Who (2005) - Saison 13" 2021: sixteen years after the series began.
        val series = Anime("Doctor Who", "Série", emptyList(), "57243", provider = "Frembed", year = 2005)
        assertEquals(2005, editionYear(series, series.copy(title = "Doctor Who (2005) - Saison 13", year = 2021, provider = "Wiflix")))
        assertEquals(2024, editionYear(series, series.copy(title = "Doctor Who (2024) - Saison 2", year = 2025, provider = "Wiflix")))
        assertEquals(null, editionYear(series.copy(title = "Doctor Who (2005)"), series.copy(title = "Doctor Who (2005) - Saison 13", year = 2021)))
        assertEquals(2021, editionYear(series, series.copy(title = "Doctor Strange (2005) - Saison 1", year = 2021)))
    }

    @Test
    fun seasonHintSurvivesSavedSearchCards() {
        val reference = MediaReference("AnimeSite", "opaque-123", "Série", seasonHint = 4)
        val card = Anime("Saiki Kusuo", "Série", emptyList(), "opaque-123", provider = "AnimeSite", references = listOf(reference))
        store.rememberSearchMatches("Saiki Kusuo", listOf(card))
        assertEquals(reference, store.cachedSearchMatches("Saiki Kusuo").single().references.single())
        assertEquals(listOf(reference), CatalogIdentity.coalesceReferences(listOf(reference.copy(seasonHint = null), reference)))
    }

    @Test
    fun knownWorkSearchDoesNotAcceptSynopsisMentionsAsOtherTitles() {
        val unrelated = Anime("Kimetsu no Yaiba", "Série", emptyList(), "kimetsu",
            description = "Un autre anime populaire comme Saiki Kusuo")
        assertEquals(false, isCatalogueMatch(unrelated, "Saiki Kusuo"))
        assertEquals(true, isCatalogueMatch(unrelated.copy(title = "Saiki Kusuo no Ψ Nan"), "Saiki Kusuo"))
        assertEquals(true, isCatalogueMatch(unrelated.copy(description = "Film réalisé par Tim Burton"), "Tim Burton"))
    }

    @Test
    fun knownWorkSearchRejectsLongerWordsSharingItsPrefix() {
        val card = Anime("Saikin Yatotta Maid ga Ayashii", "Série", emptyList(), "maid")
        assertEquals(false, isCatalogueMatch(card, "Saiki"))
        assertEquals(false, isCatalogueMatch(card.copy(title = "Saikin, Imouto no Yousu ga Chotto Okashiinda Ga."), "Saiki"))
        assertEquals(true, isCatalogueMatch(card.copy(title = "The Disastrous Life of Saiki K."), "Saiki"))
        assertEquals(true, isCatalogueMatch(card.copy(title = "Saiki Kusuo no Ψ Nan"), "Saiku"))
        // Unrecognised partial queries keep prefix/typo tolerance while the user types.
        assertEquals(true, isCatalogueMatch(card.copy(title = "Naruto Shippuden"), "Naruo"))
    }
}
