package fr.nekotv.desktop

import android.desktop.Paths
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.unix.X11

/**
 * Barre de titre de la fenêtre aux couleurs de l'application, au lieu du bandeau blanc du thème
 * clair du système : Windows 11 la peint dans la couleur du fond (Windows 10 : mode sombre),
 * GNOME et les bureaux GTK prennent la variante sombre de leur thème.
 */
internal object WindowFrame {
    /** Fond de l'interface (Ui.kt, thème par défaut) : #141414. */
    const val BACKGROUND = 0x141414
    private const val TEXT = 0xE6E6E6

    fun apply(window: java.awt.Window) {
        runCatching { if (Paths.isWindows()) windows(window) else x11(window) }
    }

    /** COLORREF de Windows : 0x00BBGGRR. */
    internal fun colorRef(rgb: Int): Int = ((rgb and 0xFF) shl 16) or (rgb and 0xFF00) or ((rgb shr 16) and 0xFF)

    @Suppress("FunctionName")
    private interface Dwm : Library {
        fun DwmSetWindowAttribute(hwnd: Pointer, attribute: Int, value: Pointer, size: Int): Int
    }

    private fun windows(window: java.awt.Window) {
        val hwnd = Native.getWindowPointer(window) ?: return
        val dwm = Native.load("dwmapi", Dwm::class.java)
        fun set(attribute: Int, value: Int) = Memory(4).run { setInt(0, value); dwm.DwmSetWindowAttribute(hwnd, attribute, this, 4) }
        // DWMWA_USE_IMMERSIVE_DARK_MODE : 20 (Windows 10 20H1 et après), 19 avant.
        if (set(20, 1) != 0) set(19, 1)
        set(35, colorRef(BACKGROUND)) // DWMWA_CAPTION_COLOR (Windows 11)
        set(34, colorRef(BACKGROUND)) // DWMWA_BORDER_COLOR
        set(36, colorRef(TEXT)) // DWMWA_TEXT_COLOR
    }

    /** _GTK_THEME_VARIANT=dark : Mutter (GNOME), Metacity et les bureaux GTK l'appliquent au cadre. */
    private fun x11(window: java.awt.Window) {
        if (System.getenv("DISPLAY").isNullOrEmpty()) return
        val id = Native.getWindowID(window).takeIf { it != 0L } ?: return
        val x = X11.INSTANCE
        val display = x.XOpenDisplay(null) ?: return
        try {
            val value = "dark".toByteArray()
            val data = Memory(value.size.toLong()).apply { write(0, value, 0, value.size) }
            x.XChangeProperty(display, X11.Window(id), x.XInternAtom(display, "_GTK_THEME_VARIANT", false),
                x.XInternAtom(display, "UTF8_STRING", false), 8, X11.PropModeReplace, data, value.size)
            x.XFlush(display)
        } finally {
            x.XCloseDisplay(display)
        }
    }
}
