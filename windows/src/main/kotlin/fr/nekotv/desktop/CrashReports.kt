package fr.nekotv.desktop

import android.desktop.Paths
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Plantages du bureau : chaque erreur non rattrapée est écrite dans logs/ (%APPDATA%\TvSama\logs)
 * et dans le journal de Diagnostics, avant que StreamFlixApp ne ferme l'application comme sur Android.
 */
internal object CrashReports {
    private val stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")

    fun install() {
        Thread.setDefaultUncaughtExceptionHandler { thread, error -> write(thread, error) }
        // Erreurs de l'interface (fil AWT) : même traitement que les autres fils.
        System.setProperty("sun.awt.exception.handler", Handler::class.java.name)
        purge()
        PlaybackGuard.install()
    }

    fun write(thread: Thread, error: Throwable): File? = runCatching {
        val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()
        runCatching { fr.nekotv.crashLog("Plantage", "Fil ${thread.name} : ${error.message}", error) }
        File(Paths.dir("logs"), "crash-${LocalDateTime.now().format(stamp)}.txt").apply {
            writeText("TvSama ${fr.nekotv.BuildConfig.VERSION_NAME} · ${System.getProperty("os.name")} ${System.getProperty("os.version")}\n" +
                "Java ${System.getProperty("java.version")} · fil ${thread.name}\n\n$trace")
        }
    }.getOrNull().also { System.err.println("TvSama : erreur non rattrapée dans ${thread.name}"); error.printStackTrace() }

    /** Garde les 20 derniers rapports. */
    private fun purge() {
        Paths.dir("logs").listFiles { f -> f.name.startsWith("crash-") }.orEmpty()
            .sortedByDescending { it.name }.drop(20).forEach { it.delete() }
    }

    class Handler {
        fun handle(error: Throwable) { write(Thread.currentThread(), error) }
    }
}
