package fr.nekotv.desktop

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WindowFullscreenTest {
    @Test fun quitterLePleinEcranDuLecteurGardeLeF11() {
        assertTrue("lecteur en plein écran", WindowFullscreen.full(player = true, f11 = false))
        assertTrue("sortie du plein écran du lecteur, F11 toujours actif", WindowFullscreen.full(player = false, f11 = true))
        assertFalse(WindowFullscreen.full(player = false, f11 = false))
    }
}
