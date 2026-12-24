package fr.nekotv.desktop

import android.desktop.Paths
import java.io.File

/**
 * Bibliothèques natives livrées dans des jars (libtorrent4j) : extraites une fois dans
 * %APPDATA%\TvSama\lib, comme Android le fait pour les .so de l'APK.
 */
internal object NativeLibraries {
    fun install() {
        if (!Paths.isWindows()) preloadCxxRuntime()
        if (System.getProperty("libtorrent4j.jni.path").isNullOrEmpty()) {
            val name = if (Paths.isWindows()) "libtorrent4j.dll" else "libtorrent4j.so"
            extract("lib/x86_64/$name", "torrent4j-2.1.0-39-$name")?.let { System.setProperty("libtorrent4j.jni.path", it.absolutePath) }
        }
    }

    /**
     * Sous Linux, Skiko (le rendu de l'interface) embarque sa propre copie de libstdc++ et en exporte
     * les symboles. Si elle passe avant celle du système, le libstdc++ que chargent les modules C++
     * de VLC (HLS, DASH) mélange les deux jeux de locales et plante sur le premier `ostream << nombre`
     * (directs coupés net). Chargé ici en premier et en portée globale, le libstdc++ du système
     * reste cohérent avec lui-même.
     */
    fun preloadCxxRuntime(): Boolean = runCatching {
        com.sun.jna.NativeLibrary.getInstance("libstdc++.so.6",
            mapOf(com.sun.jna.Library.OPTION_OPEN_FLAGS to (RTLD_LAZY or RTLD_GLOBAL)))
        true
    }.getOrDefault(false)

    private const val RTLD_LAZY = 0x1
    private const val RTLD_GLOBAL = 0x100

    private fun extract(resource: String, fileName: String): File? = runCatching {
        val target = File(Paths.dir("lib"), fileName)
        val stream = NativeLibraries::class.java.classLoader.getResourceAsStream(resource) ?: return null
        stream.use { input ->
            if (target.isFile && target.length() > 0) return target
            val partial = File(target.path + ".part")
            partial.outputStream().use { input.copyTo(it) }
            if (!partial.renameTo(target)) { partial.copyTo(target, overwrite = true); partial.delete() }
        }
        target
    }.getOrNull()
}
