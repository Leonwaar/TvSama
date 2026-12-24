package fr.nekotv.desktop

import android.desktop.Paths
import java.io.File

/**
 * Lecture interrompue par un plantage natif (libVLC, pilote) : Java ne peut pas l'attraper.
 * Un repère est posé pendant chaque lecture ; s'il est encore là au lancement suivant,
 * l'application est passée en lecture prudente (sans filtres audio) et le rapport de Java
 * (hs_err_pid*.log, écrit là où l'on a lancé l'exe) est copié dans logs/, l'original restant en place.
 */
internal object PlaybackGuard {
    private val dir: File get() = Paths.dir("logs")
    private val marker: File get() = File(dir, "lecture-en-cours")
    private val safeFlag: File get() = File(dir, "lecture-prudente")

    /** Lecture prudente : choisie après une lecture interrompue, gardée ensuite. */
    @Volatile var safe = false
        private set

    fun install(searchDirs: List<File?> = defaultSearchDirs()) {
        runCatching {
            if (marker.isFile) {
                marker.delete()
                safeFlag.writeText("Lecture interrompue par un plantage : filtres audio coupés.\n")
            }
            safe = safeFlag.isFile
            collectNativeReports(searchDirs)
            // Fermeture normale pendant une lecture : pas un plantage (un plantage natif ne
            // passe pas par ici).
            Runtime.getRuntime().addShutdownHook(Thread({ stopped() }, "tvsama-lecture-fin"))
        }
    }

    fun started() { runCatching { marker.writeText(System.currentTimeMillis().toString()) } }
    fun stopped() { runCatching { marker.delete() } }

    /** Rapports natifs de Java des 14 derniers jours, copiés dans logs/ (au plus 5, une fois chacun). */
    internal fun collectNativeReports(searchDirs: List<File?>, now: Long = System.currentTimeMillis()): List<File> =
        searchDirs.filterNotNull().distinct().flatMap { d -> d.listFiles { f -> f.isFile && f.name.matches(Regex("hs_err_pid\\d+\\.log")) }.orEmpty().toList() }
            .filter { now - it.lastModified() < 14L * 24 * 3600 * 1000 && it.parentFile.canonicalPath != dir.canonicalPath }
            .sortedByDescending { it.lastModified() }.take(5)
            .mapNotNull { f -> val target = File(dir, f.name)
                if (target.exists()) null else runCatching { f.copyTo(target); target.setLastModified(f.lastModified()); target }.getOrNull() }

    private fun defaultSearchDirs(): List<File?> {
        val home = System.getProperty("user.home")?.let(::File)
        return listOf(System.getProperty("user.dir")?.let(::File), System.getProperty("java.io.tmpdir")?.let(::File),
            home?.let { File(it, "Downloads") }, home?.let { File(it, "Desktop") },
            System.getProperty("tvsama.portable")?.let { File(it).parentFile })
    }
}
