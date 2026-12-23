package com.streamflixreborn.streamflix.providers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Payloads captured from api.movix.ninja on 2026-12-17. */
class MovixParsingTest {
    @Test fun `PurStream multi master is offered once per version`() {
        val json = """{"purstream_id":3852,"season":1,"episode":1,"sources":[{"url":"https://free.finepulfe.xyz/tv/1396-yh3cz/S01/E01/master.m3u8","name":"pulse | 1080p | MULTI","format":"m3u8"}]}"""
        val servers = MovixProvider.purStream(json)
        assertEquals(listOf("PurStream 1080p VF", "PurStream 1080p VOSTFR"), servers.map { it.name })
        assertTrue(servers.all { it.src.endsWith("master.m3u8") })
        assertEquals(2, servers.map { it.id }.distinct().size)
    }

    @Test fun `PurStream without published language is not offered`() {
        val json = """{"sources":[{"url":"https://cdn.example/x/master.m3u8","name":"pulse | 720p","format":"m3u8"}]}"""
        assertTrue(MovixProvider.purStream(json).isEmpty())
    }

    @Test fun `Wiflix season keeps the requested episode and its labelled versions`() {
        val json = """{"success":true,"episodes":{"1":{"vf":[{"name":"uqload.vc","url":"https://uqload.vc/embed-a.html","episode":1,"type":"VF"}],
            "vostfr":[{"name":"vidara.to","url":"https://vidara.to/e/b","episode":1,"type":"VOSTFR"}]},
            "2":{"vf":[{"name":"uqload.vc","url":"https://uqload.vc/embed-c.html","episode":2,"type":"VF"}]}}}"""
        assertEquals(listOf("Wiflix uqload.vc VF", "Wiflix vidara.to VOSTFR"), MovixProvider.wiflix(json, 1).map { it.name })
        assertEquals(listOf("https://uqload.vc/embed-c.html"), MovixProvider.wiflix(json, 2).map { it.src })
    }

    @Test fun `FStream skips Movix redirect pages`() {
        val json = """{"success":true,"episodes":{"1":{"number":1,"languages":{"VF":[
            {"url":"https://vidzy.org/embed-1.html","player":"Vidzy"},
            {"url":"https://api.moviez.ac/serie/1396/1/1?lang=vf","player":"Mov"}],"VOSTFR":[{"url":"https://uqload.vc/embed-2.html"}]}}}}"""
        assertEquals(listOf("FStream vidzy.org VF", "FStream uqload.vc VOSTFR"), MovixProvider.fStream(json, 1).map { it.name })
    }

    @Test fun `Anime relay matches the season path and episode index`() {
        val json = """[{"name":"Saiki Kusuo","seasons":[
            {"name":"Saison 1","path":"saison1","episodes":[{"index":1,"streaming_links":[{"language":"vostfr","players":["https://ansembed.net/embed-a.html","https://uqload.vc/embed-b.html"]}]},
                {"index":2,"streaming_links":[{"language":"vostfr","players":["https://uqload.vc/embed-other.html"]}]}]},
            {"name":"Saison 2","path":"saison2","episodes":[{"index":1,"streaming_links":[{"language":"vf","players":["https://uqload.vc/embed-s2.html"]}]}]}]}]"""
        assertEquals(listOf("Anime ansembed.net VOSTFR", "Anime uqload.vc VOSTFR"), MovixProvider.anime(json, 1, 1).map { it.name })
        assertEquals(listOf("Anime uqload.vc VF"), MovixProvider.anime(json, 2, 1).map { it.name })
        assertTrue(MovixProvider.anime("[]", 1, 1).isEmpty())
    }

    @Test fun `community links tolerate a not-found answer`() {
        assertTrue(MovixProvider.links("""{"success":false,"error":"Aucun lien trouvé"}""").isEmpty())
    }

    @Test fun `movix paris is a legacy host of the current site`() {
        assertTrue("movix.paris" in MovixProvider.LEGACY_HOSTS)
        assertTrue(MovixProvider.STREAM_HEADERS.keys == setOf("User-Agent"))
    }
}
