package fr.nekotv.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Component
import java.awt.event.InputEvent
import java.awt.event.MouseEvent

/**
 * Pavé tactile sous Linux : les clics des boutons 4 et 5 (défilement horizontal pour X11) deviennent
 * des crans de Maj + molette ; un clic ordinaire et les boutons latéraux d'une souris ne changent pas.
 */
class HorizontalScrollTest {
    private val component = object : Component() {}
    private fun mouse(id: Int, button: Int) = MouseEvent(component, id, 0L, 0, 10, 20, 1, false, button)

    @Test fun unGesteHorizontalDevientUnCranDeMajMolette() {
        val left = HorizontalScroll.wheelFor(mouse(MouseEvent.MOUSE_PRESSED, 4))!!
        assertEquals(-1, left.wheelRotation)
        assertTrue(left.modifiersEx and InputEvent.SHIFT_DOWN_MASK != 0)
        assertEquals(10 to 20, left.x to left.y)
        assertEquals(1, HorizontalScroll.wheelFor(mouse(MouseEvent.MOUSE_PRESSED, 5))!!.wheelRotation)
    }

    @Test fun leRelachementNeDonnePasDeSecondCranEtDisparait() {
        assertNull(HorizontalScroll.wheelFor(mouse(MouseEvent.MOUSE_RELEASED, 4)))
        assertTrue(HorizontalScroll.swallowed(mouse(MouseEvent.MOUSE_RELEASED, 4)))
        assertTrue(HorizontalScroll.swallowed(mouse(MouseEvent.MOUSE_CLICKED, 5)))
    }

    @Test fun lesAutresBoutonsPassent() {
        assertNull(HorizontalScroll.wheelFor(mouse(MouseEvent.MOUSE_PRESSED, MouseEvent.BUTTON1)))
        assertFalse(HorizontalScroll.swallowed(mouse(MouseEvent.MOUSE_PRESSED, MouseEvent.BUTTON1)))
        assertFalse("bouton latéral Précédent d'une souris", HorizontalScroll.swallowed(mouse(MouseEvent.MOUSE_PRESSED, 6)))
    }
}
