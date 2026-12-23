package com.streamflixreborn.streamflix.providers

import com.google.gson.JsonParser
import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.TvShow
import org.junit.Assert.*
import org.junit.Test

/** Purstream's public API: cards, sheets, episodes and the VF/VOSTFR gate on HLS tracks. */
class PurstreamProviderTest {
    private fun fixture(name: String) = JsonParser.parseString(javaClass.classLoader!!.getResource("fixtures/$name")!!.readText()).asJsonObject

    @Test fun searchCardsBecomeFilmsAndSeries() {
        val items = fixture("purstream-search.json").getAsJsonObject("data").getAsJsonObject("items").getAsJsonObject("movies").get("items")
        val show = PurstreamProvider.cards(items).single() as TvShow
        assertEquals("https://purstream.now/serie/3852", show.id)
        assertEquals("Breaking Bad", show.title)
        assertTrue(show.poster!!.startsWith("https://"))
        assertEquals(3852, PurstreamProvider.internalId("${show.id}#s=1&e=2&v=VF"))
    }

    @Test fun aMultiFilmIsOfferedInBothVersions() {
        val sheet = PurstreamProvider.sheet(fixture("purstream-movie.json"))!!
        assertEquals(27205, sheet.tmdbId)
        assertEquals("2010", sheet.released)
        assertEquals(8.4, sheet.rating!!, 1e-9)
        assertEquals(listOf("Action", "Aventure", "Science-Fiction"), sheet.genres)
        val servers = PurstreamProvider.servers(sheet, PurstreamProvider.movieId(sheet.id))
        assertEquals(listOf("Purstream 1080p VF", "Purstream 1080p VOSTFR"), servers.map { it.name })
        assertTrue(servers.all { it.src.endsWith("/master.m3u8") && it.id.contains("#MULTI/") })
    }

    @Test fun seriesKeepTheirSeasonsAndOneEpisodePerVersion() {
        val sheet = PurstreamProvider.sheet(fixture("purstream-series.json"))!!
        // The MP4 "Source 1" redirects outside the media host: never kept.
        assertTrue(sheet.files.none { it.url.endsWith(".mp4") })
        assertEquals(listOf(1, 2), PurstreamProvider.seasons(sheet).map { it.number })
        assertEquals(listOf("Épisode 1 VF", "Épisode 1 VOSTFR", "Épisode 2 VF", "Épisode 2 VOSTFR"),
            PurstreamProvider.episodes(sheet, 1).map { it.title })
        // A VOSTFR-only file gives no VF episode.
        assertEquals(listOf("Épisode 1 VF", "Épisode 1 VOSTFR", "Épisode 2 VOSTFR"), PurstreamProvider.episodes(sheet, 2).map { it.title })
        val vostfr = PurstreamProvider.servers(sheet, "${PurstreamProvider.showId(3852)}#s=2&e=2&v=VOSTFR")
        assertEquals(listOf("Purstream 720p VOSTFR"), vostfr.map { it.name })
        assertTrue(PurstreamProvider.servers(sheet, "${PurstreamProvider.showId(3852)}#s=2&e=2&v=VF").isEmpty())
    }

    @Test fun versionsAreConfirmedByThePlaylistTracks() {
        val multi = PurstreamProvider.tracks("""
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="Français",DEFAULT=YES,LANGUAGE="fr",URI="audio_fr/playlist.m3u8"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="English",DEFAULT=NO,LANGUAGE="en",URI="audio_en/playlist.m3u8"
            #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",NAME="Français (Forced)",FORCED=YES,LANGUAGE="fre",URI="subs_fre_forced.vtt"
            #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",NAME="Français",FORCED=NO,LANGUAGE="fre",URI="subs_fre.vtt"
            #EXT-X-STREAM-INF:BANDWIDTH=3000000,AUDIO="audio",SUBTITLES="subs"
            720p/playlist.m3u8""".trimIndent())
        assertTrue(PurstreamProvider.confirms("VF", "MULTI", multi))
        assertTrue(PurstreamProvider.confirms("VOSTFR", "MULTI", multi))

        val forcedOnly = PurstreamProvider.Tracks(listOf("fr", "en"), emptyList())
        assertFalse("des sous-titres forcés ne font pas une VOSTFR", PurstreamProvider.confirms("VOSTFR", "MULTI", forcedOnly))
        val englishOnly = PurstreamProvider.Tracks(listOf("en"), listOf("fre"))
        assertFalse("pas de VF sans piste française", PurstreamProvider.confirms("VF", "MULTI", englishOnly))
        assertTrue(PurstreamProvider.confirms("VOSTFR", "VOSTFR", PurstreamProvider.Tracks(emptyList(), listOf("fre"))))
        assertFalse(PurstreamProvider.confirms("VOSTFR", "VOSTFR", PurstreamProvider.Tracks(emptyList(), listOf("eng"))))
        assertTrue(PurstreamProvider.confirms("VF", "VF", PurstreamProvider.Tracks(emptyList(), emptyList())))
        assertFalse("un fichier VOSTFR muet sur l'audio n'est pas une VF", PurstreamProvider.confirms("VF", "VOSTFR", PurstreamProvider.Tracks(emptyList(), emptyList())))
    }

    @Test fun theApiFollowsTheSiteAddress() {
        assertEquals("https://api.purstream.now/api/v1/", PurstreamProvider.apiBase("https://purstream.now/"))
        assertEquals("https://api.purstream.tech/api/v1/", PurstreamProvider.apiBase("https://www.purstream.tech/"))
        assertTrue(SourceAddressValidation.compatible("Purstream", org.jsoup.Jsoup.parse(
            """<html><head><title>Purstream</title><script type="module" crossorigin src="/assets/index.iblTSWkM.js"></script></head><body><div id="root"></div></body></html>""")))
        assertFalse(SourceAddressValidation.compatible("Purstream", org.jsoup.Jsoup.parse("<title>GRANAT88</title>")))
    }
}
