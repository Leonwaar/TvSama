package fr.nekotv.desktop

import android.desktop.Paths
import java.io.File

/**
 * Bibliothèques natives livrées dans des jars (libtorrent4j) : extraites une fois dans
 * %APPDATA%\TvSama\lib, comme Android le fait pour les .so de l'APK.
 */
internal object NativeLibraries {
    fun install() {
        if (System.getProperty("libtorrent4j.jni.path").isNullOrEmpty()) {
            val name = if (Paths.isWindows()) "libtorrent4j.dll" else "libtorrent4j.so"
            extract("lib/x86_64/$name", "torrent4j-2.1.0-39-$name")?.let { System.setProperty("libtorrent4j.jni.path", it.absolutePath) }
        }
    }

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
