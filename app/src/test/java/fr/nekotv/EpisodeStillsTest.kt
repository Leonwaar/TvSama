package fr.nekotv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeStillsTest {
    private fun episode(season: Int, number: Int, language: String, poster: String = "") =
        Episode("Épisode $number $language", "", emptyList(), "$season:$number:$language", number, season, poster, language)

    @Test fun lImageDUneAutreVersionDuMemeEpisodeServiraLAperçu() {
        // Le site affiché en premier (VF) n'a pas d'image ; la copie VOSTFR en a une.
        val stills = episodeStills(listOf(episode(13, 1, "VF"), episode(13, 1, "VOSTFR", "https://img/13-1.jpg"), episode(13, 2, "VF")))
        assertEquals("https://img/13-1.jpg", stills["13|1"])
        assertEquals(null, stills["13|2"])
    }

    @Test fun leMessageTorrentPrevientDeLAttente() {
        assertTrue(TORRENT_WAIT_NOTICE.contains("plus de temps"))
    }

    @Test fun unAperçuFlouteGardeSiPeuDePixelsQueRienNeSeDevine() {
        val (w, h) = BLURRED_DECODE
        assertTrue(w <= 32 && h <= 18)
    }
}
