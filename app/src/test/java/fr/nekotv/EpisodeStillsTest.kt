package fr.nekotv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [28], application = android.app.Application::class)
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

    @Test fun leFlouEstLisseEtNeDevoilePlusLesDetails() {
        val w = StillBlur.DECODE_WIDTH; val h = StillBlur.DECODE_HEIGHT
        // Un damier noir et blanc d'un point : tout le détail possible.
        val board = IntArray(w * h) { i -> if ((i % w + i / w) % 2 == 0) 0xFFFFFFFF.toInt() else 0xFF000000.toInt() }
        val soft = StillBlur.soften(board, w, h)
        val grey = soft.map { (it shr 8) and 0xFF }
        assertTrue("le damier devient un gris uni", grey.all { it in 110..145 })
        assertTrue("opaque", soft.all { it ushr 24 == 0xFF })
        // Un bord net (moitié blanche, moitié noire) devient un dégradé : pas de marche entre deux points voisins.
        val edge = IntArray(w * h) { i -> if (i % w < w / 2) 0xFFFFFFFF.toInt() else 0xFF000000.toInt() }
        val row = StillBlur.soften(edge, w, h).let { blurred -> (0 until w).map { blurred[(h / 2) * w + it] and 0xFF } }
        assertTrue(row.zipWithNext().all { (a, b) -> kotlin.math.abs(a - b) <= 26 })
        assertTrue("assez large pour ne rien deviner", row.count { it in 10..245 } >= 12)
    }

    @Test fun leFlouSeRegleSerieParSerie() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val who = Anime("Doctor Who", "Série", emptyList(), year = 2005, imdbId = "tt0436992")
        val other = Anime("Sherlock", "Série", emptyList(), year = 2010, imdbId = "tt1475582")
        assertFalse(StillBlur.isOn(context, who))
        StillBlur.set(context, who, true)
        assertTrue(StillBlur.isOn(context, who))
        assertFalse("les autres séries ne changent pas", StillBlur.isOn(context, other))
        assertTrue("une copie du site sans identifiant garde le choix", StillBlur.isOn(context, who.copy(imdbId = null)))
        assertFalse("la série de 1963 est une autre série", StillBlur.isOn(context, Anime("Doctor Who", "Série", emptyList(), year = 1963)))
    }
}
