package fr.nekotv

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SimilarTitlesTest {
    private fun movie(id: Int, title: String, votes: Int = 5000, date: String = "2008-07-16", extra: String = "") =
        """{"id":$id,"title":"$title","poster_path":"/p$id.jpg","vote_average":8.0,"vote_count":$votes,"release_date":"$date","genre_ids":[28]$extra}"""

    @Test fun batmanLeadsToNolanTheSagaAndTheLeadActor() {
        val details = JSONObject("""{"title":"Batman Begins","belongs_to_collection":{"id":263,"name":"The Dark Knight - Saga"},
            "credits":{"cast":[{"id":3894,"name":"Christian Bale"}],"crew":[{"id":1,"name":"Quelqu'un","job":"Producer"},{"id":525,"name":"Christopher Nolan","job":"Director"}]}}""")
        val plan = Similar.plan(details, "movie")
        assertEquals(263 to "The Dark Knight", plan.collection)
        assertEquals(Triple(525, "Christopher Nolan", true), plan.maker)
        assertEquals(3894 to "Christian Bale", plan.actor)

        val saga = Similar.saga(JSONObject("""{"parts":[${movie(3, "The Dark Knight Rises", date = "2012-07-20")},${movie(1, "Batman Begins", date = "2005-06-15")},${movie(2, "The Dark Knight")}]}"""))
        assertEquals(listOf("Batman Begins", "The Dark Knight", "The Dark Knight Rises"), saga.map { it.title })
        val row = Similar.row("La saga · The Dark Knight", "", saga, setOf(CatalogIdentity.title("Batman Begins")), sortByVotes = false)!!
        assertEquals("le titre ouvert n'y est pas", listOf("The Dark Knight", "The Dark Knight Rises"), row.items.map { it.title })

        val nolan = Similar.made(JSONObject("""{"crew":[${movie(10, "Inception", votes = 30000, extra = ",\"job\":\"Director\"")},
            ${movie(11, "Interstellar", votes = 32000, extra = ",\"job\":\"Director\"")},${movie(12, "Produit seulement", extra = ",\"job\":\"Producer\"")}]}"""), "movie")
        val nolanRow = Similar.row("Réalisé par Christopher Nolan", "", nolan, emptySet())!!
        assertEquals("les plus reconnus d'abord, pas les productions", listOf("Interstellar", "Inception"), nolanRow.items.map { it.title })
    }

    @Test fun actorRowSkipsTalkShowsCameosAndUnknownTitles() {
        val credits = JSONObject("""{"cast":[
            ${movie(20, "Le Prestige", extra = ",\"order\":1,\"media_type\":\"movie\"")},
            ${movie(21, "Figurant", extra = ",\"order\":40,\"media_type\":\"movie\"")},
            ${movie(22, "Talk-show", extra = ",\"order\":0,\"media_type\":\"movie\",\"genre_ids\":[10767]").replace("\"genre_ids\":[28],", "")},
            ${movie(23, "Inconnu", votes = 20, extra = ",\"order\":0,\"media_type\":\"movie\"")}]}""")
        assertEquals(listOf("Le Prestige"), Similar.played(credits).map { it.title })
    }

    @Test fun seriesUseTheirCreatorAndThinRowsAreDropped() {
        val plan = Similar.plan(JSONObject("""{"name":"Breaking Bad","created_by":[{"id":66633,"name":"Vince Gilligan"}],"credits":{"cast":[]}}"""), "tv")
        assertEquals(Triple(66633, "Vince Gilligan", false), plan.maker)
        assertNull(plan.actor)
        assertNull("une seule carte ne fait pas une rangée", Similar.row("x", "", listOf(Anime("A", "Film", emptyList(), "a")), emptySet()))
    }

    @Test fun voirPlusNeverEndsButLoadsOnePageAtATime() = kotlinx.coroutines.runBlocking {
        fun cards(prefix: String, n: Int) = (1..n).map { Anime("$prefix$it", "Film", emptyList(), "$prefix$it") }
        val calls = mutableListOf<String>()
        val pager = SimilarPager(cards("Nolan ", 25), listOf(
            { p -> calls += "recos$p"; if (p == 1) cards("Reco ", 20) else emptyList() },
            { p -> calls += "genres$p"; cards("Genre$p-", 20) },
        ), exclude = setOf(CatalogIdentity.title("Batman Begins")), maxPages = 3)
        assertEquals("d'abord la fin de la liste du réalisateur", cards("Nolan ", 25).drop(20), pager.page(1))
        assertTrue("rien n'est chargé à l'avance", calls.isEmpty())
        assertEquals("Reco 1", pager.page(2).first().title)
        assertEquals("une source vide passe la main à la suivante", "Genre1-1", pager.page(3).first().title)
        assertEquals(listOf("recos1", "recos2", "genres1"), calls)
        assertEquals("Genre2-1", pager.page(4).first().title)
        pager.page(5)
        assertTrue("fin seulement quand toutes les sources sont épuisées", pager.page(6).isEmpty())
    }

    @Test fun menuIsShortAndGrouped() {
        val labels = NavMenu.groups(paired = false).flatMap { g -> g.entries.map { it.label } }
        assertEquals(listOf("Accueil", "Mixer", "TV & Direct", "Ma liste", "Téléchargements", "Réglages"), labels)
        val all = NavMenu.groups(paired = false).flatMap { it.entries }
        assertTrue("Direct reste sous TV & Direct", all.first { it.label == "TV & Direct" }.isCurrent(Page.LIVE))
        assertTrue("Reprendre est dans Ma liste", all.first { it.label == "Ma liste" }.isCurrent(Page.HISTORY))
        assertTrue("Sources est dans Réglages", all.first { it.label == "Réglages" }.isCurrent(Page.SOURCES))
        assertTrue(NavMenu.groups(paired = true).flatMap { it.entries }.any { it.page == Page.REMOTE })
    }
}
