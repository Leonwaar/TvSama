package fr.nekotv.desktop.player

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class VlcMrlTest {
    @Test fun unFichierLocalDonneUneAdresseAbsolueQueLibVlcSaitOuvrir() {
        val file = File(System.getProperty("java.io.tmpdir"), "Matrix (1999) VF.mkv")
        val mrl = Vlc.mrl(file)
        // Trois barres obliques (autorité vide) : file:///C:/… ou file:///tmp/…, jamais file:/C:/…
        assertTrue(mrl.startsWith("file:///"), mrl)
        assertTrue("%20" in mrl && "(1999)" in mrl, mrl)
        assertEquals(file.absoluteFile, File(java.net.URI(mrl)))
    }
}
