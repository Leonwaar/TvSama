package com.streamflixreborn.streamflix.providers

import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lecture de secours d'une page de lecteur : seuls les hébergeurs lisibles, avec une langue sûre. */
class PlayerPageScanTest {
    private val readable: (String) -> Boolean = { url ->
        listOf("uqload.", "vidmoly.", "voe.", "dood.").any { it in url } || Regex("\\.(m3u8|mp4)").containsMatchIn(url)
    }

    @Test fun labelledPlayersKeepTheirLanguageAndUnknownHostsAreIgnored() {
        val doc = Jsoup.parse("""
            <div class="tabs"><ul>
              <li class="lang-vf"><a data-url="https://uqload.cx/embed-abc.html">Uqload VF</a></li>
              <li class="lang-vostfr"><a data-url="https://vidmoly.to/embed-xyz.html">Vidmoly VOSTFR</a></li>
              <li><a href="https://unknownhost.example/e/1">Autre VF</a></li>
              <li><a href="/film/suivant.html">Film suivant</a></li>
            </ul></div>""", "https://site.example/film/matrix.html")
        val servers = PlayerPageScan.servers(doc, readable)
        assertEquals(listOf("https://uqload.cx/embed-abc.html", "https://vidmoly.to/embed-xyz.html"), servers.map { it.src })
        assertEquals(listOf("Uqload VF", "Vidmoly VOSTFR"), servers.map { it.name })
    }

    @Test fun anUnlabelledPlayerIsDroppedWhenThePageOffersAnotherVersion() {
        val doc = Jsoup.parse("""<nav><a href="/vostfr/">Films VOSTFR</a></nav>
            <iframe src="https://voe.sx/e/abc123xyz"></iframe>""", "https://site.example/film/x.html")
        assertTrue(PlayerPageScan.servers(doc, readable).isEmpty())
    }

    @Test fun anUnlabelledPlayerFollowsTheSiteWhenThePageNamesNoOtherVersion() {
        val doc = Jsoup.parse("""<h1>Matrix</h1><iframe data-src="//voe.sx/e/abc123xyz"></iframe>""", "https://site.example/film/x.html")
        val servers = PlayerPageScan.servers(doc, readable)
        assertEquals(listOf("https://voe.sx/e/abc123xyz"), servers.map { it.src })
        assertEquals("Voe", servers.single().name)
    }

    @Test fun aLinkBetweenTwoVersionsIsAmbiguousAndDropped() {
        val doc = Jsoup.parse("""<div title="VF et VOSTFR"><iframe src="https://dood.li/e/abc123xyz"></iframe></div>""", "https://site.example/f.html")
        assertTrue(PlayerPageScan.servers(doc, readable).isEmpty())
    }

    @Test fun scriptPlayersTakeTheLanguageWrittenJustBeforeThem() {
        val doc = Jsoup.parse("""<script>var players = {"vf": ["https:\/\/uqload.cx\/embed-1.html"],
            "vostfr": ["https://vidmoly.to/embed-2.html"], "logo": "https://cdn.example/logo.png"};</script>""", "https://site.example/f.html")
        val servers = PlayerPageScan.servers(doc, readable)
        assertEquals(listOf("Uqload VF", "Vidmoly VOSTFR"), servers.map { it.name })
        assertEquals("https://uqload.cx/embed-1.html", servers.first().src)
    }

    @Test fun scriptTemplatesCutBeforeTheirIdAreNotPlayers() {
        val doc = Jsoup.parse("""<script>var u = 'https://vidmoly.to/embed-' + id + '.html'; var v = "https://voe.sx/";</script>""",
            "https://site.example/films/x.html")
        assertTrue(PlayerPageScan.servers(doc, readable).isEmpty())
        assertTrue(PlayerPageScan.complete("https://uqload.cx/embed-abc12.html"))
        assertTrue(PlayerPageScan.complete("https://dood.li/e/x?id=abcdef"))
    }

    @Test fun theSitesOwnLinksAreNeverPlayers() {
        val doc = Jsoup.parse("""<a href="https://site.example/uqload.html">uqload</a>""", "https://site.example/f.html")
        assertTrue(PlayerPageScan.servers(doc) { true }.isEmpty())
    }
}

class PlayerPageScanPageLanguageTest {
    private val readable: (String) -> Boolean = { "uqload." in it || "voe." in it }

    @Test fun thePageAddressNamesTheVersionOfItsPlayers() {
        val doc = Jsoup.parse("""<nav>Films VF · Animés VOSTFR</nav>
            <select id="lecteurs"><option value="https://uqload.vc/embed-1.html">Lecteur 1 — uqload.vc</option></select>""",
            "https://anime.example/anime/ace/saison-4/vostfr/episode-11/")
        assertEquals(listOf("Uqload VOSTFR"), PlayerPageScan.servers(doc, readable).map { it.name })
    }

    @Test fun thePageTitleNamesItWhenTheAddressDoesNot() {
        val doc = Jsoup.parse("""<title>Matrix (1999) en VF</title><nav>VOSTFR</nav><iframe src="https://voe.sx/e/k1x9z8w"></iframe>""",
            "https://site.example/films/123-matrix.html")
        assertEquals(listOf("Voe VF"), PlayerPageScan.servers(doc, readable).map { it.name })
    }

    @Test fun aMarkerNextToTheLinkWinsOverThePage() {
        val doc = Jsoup.parse("""<li data-lang="vf"><a data-url="https://voe.sx/e/k2x9z8w">Voe</a></li>""",
            "https://site.example/anime/x/vostfr/episode-1/")
        assertEquals(listOf("Voe VF"), PlayerPageScan.servers(doc, readable).map { it.name })
    }
}
