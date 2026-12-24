package fr.nekotv.desktop

import android.desktop.Paths
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Journal du bureau sur disque : logs/journal.txt (%APPDATA%\TvSama\logs, ~/.local/share/TvSama/logs).
 * Il reçoit le journal Diagnostics (sources, torrents, lecteur) et les messages android.util.Log,
 * pour qu'un problème survenu hier se lise encore aujourd'hui. Au-delà de 2 Mo, il passe en
 * journal.1.txt (un seul ancien gardé).
 */
internal object DesktopJournal {
    private const val LIMIT = 2L * 1024 * 1024
    private val stamp = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss.SSS")
    private val lock = Any()
    @Volatile private var file: File? = null

    fun install(dir: File = Paths.dir("logs")) {
        file = File(dir, "journal.txt")
        write("TvSama", "Lancement ${fr.nekotv.BuildConfig.VERSION_NAME} · ${System.getProperty("os.name")} ${System.getProperty("os.version")}")
        fr.nekotv.CrashLog.mirror = { tag, text -> write(tag, text) }
        android.util.Log.sink = android.util.Log.Sink { priority, tag, message ->
            if (priority >= android.util.Log.DEBUG) write(tag, message)
        }
    }

    fun write(tag: String, text: String) {
        val target = file ?: return
        val line = "${LocalDateTime.now().format(stamp)} [$tag] ${text.replace("\n", "\n    ")}\n"
        synchronized(lock) {
            runCatching {
                if (target.length() > LIMIT) target.renameTo(File(target.parentFile, "journal.1.txt").apply { delete() })
                target.appendText(line)
            }
        }
    }
}
