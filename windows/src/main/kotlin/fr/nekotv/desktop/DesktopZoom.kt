package fr.nekotv.desktop

import android.desktop.DesktopRuntime
import android.desktop.Prefs
import androidx.compose.runtime.mutableIntStateOf
import kotlin.math.abs

/**
 * Taille de l'interface sur le PC. À 100 %, la fenêtre est vue comme l'écran de la télévision
 * (960 × 540 dp) ; on s'assoit plus près d'un écran d'ordinateur, d'où 60 % par défaut : la
 * même interface sur 1600 × 900 dp, soit 8 affiches par ligne. Ctrl + / Ctrl − / Ctrl 0, ou
 * Ctrl + molette.
 */
object DesktopZoom {
    val levels = listOf(50, 60, 67, 75, 80, 90, 100, 110, 125)
    const val DEFAULT = 60
    private const val KEY = "ui_scale"
    private val prefs get() = Prefs.get("tvsama_desktop")

    val percent = mutableIntStateOf(nearest(runCatching { prefs.getInt(KEY, DEFAULT) }.getOrDefault(DEFAULT)))
    val scale: Float get() = percent.intValue / 100f

    internal fun nearest(value: Int) = levels.minBy { abs(it - value) }

    fun step(delta: Int) {
        val index = levels.indexOf(percent.intValue).coerceAtLeast(0)
        set(levels[(index + delta).coerceIn(levels.indices)])
    }

    fun reset() = set(DEFAULT)

    private fun set(value: Int) {
        if (value != percent.intValue) {
            percent.intValue = value
            prefs.edit().putInt(KEY, value).apply()
        }
        DesktopRuntime.toast("Taille de l’interface : $value %", false)
    }

    /** Ctrl + / Ctrl − / Ctrl 0 (touches AWT, vues avant l'activité) : changer la taille. */
    fun handle(event: java.awt.event.KeyEvent): Boolean {
        if (!event.isControlDown || event.isAltDown) return false
        val action: (() -> Unit)? = when (event.keyCode) {
            java.awt.event.KeyEvent.VK_EQUALS, java.awt.event.KeyEvent.VK_PLUS, java.awt.event.KeyEvent.VK_ADD -> { { step(+1) } }
            java.awt.event.KeyEvent.VK_MINUS, java.awt.event.KeyEvent.VK_SUBTRACT -> { { step(-1) } }
            java.awt.event.KeyEvent.VK_0, java.awt.event.KeyEvent.VK_NUMPAD0 -> { { reset() } }
            else -> null
        }
        // Les caractères tapés (KEY_TYPED) n'ont pas de code : on les laisse passer.
        if (action == null) return false
        if (event.id == java.awt.event.KeyEvent.KEY_PRESSED) action()
        return true
    }
}
