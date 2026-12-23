package com.streamflixreborn.streamflix.providers

import com.google.gson.JsonParser
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

/** Sources added from OùStreamer's directory: shapes taken from the sites' real answers. */
class OuStreamerSourcesTest {
    private fun fixture(name: String) = javaClass.classLoader!!.getResource("fixtures/$name")!!.readText()

    @Test fun streamFlixFilmsAreKeyedByTmdbAndPlayTheSiteMp4() {
        val record = JsonParser.parseString(fixture("streamflix-inception.json")).asJsonObject
        val (movie, file) = StreamFlixSiteProvider.film(record)!!
        assertEquals(27205, StreamFlixSiteProvider.tmdbOf(movie.id))
        assertEquals("Inception", movie.title)
        assertEquals(2010, movie.released?.get(java.util.Calendar.YEAR))
        assertTrue(file.startsWith("https://") && file.endsWith(".mp4"))
        assertEquals("VF", StreamFlixSiteProvider.declaredLanguage(file))
        assertEquals("StreamFlix VF", StreamFlixSiteProvider.servers(file).single().name)
        record.addProperty("is_active", false)
        assertNull("film retiré par le site", StreamFlixSiteProvider.film(record))
    }

    @Test fun streamFlixAudioMustBeFrenchOrUndeclaredUnderAVfLabel() {
        val vf = "https://media.example/series/VF/Inception/S01/Inception-S01-E01.mp4"
        assertTrue(StreamFlixSiteProvider.confirmedFrench(vf, listOf("und")))
        assertTrue(StreamFlixSiteProvider.confirmedFrench("https://media.example/x.mp4", listOf("fre")))
        assertFalse("piste anglaise sous une étiquette VF", StreamFlixSiteProvider.confirmedFrench(vf, listOf("eng")))
        assertFalse("ni étiquette ni piste française", StreamFlixSiteProvider.confirmedFrench("https://media.example/x.mp4", listOf("und")))
        assertTrue(Provider.providers.keys.any { it.name == "StreamFlix" })
        assertFalse(Provider.supportsTvShows(StreamFlixSiteProvider))
    }

    @Test fun vostAnimeSeriesEpisodesAndPlayerAreRead() {
        val search = Jsoup.parse("""<article class="bs"><div class="bsx"><a href="https://voiranime.be/series/one-piece-heroines/" title="One Piece: Heroines" class="tip">
            <div class="limit"><img src="https://i1.wp.com/voiranime.be/p.jpg"></div><div class="tt"> One Piece: Heroines<h2>One Piece: Heroines</h2></div></a></div></article>
            <a href="https://voiranime.be/series/?status=Upcoming&amp;type=">À venir</a>""", "https://voiranime.be/")
        val card = VostAnimeProvider.catalogue(search).single()
        assertEquals("https://voiranime.be/series/one-piece-heroines/", card.id)
        assertEquals("One Piece: Heroines", card.title)

        val series = Jsoup.parse("""<div class="eplister"><ul>
            <li><a href="https://voiranime.be/one-piece-episode-1180-vostfr/"><div class="epl-num">1180</div><div class="epl-title">One Piece Épisode 1180 – VOSTFR</div></a></li>
            <li><a href="https://voiranime.be/one-piece-episode-1179-vostfr/"><div class="epl-num">1179</div><div class="epl-title">One Piece Épisode 1179 – VOSTFR</div></a></li></ul></div>""", "https://voiranime.be/")
        assertEquals(listOf(1179, 1180), VostAnimeProvider.episodes(series).map { it.number })

        val episode = Jsoup.parse("""<div id="embed_holder"><div class="player-embed" id="pembed"><p><iframe src="https://vkspeed.com/embed-obu7ytbizrpy.html"></iframe></p></div></div>""", "https://voiranime.be/")
        assertEquals("https://vkspeed.com/embed-obu7ytbizrpy.html", VostAnimeProvider.servers(episode).single().src)
        assertTrue(VostAnimeProvider.animation)
    }

