package fr.nekotv.desktop.player

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pas de décodage matériel forcé avec le rendu par rappel (plantage à la lecture sous Windows). */
class DecoderOptionsTest {
    @Test fun parDefautLeDecodageResteLogiciel() {
        assertTrue(Vlc.decoderOptions(null).isEmpty())
        assertTrue(Vlc.decoderOptions("false").isEmpty())
    }

    @Test fun leMaterielSeulementSurDemande() {
        assertArrayEquals(arrayOf(":avcodec-hw=any"), Vlc.decoderOptions("true"))
    }
}
