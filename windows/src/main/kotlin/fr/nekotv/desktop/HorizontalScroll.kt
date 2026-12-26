package fr.nekotv.desktop

import java.awt.AWTEvent
import java.awt.EventQueue
import java.awt.Toolkit
import java.awt.event.InputEvent
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent

/**
 * Défilement horizontal du pavé tactile (et des molettes inclinables) sous Linux.
 *
 * Sous X11 (et XWayland, donc Ubuntu sous Wayland), Java ne fait pas de ces gestes des
 * mouvements de molette : les « boutons » X 6 et 7 lui arrivent comme des clics des boutons 4 et 5,
 * que Compose prend pour Précédent / Suivant ; une rangée ne défilait donc pas d'un geste
 * horizontal. Ils deviennent ici des crans de Maj + molette, que Compose lit comme un défilement
 * horizontal. Les boutons latéraux d'une souris (X 8 et 9, boutons Java 6 et 7) ne sont pas touchés.
 */
object HorizontalScroll {
    private const val LEFT = 4
    private const val RIGHT = 5

    /** Sens du cran (-1 gauche, 1 droite) pour l'appui d'un bouton de défilement horizontal, sinon null. */
    internal fun rotation(id: Int, button: Int): Int? =
        if (id != MouseEvent.MOUSE_PRESSED) null else when (button) { LEFT -> -1; RIGHT -> 1; else -> null }

    /** Les autres moitiés du clic (relâchement, clic) disparaissent : ce n'était pas un bouton. */
    internal fun swallowed(id: Int, button: Int): Boolean = (button == LEFT || button == RIGHT) &&
        id in setOf(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED)

    /** Le cran de Maj + molette qui remplace l'appui [event] : même composant, même position. */
    internal fun wheel(event: MouseEvent, rotation: Int): MouseWheelEvent =
        MouseWheelEvent(event.component, MouseEvent.MOUSE_WHEEL, event.`when`, InputEvent.SHIFT_DOWN_MASK,
            event.x, event.y, event.xOnScreen, event.yOnScreen, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 1,
            rotation, rotation.toDouble())

    internal fun wheelFor(event: AWTEvent): MouseWheelEvent? {
        if (event !is MouseEvent || event is MouseWheelEvent) return null
        return rotation(event.id, event.button)?.let { wheel(event, it) }
    }

    internal fun swallowed(event: AWTEvent): Boolean =
        event is MouseEvent && event !is MouseWheelEvent && swallowed(event.id, event.button)

    fun install() {
        if (Toolkit.getDefaultToolkit().javaClass.name != "sun.awt.X11.XToolkit") return
        Toolkit.getDefaultToolkit().systemEventQueue.push(object : EventQueue() {
            override fun dispatchEvent(event: AWTEvent) {
                wheelFor(event)?.let { super.dispatchEvent(it); return }
                if (swallowed(event)) return
                super.dispatchEvent(event)
            }
        })
    }
}
