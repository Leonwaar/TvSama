package fr.nekotv

import org.junit.Assert.assertEquals
import org.junit.Test

/** Bandeau des sources du lecteur : tout sur une carte, sans « ? » quand le débit est inconnu. */
class PlayerSourcesTest {
    private fun source(provider: String, mime: String? = null, latency: Long = -1, seeders: Int = -1, language: String = "VF") =
        VideoSource("nom", "https://exemple/$provider", language, "1080p", provider, mimeType = mime, latencyMs = latency, seeders = seeders)

    @Test fun serveurQualiteEtDebit() {
        assertEquals("Wiflix · 720p · 120 ms", playerSourceDetails(source("Wiflix", latency = 120), "720p"))
        assertEquals("Wiflix · 1080p", playerSourceDetails(source("Wiflix"), "1080p"))
    }

    @Test fun unTorrentDitQuEstUnTorrentEtSesPairs() {
        assertEquals("Torrentio · 1080p · 42 pairs", playerSourceDetails(source("Torrentio", "application/x-bittorrent", seeders = 42), "1080p"))
        assertEquals("Torrent · Nyaa · 1080p · pairs ?", playerSourceDetails(source("Nyaa", "application/x-bittorrent"), "1080p"))
    }

    @Test fun laVersionEstToujoursAffichee() {
        assertEquals("VOSTFR", playerSourceVersion("VOSTFR"))
        assertEquals("?", playerSourceVersion(""))
    }
}
