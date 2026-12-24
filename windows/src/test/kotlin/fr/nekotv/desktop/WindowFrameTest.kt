package fr.nekotv.desktop

import org.junit.Assert.assertEquals
import org.junit.Test

class WindowFrameTest {
    /** Windows attend les couleurs en 0x00BBGGRR. */
    @Test fun couleurAuFormatDeWindows() {
        assertEquals(0x00332211, WindowFrame.colorRef(0x112233))
        assertEquals(0x00141414, WindowFrame.colorRef(WindowFrame.BACKGROUND))
    }
}

class JcefPlatformTest {
    /** Session Wayland (Ubuntu) : Chromium reste en X11 pour rester caché dans la fenêtre de TvSama. */
    @Test fun chromiumEnX11SousLinux() {
        assertEquals(listOf("--ozone-platform=x11"), fr.nekotv.desktop.web.JcefWeb.platformArgs(windows = false))
        assertEquals(emptyList<String>(), fr.nekotv.desktop.web.JcefWeb.platformArgs(windows = true))
    }
}
