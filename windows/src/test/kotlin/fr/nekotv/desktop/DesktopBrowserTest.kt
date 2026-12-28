package fr.nekotv.desktop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Lien de la signature : seulement des pages web, ouvertes sans l'environnement de l'AppImage. */
class DesktopBrowserTest {
    @Test fun seulesLesPagesWebSOuvrent() {
        assertTrue(DesktopBrowser.canOpen(fr.nekotv.AUTHOR_URL))
        assertFalse(DesktopBrowser.canOpen("file:///etc/passwd"))
        assertFalse(DesktopBrowser.canOpen("magnet:?xt=urn:btih:abc"))
        assertFalse(DesktopBrowser.canOpen(null))
    }

    @Test fun leNavigateurNHeritePasDesBibliothequesDeVlc() {
        val env = mutableMapOf("LD_LIBRARY_PATH" to "/tmp/.mount_TvSama/vlc:/tmp/.mount_TvSama/vlc/lib",
            "VLC_PLUGIN_PATH" to "/tmp/.mount_TvSama/vlc/plugins", "APPDIR" to "/tmp/.mount_TvSama",
            "APPIMAGE" to "/home/u/TvSama.AppImage", "PATH" to "/tmp/.mount_TvSama/usr/bin:/usr/local/bin:/usr/bin",
            "HOME" to "/home/u", "DISPLAY" to ":0")
        DesktopBrowser.cleanEnvironment(env)
        assertEquals(mapOf("PATH" to "/usr/local/bin:/usr/bin", "HOME" to "/home/u", "DISPLAY" to ":0"), env)
    }
}
