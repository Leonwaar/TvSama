package fr.nekotv

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Suggestions never push TV broadcasts nor regional catalogues the viewer never asked for. */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [28], application = android.app.Application::class)
class SuggestionGateTest {
    private fun card(title: String, tag: String = "Série", genres: List<String> = emptyList(), language: String? = null) =
        Anime(title, tag, emptyList(), id = title, provider = "FrenchStream", genres = genres, originalLanguage = language)

    @Test fun theTitlesSeenOnTheHomeAreLeftOut() {
        assertFalse(SuggestionGate.allows(card("Inkigayo")))
        assertFalse(SuggestionGate.allows(card("SBS Inkigayo")))
        assertFalse(SuggestionGate.allows(card("WWE RAW")))
        assertFalse(SuggestionGate.allows(card("WWE SmackDown")))
        assertFalse(SuggestionGate.allows(card("CID")))
        assertFalse(SuggestionGate.allows(card("C.I.D.")))
        assertFalse(SuggestionGate.allows(card("Recep Ivedik 8 - Part 1: On Tab", "Film")))
        assertFalse(SuggestionGate.allows(card("Recep İvedik 7", "Film")))
        assertFalse(SuggestionGate.allows(card("Demain nous appartient")))
        assertFalse(SuggestionGate.allows(card("Koh-Lanta")))
    }

    @Test fun formatsAreRecognisedByTheirGenres() {
        assertFalse(SuggestionGate.allows(card("Late Show", genres = listOf("Talk-show"))))
        assertFalse(SuggestionGate.allows(card("Les Reines du shopping", genres = listOf("Téléréalité"))))
        assertFalse(SuggestionGate.allows(card("Journal", genres = listOf("Information"))))
        assertFalse(SuggestionGate.allows(card("Telenovela", genres = listOf("Feuilleton"))))
        assertFalse("un catch hebdomadaire", SuggestionGate.allows(card("AEW Dynamite", genres = listOf("Sport"))))
        // A sports or music film is a film.
        assertTrue(SuggestionGate.allows(card("Rocky", "Film", listOf("Drame", "Sport"))))
        assertTrue(SuggestionGate.allows(card("Bohemian Rhapsody", "Film", listOf("Musique", "Drame"))))
        // Whole-title names only: Corneille's hero and Julia Ducournau's film stay.
        assertTrue(SuggestionGate.allows(card("Le Cid", "Film")))
        assertTrue(SuggestionGate.allows(card("Raw", "Film", listOf("Horreur"))))
        assertTrue(SuggestionGate.allows(card("Breaking Bad", genres = listOf("Drame", "Crime"), language = "en")))
    }

    @Test fun regionalCatalogueNeedsTheViewersInterest() {
        val turkish = card("Kuruluş: Osman", genres = listOf("Drame"), language = "tr")
        assertFalse(SuggestionGate.allows(turkish))
        val fan = Taste.EMPTY.copy(languages = mapOf("tr" to .4, "en" to .6))
        assertTrue(SuggestionGate.allows(turkish, fan))
        assertFalse(SuggestionGate.allows(card("Ramayana", "Film", language = "hi"), fan))
        assertTrue("le coréen et le japonais ne sont pas concernés", SuggestionGate.allows(card("Parasite", "Film", language = "ko")))
    }

