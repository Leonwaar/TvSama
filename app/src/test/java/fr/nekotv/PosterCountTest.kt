package fr.nekotv

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Affiches par rangée : 8 sur le bureau (60 %), inchangé sur TV et téléphone. */
class PosterCountTest {
    @Test fun leBureauMontreHuitAffiches() {
        // Fenêtre de bureau à 60 % : 1600 dp moins les marges de la page.
        assertEquals(8, posterCount(1550.dp).toInt())
    }

    @Test fun laTelevisionEtLeTelephoneNeChangentPas() {
        assertEquals(4.4f, posterCount(930.dp))
        assertEquals(6.4f, posterCount(1280.dp))
        assertEquals(2.6f, posterCount(380.dp))
    }

    @Test fun lAffichageCompactMontrePlusDAffiches() {
        // « Taille des affiches : Compact » : environ deux affiches de plus par rangée, partout.
        for (width in listOf(380.dp, 930.dp, 1280.dp, 1550.dp)) {
            val more = posterCount(width, compact = true) - posterCount(width)
            assertTrue("$width : $more", more >= .8f)
        }
        assertTrue(posterCell(wide = true, compact = true) < posterCell(wide = true, compact = false))
        assertTrue(posterCell(wide = false, compact = true) < posterCell(wide = false, compact = false))
    }
}
