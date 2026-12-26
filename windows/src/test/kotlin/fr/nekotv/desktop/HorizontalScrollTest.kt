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
 * Sans écran (CI), Java refuse de créer un clic des boutons 4 et 5 : la règle est testée sur les
 * numéros de bouton, le cran produit sur un clic ordinaire.
 */
class HorizontalScrollTest {
    @Test fun unGesteHorizontalDevientUnCranDeMajMolette() {
        assertEquals(-1, HorizontalScroll.rotation(MouseEvent.MOUSE_PRESSED, 4))
        assertEquals(1, HorizontalScroll.rotation(MouseEvent.MOUSE_PRESSED, 5))
        val press = MouseEvent(object : Component() {}, MouseEvent.MOUSE_PRESSED, 0L, 0, 10, 20, 1, false, MouseEvent.BUTTON1)
        val wheel = HorizontalScroll.wheel(press, -1)
        assertEquals(-1, wheel.wheelRotation)
        assertTrue(wheel.modifiersEx and InputEvent.SHIFT_DOWN_MASK != 0)
        assertEquals(10 to 20, wheel.x to wheel.y)
        assertEquals(MouseEvent.MOUSE_WHEEL, wheel.id)
    }

    @Test fun leRelachementNeDonnePasDeSecondCranEtDisparait() {
        assertNull(HorizontalScroll.rotation(MouseEvent.MOUSE_RELEASED, 4))
        assertTrue(HorizontalScroll.swallowed(MouseEvent.MOUSE_RELEASED, 4))
        assertTrue(HorizontalScroll.swallowed(MouseEvent.MOUSE_CLICKED, 5))
    }

    @Test fun lesAutresBoutonsPassent() {
        assertNull(HorizontalScroll.rotation(MouseEvent.MOUSE_PRESSED, MouseEvent.BUTTON1))
        assertFalse(HorizontalScroll.swallowed(MouseEvent.MOUSE_PRESSED, MouseEvent.BUTTON1))
        assertFalse("bouton latéral Précédent d'une souris", HorizontalScroll.swallowed(MouseEvent.MOUSE_PRESSED, 6))
        val press = MouseEvent(object : Component() {}, MouseEvent.MOUSE_PRESSED, 0L, 0, 10, 20, 1, false, MouseEvent.BUTTON1)
        assertNull(HorizontalScroll.wheelFor(press))
        assertFalse(HorizontalScroll.swallowed(press))
    }
}
