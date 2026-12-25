package fr.nekotv

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Sans TMDb, Cinemeta complète la fiche, sans jamais prendre l'affiche d'une autre œuvre. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class)
class CinemetaMetadataTest {
    private val search = """{"metas":[
        {"id":"tt0133093","imdb_id":"tt0133093","type":"movie","name":"The Matrix","releaseInfo":"1999"},
        {"id":"tt0234215","imdb_id":"tt0234215","type":"movie","name":"The Matrix Reloaded","releaseInfo":"2003"},
        {"id":"tt9999999","imdb_id":"tt9999999","type":"movie","name":"The Matrix","releaseInfo":"2031"}]}"""
    private val meta = """{"meta":{"imdb_id":"tt0133093","name":"The Matrix","releaseInfo":"1999","released":"1999-03-31T00:00:00.000Z",
        "poster":"https://images.metahub.space/poster/small/tt0133093/img","background":"https://images.metahub.space/background/medium/tt0133093/img",
        "genres":["Action","Sci-Fi"],"imdbRating":"8.7","moviedb_id":"603","description":"A computer hacker learns the truth."}}"""
    private val film = Anime("The Matrix", "Film", emptyList(), "m", provider = "Site", year = 1999,
        description = "Thomas Anderson, programmeur le jour, devient Neo la nuit venue et découvre la vérité sur la Matrice.")

    @Test fun theCardIsCompletedFromCinemetaAndKeepsItsFrenchSynopsis() {
        val asked = mutableListOf<String>()
        val enriched = CinemetaMetadata.enrich(film) { url -> asked += url; if ("/catalog/" in url) search else meta }
        assertEquals("tt0133093", enriched.imdbId)
        assertEquals(603, enriched.tmdbId)
        assertTrue(enriched.poster.startsWith("https://images.metahub.space/poster"))
        assertEquals(listOf("Action", "Science-Fiction"), enriched.genres)
        assertEquals(8.7, enriched.rating, 0.001)
        assertEquals("1999-03-31", enriched.firstAired)
        assertTrue(enriched.description.startsWith("Thomas Anderson"))
        assertTrue(asked.last().endsWith("/meta/movie/tt0133093.json"))
    }

    @Test fun aKnownImdbIdSkipsTheSearch() {
        val asked = mutableListOf<String>()
        CinemetaMetadata.enrich(film.copy(imdbId = "tt0133093")) { url -> asked += url; meta }
        assertEquals(1, asked.size)
    }

    @Test fun anAmbiguousOrDifferentWorkIsNeverUsed() {
        val undated = film.copy(year = null)
        assertNull("même nom, deux années : ambigu", CinemetaMetadata.choose(undated, JSONObject(search).getJSONArray("metas")))
        val other = Anime("Inception", "Film", emptyList(), "i", year = 2010)
        assertNull(CinemetaMetadata.choose(other, JSONObject(search).getJSONArray("metas")))
        assertEquals(other, CinemetaMetadata.enrich(other) { search })
    }

    @Test fun anEnglishSynopsisOnlyFillsABlankOne() {
        val bare = film.copy(description = "")
        assertEquals("A computer hacker learns the truth.", CinemetaMetadata.apply(bare, JSONObject(meta).getJSONObject("meta")).description)
    }

    @Test fun cinemetaRanksTheSearchWhenTmdbIsOut() {
        val scores = CinemetaMetadata.popularity("matrix") { url -> if ("/movie/" in url) search else """{"metas":[]}""" }
        assertTrue(scores[CatalogIdentity.title("The Matrix")]!! > scores[CatalogIdentity.title("The Matrix Reloaded")]!!)
    }

    @Test fun aNetworkFailureLeavesTheCardUntouched() {
        assertEquals(film, CinemetaMetadata.enrich(film) { null })
        assertEquals(film, CinemetaMetadata.enrich(film) { "<html>503</html>" })
    }
}