    @Test fun aCardLookedUpWithoutItsYearIsKnownOnceTheSiteGivesOne() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val bare = Anime("Just Play Dead", "Film", emptyList(), id = "jpd", provider = "Wiflix")
        val prefs = context.getSharedPreferences("tmdb_title_facts", 0)
        prefs.edit().putString(TitleFacts.key(bare), TitleFacts.encode(TitleFacts.Facts("en", listOf(28), 300, 6.1, year = 2026, id = 77))).commit()
        assertEquals("the detail page keeps its TMDb id, hence its rating", 77, TitleFacts.tmdbId(context, bare.copy(year = 2026)))
        assertNull("another film of the same name is not mistaken for it", TitleFacts.tmdbId(context, bare.copy(year = 2019)))
        prefs.edit().clear().commit()
    }

    @Test fun tmdbFactsFillTheSitesBlanks() {
        val results = org.json.JSONArray("""[
            {"id":1,"title":"Recep Ivedik 7","original_title":"Recep İvedik 7","release_date":"2022-02-04","original_language":"tr","genre_ids":[35],"vote_count":120,"vote_average":4.9,"popularity":10},
            {"id":2,"title":"Other","original_title":"Other","release_date":"2022-01-01","original_language":"en","genre_ids":[18],"vote_count":9000,"vote_average":8.0,"popularity":99}]""")
        val site = Anime("Recep İvedik 7", "Film", emptyList(), id = "x", provider = "Wiflix", year = 2022)
        val facts = TitleFacts.pick(results, site)!!
        assertEquals("tr", facts.language)
        assertEquals(TitleFacts.decode(TitleFacts.encode(facts)), facts)
        assertNull(TitleFacts.decode("-"))
        // "Not found" is tried again after a fortnight; the old undated mark at once.
        assertNull(TitleFacts.decode(TitleFacts.encode(null, today = 100)))
        assertTrue(TitleFacts.settled(TitleFacts.encode(null, today = 100), today = 110))
        assertFalse(TitleFacts.settled(TitleFacts.encode(null, today = 100), today = 114))
        assertFalse(TitleFacts.settled("-"))
        assertTrue(TitleFacts.settled(TitleFacts.encode(facts)))
        // The sites' transliterations still find the title, one letter apart, with a year.
        assertTrue(TitleFacts.sameTitle(CatalogIdentity.title("Eshref Tek"), CatalogIdentity.title("Eşref Tek"), yearKnown = true))
        assertFalse(TitleFacts.sameTitle(CatalogIdentity.title("Eshref Tek"), CatalogIdentity.title("Eşref Tek"), yearKnown = false))
        assertFalse(TitleFacts.sameTitle(CatalogIdentity.title("Dune"), CatalogIdentity.title("Dunk"), yearKnown = true))
        assertFalse(TitleFacts.sameTitle(CatalogIdentity.title("Avengers"), CatalogIdentity.title("Scavengers"), yearKnown = true))
        val turkish = org.json.JSONArray("""[{"id":337372,"name":"Eşref Tek","original_name":"Eşref Tek","original_language":"tr","first_air_date":"2026-12-15","genre_ids":[18],"vote_count":44,"vote_average":7.0,"popularity":30}]""")
        val eshref = TitleFacts.pick(turkish, Anime("Eshref Tek", "Série", emptyList(), id = "e", provider = "Movix", year = 2026))
        assertEquals("tr", eshref?.language)
        assertEquals(2026, eshref?.year)
        assertEquals(337372, eshref?.id)
        // A card without a year gets TMDb's; one with its own year keeps it.
        val undated = Anime("Club Kid", "Film", emptyList(), id = "c", provider = "Movix")
        assertTrue(TitleFacts.needs(undated.copy(originalLanguage = "en", genres = listOf("Comédie"))))
        assertEquals(2026, TitleFacts.apply(undated, TitleFacts.Facts("en", listOf(35), 114, 8.0, 2026, 1585239)).year)
        assertEquals(2019, TitleFacts.apply(undated.copy(year = 2019), TitleFacts.Facts("en", listOf(35), 114, 8.0, 2026, 1585239)).year)
        // The first, four-field entries are read, then looked up again for their year.
        assertEquals(TitleFacts.Facts("en", listOf(35), 10, 7.0), TitleFacts.decode("en|35|10|7.0"))
        assertFalse(TitleFacts.settled("en|35|10|7.0"))
        assertFalse(SuggestionGate.allows(TitleFacts.apply(Anime("Eshref Tek", "Série", emptyList(), id = "e", provider = "Movix", year = 2026), eshref)))
        val seen = TitleFacts.apply(site, facts)
        assertEquals("tr", seen.originalLanguage)
        assertEquals(listOf("Comédie"), seen.genres)
        assertEquals(120, seen.voteCount)
        // A homonym of another year lends nothing.
        assertNull(TitleFacts.pick(results, site.copy(year = 2010)))
        assertTrue(TitleFacts.needs(site))
        // A card with its TMDb id is read from its own sheet, whatever the site's spelling.
        val sheet = TitleFacts.details(org.json.JSONObject("""{"id":337372,"name":"Eşref Tek","original_language":"tr","genres":[{"id":18,"name":"Drame"}],"vote_count":12,"vote_average":7.1}"""))!!
        assertEquals("tr", sheet.language)
        assertEquals(listOf(18), sheet.genreIds)
        assertFalse(SuggestionGate.allows(TitleFacts.apply(Anime("Eshref Tek", "Série", emptyList(), id = "e", provider = "Movix", tmdbId = 337372), sheet)))
        assertFalse(TitleFacts.needs(site.copy(provider = "TMDB")))
    }
}
