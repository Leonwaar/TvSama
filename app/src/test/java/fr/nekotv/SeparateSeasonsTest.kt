package fr.nekotv

import org.junit.Assert.*
import org.junit.Test

class SeparateSeasonsTest {
    private val episodes = (1..2).map { Episode("Épisode 1", "", emptyList(), "s$it", 1, it) }
    private val saiki = Anime("Saiki Kusuo", "Série", episodes, "saiki", year = 2016)

    @Test fun mainSaikiCardOffersTheDubbedSeasonOnce() {
        val card = SeparateSeasons.complete(saiki)
        assertEquals((1..6).toList(), card.episodes.filter { it.seasonNumber == 4 }.map { it.number })
        assertEquals(card, SeparateSeasons.complete(card))
    }

    @Test fun otherTitlesAndTheSeasonsOwnCardAreUntouched() {
        for (title in listOf("Saiki Kusuo no Ψ Nan : Le retour", "The Disastrous Life of Saiki K.: Reawakened", "Breaking Bad"))
            assertEquals(title, 2, SeparateSeasons.complete(saiki.copy(title = title, year = null)).episodes.size)
    }

    @Test fun torrentsAreSearchedUnderTheSeasonsOwnId() {
        assertEquals("tt11163352" to 1, SeparateSeasons.release("tt6354518", 4))
        assertEquals("tt6354518" to 1, SeparateSeasons.release("tt6354518", 1))
        assertEquals("tt0903747" to 4, SeparateSeasons.release("tt0903747", 4))
        assertEquals(null to 4, SeparateSeasons.release(null, 4))
    }

    @Test fun aSiteThatDoesNotNameTheSeasonCannotServeSeasonOneInstead() {
        val unnamed = MediaReference("Anime-Sama", "saiki-kusuo", "Série")
        assertFalse(SeparateSeasons.allows(saiki, 4, unnamed))
        assertTrue(SeparateSeasons.allows(saiki, 1, unnamed))
        assertTrue(SeparateSeasons.allows(saiki, 4, unnamed.copy(seasonHint = 4)))
    }

    @Test fun theVersionAskedForIsTriedAgainOnAnotherSeason() {
        val switched = VersionSwitch("VF", 1) // season 1 has no dub: the app moved to VOSTFR
        assertEquals("VF", versionForEpisode("VOSTFR", switched, 4, retry = false))
        assertEquals("VOSTFR", versionForEpisode("VOSTFR", switched, 1, retry = false))
        assertEquals("VF", versionForEpisode("VOSTFR", switched, 1, retry = true))
        assertEquals("a version picked by hand is kept", "VOSTFR", versionForEpisode("VOSTFR", null, 4, retry = true))
    }

    @Test fun subtitledAnimePlaysJapaneseNotTheEnglishDub() {
        val anime = saiki.copy(genres = listOf("Animation"))
        assertEquals("ja", probableOriginalAudio(listOf("eng", "fre", "jpn"), anime))
        assertEquals("en", probableOriginalAudio(listOf("eng", "fre", "jpn"), saiki.copy(tag = "Film")))
        assertNull(probableOriginalAudio(listOf("fre"), anime))
    }
}
