package fr.nekotv.desktop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DesktopZoomTest {
    @Test
    fun uneTailleEnregistreeRevientAuPalierLePlusProche() {
        assertTrue(DesktopZoom.DEFAULT in DesktopZoom.levels)
        assertEquals(60, DesktopZoom.nearest(61))
        assertEquals(60, DesktopZoom.DEFAULT)
        assertEquals(50, DesktopZoom.nearest(10))
        assertEquals(125, DesktopZoom.nearest(400))
    }
}
