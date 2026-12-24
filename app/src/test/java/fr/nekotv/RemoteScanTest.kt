package fr.nekotv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Scan Wi-Fi de la télécommande : réponses lues, jeton jamais annoncé, voisins du /24. */
class RemoteScanTest {
    @Test fun uneReponseDonneLeNomEtLeType() {
        val device = RemoteLink.parseScanAnswer(RemoteLink.scanAnswer("Projecteur salon", "tv"), "192.168.1.20")
        assertEquals(LanDevice("Projecteur salon", "192.168.1.20", "tv"), device)
        assertEquals("pc", RemoteLink.parseScanAnswer(RemoteLink.scanAnswer("PC Linux", "pc"), "192.168.1.5")?.kind)
    }

    @Test fun lesReponsesEtrangeresSontIgnorees() {
        assertNull(RemoteLink.parseScanAnswer("TVSAMA!", "192.168.1.20"))
        assertNull(RemoteLink.parseScanAnswer("TVSAMA-HERE frigo Cuisine", "192.168.1.20"))
        assertNull(RemoteLink.parseScanAnswer("HTTP/1.1 200 OK", "192.168.1.20"))
    }

    @Test fun leNomEstNettoyeEtBorne() {
        val answer = RemoteLink.scanAnswer("Nom\u0000avec\ncontrôle " + "x".repeat(80), "screen")
        val device = RemoteLink.parseScanAnswer(answer, "10.0.0.2")!!
        assertFalse(device.name.any { it.isISOControl() })
        assertTrue(device.name.length <= 40)
        assertEquals("Un téléphone", RemoteLink.pairingName("  "))
    }

    @Test fun leJetonNePasseQuApresAutorisation() {
        assertEquals("abcdef0123456789", RemoteLink.pairingToken("TOKEN abcdef0123456789"))
        assertNull(RemoteLink.pairingToken("REFUSED"))
        assertNull(RemoteLink.pairingToken("BUSY"))
        assertNull(RemoteLink.pairingToken("TOKEN court"))
        // L'annonce du scan ne contient que le type et le nom.
        assertFalse(RemoteLink.scanAnswer("TV", "tv").contains("TOKEN"))
    }

    @Test fun lesVoisinsCouvrentLe24SaufSoiMeme() {
        val neighbours = RemoteLink.subnetNeighbours("192.168.1.37")
        assertEquals(253, neighbours.size)
        assertFalse("192.168.1.37" in neighbours)
        assertTrue("192.168.1.1" in neighbours && "192.168.1.254" in neighbours)
        assertTrue(RemoteLink.subnetNeighbours(null).isEmpty())
        assertTrue(RemoteLink.subnetNeighbours("fe80::1").isEmpty())
    }
}
