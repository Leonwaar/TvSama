package fr.nekotv.desktop

/**
 * Pages web ouvertes dans le navigateur du système (un Intent ACTION_VIEW http(s) sur Android).
 * Sous Linux, le navigateur ne doit pas hériter des bibliothèques de VLC que le lanceur de
 * l'AppImage ajoute à LD_LIBRARY_PATH : un navigateur chargé avec elles peut refuser de démarrer.
 */
internal object DesktopBrowser {
    fun canOpen(url: String?): Boolean = url != null && (url.startsWith("https://") || url.startsWith("http://"))

    fun open(url: String): Boolean {
        if (!canOpen(url)) return false
        return runCatching {
            if (android.desktop.Paths.isWindows()) {
                java.awt.Desktop.getDesktop().browse(java.net.URI(url))
            } else {
                val opener = if (System.getProperty("os.name").lowercase().contains("mac")) "open" else "xdg-open"
                ProcessBuilder(opener, url).apply { cleanEnvironment(environment()) }
                    .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
            }
            true
        }.getOrElse {
            android.util.Log.w("TvSama", "Page web impossible à ouvrir : ${it.message}")
            false
        }
    }

    /** Sans les chemins propres à TvSama (VLC, Java fourni) : le navigateur garde ceux du système. */
    internal fun cleanEnvironment(env: MutableMap<String, String>) {
        for (key in listOf("LD_LIBRARY_PATH", "VLC_PLUGIN_PATH", "LD_PRELOAD")) env.remove(key)
        env["APPDIR"]?.let { appDir -> env.remove("APPDIR"); env.remove("APPIMAGE"); env.remove("ARGV0"); env["PATH"]?.let { path ->
            env["PATH"] = path.split(':').filterNot { it.startsWith(appDir) }.joinToString(":")
        } }
    }
}
