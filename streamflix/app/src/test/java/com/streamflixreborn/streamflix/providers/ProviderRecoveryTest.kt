package com.streamflixreborn.streamflix.providers

import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderRecoveryTest {
    @Test fun myFluneoKeepsSelectedEpisodeLanguageAndServerLabels() {
        val payload = com.google.gson.JsonArray().apply {
            add(1)
            add("""1:{"episode":{"title":"Saiki Kusuo no Psi Nan - 01 VOSTFR - 01","url":"https://vidmoly.example/embed-1.html","embeds_json":"{\"LECTEUR VOE\":\"https://voe.example/e/1\"}"},"anime":{"episodes":[{"url":"https://other.example/wrong-episode"}]}}""")
        }
        val servers = MyFluneoProvider.servers(Jsoup.parse("<script>self.__next_f.push($payload);</script>"))
        assertEquals(2, servers.size)
        assertTrue(servers.all { it.name.contains("VOSTFR") })
        assertTrue(servers.any { it.name == "LECTEUR VOE VOSTFR" })
        assertFalse(servers.any { it.src.contains("wrong-episode") })
    }
    @Test fun myFluneoUsesApiCardsForMoviesAndSeriesAndRejectsInvalidSlugs() {
        val data = com.google.gson.JsonParser.parseString("""{"items":[
            {"title":"Naruto","slug":"naruto","type":"TV","thumbnail":"/poster.jpg"},
            {"title":"Chihiro","slug":"chihiro","type":"movie"},
            {"title":"Invalid","slug":"../auth","type":"TV"}]}""").asJsonObject
        val items = MyFluneoProvider.apiCatalogue(data)
        assertEquals(2, items.size)
        assertTrue(items[0] is com.streamflixreborn.streamflix.models.TvShow)
        assertTrue(items[1] is com.streamflixreborn.streamflix.models.Movie)
        assertEquals("https://myfluneo.eu/poster.jpg", (items[0] as com.streamflixreborn.streamflix.models.TvShow).poster)
    }
    @Test fun myFluneoCatalogueKeepsAbsoluteLinksAndExcludesEpisodeCards() {
        val doc = Jsoup.parse("""<a href="https://myfluneo.eu/anime/naruto"><h3>Naruto</h3><img src="/naruto.webp"></a>
            <a href="/anime/bleach"><h3>Bleach</h3><img src="/bleach.webp"></a>
            <a href="https://myfluneo.eu/anime/naruto/saison-1/episode-12"><h3>Épisode 12</h3></a>
            <a href="/anime/bleach"><h3>Bleach</h3></a>""", "https://myfluneo.eu/catalog?page=2")

        val titles = MyFluneoProvider.catalogue(doc)

        assertEquals(listOf("Naruto", "Bleach"), titles.map { it.title })
        assertEquals(listOf("https://myfluneo.eu/anime/naruto", "https://myfluneo.eu/anime/bleach"), titles.map { it.id })
        assertEquals("https://myfluneo.eu/naruto.webp", titles.first().poster)
    }

    @Test fun sourceAddressValidationAcceptsWiflixCatalogueOutsideHomeBlocks() {
        val doc = Jsoup.parse("""<div id="dle-content"><div class="mov">
            <a class="mov-i" href="/film-en-streaming/42-film.html"><img src="/film.jpg" alt="Film"></a>
            <a class="mov-t" href="/film-en-streaming/42-film.html">Film</a>
            </div></div>""", "https://flemmix.style/film-en-streaming/page/2/")

        assertTrue(SourceAddressValidation.compatible("Wiflix", doc))
        doc.prepend("<title>Just a moment...</title>")
        assertFalse(SourceAddressValidation.compatible("Wiflix", doc))
    }

    @Test fun livePlayersUseLazyIframesAndDeduplicateResolvedUrls() {
        val doc = Jsoup.parse("""<iframe data-src="/player/42"></iframe>
            <iframe data-src="https://live.example/player/42"></iframe>
            <iframe data-src="javascript:alert(1)"></iframe>""", "https://live.example/match-streaming-direct")

        assertEquals(listOf("https://live.example/player/42"), VolkaMaxProvider.servers(doc, doc.baseUri()).map { it.src })
    }

    @Test fun livePlayersReadConstEmbedArray() {
        val doc = Jsoup.parse("""<script>const embeds = [
            "<iframe src='https://player.example/live/1'></iframe>",
            "<iframe src='/player/2'></iframe>"
        ];</script>""", "https://live.example/match-streaming-direct")

        assertEquals(listOf("https://player.example/live/1", "https://live.example/player/2"),
            VolkaMaxProvider.servers(doc, doc.baseUri()).map { it.src })
    }

    @Test fun livePlayersReadLetEmbedArray() {
        val doc = Jsoup.parse("""<script>let embeds = ['<iframe src="https://player.example/live/3"></iframe>'];</script>""",
            "https://live.example/match-streaming-direct")

        assertEquals(listOf("https://player.example/live/3"), VolkaMaxProvider.servers(doc, doc.baseUri()).map { it.src })
    }
}
