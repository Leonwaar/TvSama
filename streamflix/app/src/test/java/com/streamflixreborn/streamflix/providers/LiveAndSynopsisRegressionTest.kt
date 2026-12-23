package com.streamflixreborn.streamflix.providers

import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Test

class LiveAndSynopsisRegressionTest {
    @Test fun liveEventKeepsBothPublishedPlayers() {
        val doc = Jsoup.parse("""<script>
            embeds = new Array();
            embeds[0] = '<iframe src="https://zonalive.click/player/3/15" width="100%" height="500px" allowfullscreen allow="encrypted-media"></iframe>'; titles[0] = 'Eurosport 1';
            embeds[1] = '<iframe  src="https://zonalive.click/player/3/00" allow="autoplay" allowfullscreen="true"></iframe>'; titles[1] = 'Link 1';
            if (embeds.length == 0) embeds[0] = '<img src="https://bzh.lat/assets/images/nochannel.gif" />;';
            </script>""", "https://bzh.lat/Masters-de-Shanghai---1%2F4-de-Finale--streaming-direct")

        assertEquals(listOf("https://zonalive.click/player/3/15", "https://zonalive.click/player/3/00"),
            VolkaMaxProvider.servers(doc, doc.baseUri()).map { it.src })
    }

    @Test fun liveEmbedArrayKeepsBothPlayersWithEscapedAttributeQuotes() {
        val doc = Jsoup.parse("""<script>const embeds = [
            "<iframe src=\"https://zonalive.click/player/3/15\" allowfullscreen></iframe>",
            '<iframe src="https://zonalive.click/player/3/00" allowfullscreen></iframe>'
        ];</script>""", "https://bzh.lat/match-streaming-direct")

        assertEquals(listOf("https://zonalive.click/player/3/15", "https://zonalive.click/player/3/00"),
            VolkaMaxProvider.servers(doc, doc.baseUri()).map { it.src })
    }

    @Test fun coflixSynopsisPrefersTheContentOverGlobalMetaDescription() {
        val doc = Jsoup.parse("""<head><meta name="description" content="Films Et Séries Streaming Complet✅"></head>
            <body><div class="cf-movie-synopsis"><p>Une équipe isolée découvre une menace inconnue.</p></div></body>""",
            "https://coflix.ac/film/the-thing/")

        assertEquals("Une équipe isolée découvre une menace inconnue.", CoflixProvider.synopsis(doc))
    }
}
