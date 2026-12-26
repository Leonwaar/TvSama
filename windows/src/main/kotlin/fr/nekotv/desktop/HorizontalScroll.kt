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

    /** Le cran de molette d'un clic de défilement horizontal, ou null pour tout autre évènement. */
    internal fun wheelFor(event: AWTEvent): MouseWheelEvent? {
        if (event !is MouseEvent || event is MouseWheelEvent || event.id != MouseEvent.MOUSE_PRESSED) return null
        val rotation = when (event.button) { LEFT -> -1; RIGHT -> 1; else -> return null }
        return MouseWheelEvent(event.component, MouseEvent.MOUSE_WHEEL, event.`when`, InputEvent.SHIFT_DOWN_MASK,
            event.x, event.y, event.xOnScreen, event.yOnScreen, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 1,
            rotation, rotation.toDouble())
    }

    /** Les autres moitiés du clic (relâchement, clic) disparaissent : ce n'était pas un bouton. */
    internal fun swallowed(event: AWTEvent): Boolean = event is MouseEvent && event !is MouseWheelEvent &&
        (event.button == LEFT || event.button == RIGHT) &&
        event.id in setOf(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED)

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
