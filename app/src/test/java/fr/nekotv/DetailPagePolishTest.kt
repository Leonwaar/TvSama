package fr.nekotv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DetailPagePolishTest {
    private fun series(first: String?, last: String?, status: String?) =
        Anime("Saiki Kusuo", "Série", emptyList(), firstAired = first, lastAired = last, status = status, genres = listOf("Comédie", "Animation"))

    @Test
    fun `detail page shows a single date line`() {
        assertEquals("2016 – 2018 · Comédie · Animation", ReleaseInfoFormatter.detailLine(series("2016-07-04", "2018-06-26", "terminee")))
        assertEquals("2021 – en cours · Comédie · Animation", ReleaseInfoFormatter.detailLine(series("2021-01-10", "2024-03-01", "en_cours")))
        assertEquals("2019 · Comédie · Animation", ReleaseInfoFormatter.detailLine(series("2019-12-30", "2019-12-30", null)))
        assertEquals("12 mars 2024", ReleaseInfoFormatter.detailLine(Anime("Film", "Film", emptyList(), firstAired = "2024-03-12")))
        assertEquals("2010", ReleaseInfoFormatter.detailLine(Anime("Film", "Film", emptyList(), year = 2010)))
    }

    @Test
    fun `synopsis is cleaned of html, credits and placeholders`() {
        assertEquals("Un lycéen télépathe veut une vie normale.",
            SynopsisResolver.clean("<p>Un lycéen télépathe<br/> veut une vie normale.</p> (Source: Crunchyroll)"))
        assertEquals("Une famille et ses secrets.", SynopsisResolver.clean("Une famille &amp; ses secrets. Lire la suite").replace("&", "et"))
        assertEquals("", SynopsisResolver.clean("Nous n'avons pas de synopsis en français."))
        assertEquals("", SynopsisResolver.resolveOverview(Anime("X", "Film", emptyList())).text)
    }

    @Test
    fun `french synopsis comes from the matching tmdb card only`() {
        val html = """<div class="media-card-list">
            <div data-object-id="a"><h2><span>Saiki Kusuo no Ψ Nan : Le retour</span><span class="font-light"> (斉木楠雄のΨ難 Ψ始動編)</span></h2>
              <span class="release_date">30 décembre 2019</span><p>Kusuo et ses amis sont de retour pour une nouvelle année pleine de problèmes.</p></div>
            <div data-object-id="b"><h2><span>Saiki Kusuo no Ψ Nan</span><span class="font-light"> (Saiki Kusuo)</span></h2>
              <span class="release_date">4 juillet 2016</span><p>Kusuo Saiki est un lycéen qui possède des pouvoirs et qui veut une vie normale.</p></div>
            <div data-object-id="c"><h2><span>Saiki Kusuo</span></h2>
              <span class="release_date">1 janvier 1990</span><p>Un autre titre homonyme qui n'a rien à voir avec la série.</p></div>
        </div>"""
        assertEquals("Kusuo Saiki est un lycéen qui possède des pouvoirs et qui veut une vie normale.",
            FrenchSynopsis.pick(html, Anime("Saiki Kusuo", "Série", emptyList(), year = 2016)))
        assertNull(FrenchSynopsis.pick(html, Anime("Breaking Bad", "Série", emptyList(), year = 2008)))
    }
}