    @Test fun vkspeedPlayersHaveANativeExtractor() {
        val extractor = com.streamflixreborn.streamflix.extractors.Extractor.find("https://vkspeed.com/embed-obu7ytbizrpy.html")
        assertEquals("VkSpeed", extractor?.name)
    }
}

class AnimoflixProviderTest {
    @Test fun catalogueSeasonsEpisodesAndPlayersAreRead() {
        val catalogue = Jsoup.parse("""<div class="cat-grid"><div class="cat-card"><a href="/anime/black-clover/" class="cat-card-link">
            <div class="cat-img-wrap"><img class="cat-img" src="/covers/black-clover.webp" alt="Black Clover"></div>
            <div class="cat-body"><h2 class="cat-title">Black Clover</h2></div></a></div></div>""", "https://animoflix.to/catalogue/?search=black")
        val card = AnimoflixProvider.catalogue(catalogue).single()
        assertEquals("https://animoflix.to/anime/black-clover/", card.id)
        assertEquals("Black Clover", card.title)

        val title = Jsoup.parse("""<div class="seasons-grid">
            <a class="season-card" href="/anime/black-clover/saison-1-avec-fillers/" title="Voir Saison 1 - Avec Fillers"></a>
            <a class="season-card" href="/anime/black-clover/saison-1-sans-fillers/" title="Voir Saison 1 - Sans Fillers"></a>
            <a class="season-card" href="/anime/black-clover/film/" title="Voir Film"></a></div>""", "https://animoflix.to/anime/black-clover/")
        val season = AnimoflixProvider.seasons(title).single()
        assertEquals("la coupe complète garde la numérotation TMDb", "https://animoflix.to/anime/black-clover/saison-1-avec-fillers/", season.id)
        assertEquals(1, season.number)

        val seasonPage = Jsoup.parse("""
            <div class="sw-ep-panel" id="panel-vostfr"><a class="sw-ep-card" href="/anime/black-clover/saison-1-avec-fillers/vostfr/episode-1/">Episode 1</a>
              <a class="sw-ep-card" href="/anime/black-clover/saison-1-avec-fillers/vostfr/episode-2/">Episode 2</a></div>
            <div class="sw-ep-panel" id="panel-vf"><a class="sw-ep-card" href="/anime/black-clover/saison-1-avec-fillers/vf/episode-1/">Episode 1</a></div>
            <div class="sw-ep-panel" id="panel-va"><a class="sw-ep-card" href="/anime/black-clover/saison-1-avec-fillers/va/episode-1/">Episode 1</a></div>""",
            "https://animoflix.to/anime/black-clover/saison-1-avec-fillers/")
        val episodes = AnimoflixProvider.episodes(seasonPage)
        assertEquals(listOf("Épisode 1 VF", "Épisode 1 VOSTFR", "Épisode 2 VOSTFR"), episodes.map { it.title })

        val episode = Jsoup.parse("""<select id="epLecteurSelect">
            <option value="https://ansembed.net/embed-l8py27r6fhfr.html" data-player-type="af-hls">Lecteur 1</option>
            <option value="https://ansembed.net/embed-l8py27r6fhfr.html" data-player-type="iframe">Lecteur 2</option>
            <option value="https://megankiddifference.com/e/uus3xxfs4137">Lecteur 3</option>
            <option value="https://uqload.vc/embed-20b47ids4q2k.html">Lecteur 4</option></select>""",
            "https://animoflix.to/anime/black-clover/saison-1-avec-fillers/vf/episode-1/")
        val servers = AnimoflixProvider.servers(episode)
        assertEquals(listOf("ansembed.net VF", "megankiddifference.com VF", "uqload.vc VF"), servers.map { it.name })
        assertEquals("VidMoLy", com.streamflixreborn.streamflix.extractors.Extractor.find(servers.first().src)?.name)
    }
}
