package fr.nekotv.desktop

import android.desktop.Paths
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Journal du bureau sur disque : logs/journal.txt (%APPDATA%\TvSama\logs, ~/.local/share/TvSama/logs).
 * Il reçoit le journal Diagnostics (sources, torrents, lecteur) et les messages android.util.Log,
 * pour qu'un problème survenu hier se lise encore aujourd'hui. Au-delà de 2 Mo, il passe en
 * journal.1.txt (un seul ancien gardé).
 *
 * Les lignes partent dans une file ; un seul fil d'arrière-plan les écrit par paquets, le fichier
 * restant ouvert. Avant, chaque ligne ouvrait, écrivait et refermait le fichier sur le fil qui
 * l'envoyait, souvent celui de l'interface : sous Windows, l'antivirus examine chacune de ces
 * écritures, et une recherche (des centaines de lignes) figeait l'interface et ralentissait le PC.
 */
internal object DesktopJournal {
    private const val LIMIT = 2L * 1024 * 1024
    /** Au-delà, les lignes en trop sont comptées puis oubliées : le journal ne doit jamais retenir l'app. */
    private const val QUEUE_LIMIT = 5_000
    private val stamp = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss.SSS")
    private val queue = LinkedBlockingQueue<String>()
    @Volatile private var file: File? = null
    @Volatile private var dropped = 0
    private var writer: Thread? = null
    /** La ligne qui a réveillé le fil d'écriture, toujours écrite la première. */
    private var held: String? = null

    fun install(dir: File = Paths.dir("logs")) {
        file = File(dir, "journal.txt")
        start()
        write("TvSama", "Lancement ${fr.nekotv.BuildConfig.VERSION_NAME} · ${System.getProperty("os.name")} ${System.getProperty("os.version")}")
        fr.nekotv.CrashLog.mirror = { tag, text -> write(tag, if (text.contains("\tat ")) android.util.Log.shorten(text).trimEnd() else text) }
        android.util.Log.sink = android.util.Log.Sink { priority, tag, message ->
            if (kept(priority, tag)) write(tag, message)
        }
        Runtime.getRuntime().addShutdownHook(Thread({ flush() }, "tvsama-journal-flush"))
    }

    /** Ajoute une ligne : ne fait qu'un dépôt en file, sans toucher au disque. */
    fun write(tag: String, text: String) {
        if (file == null) return
        if (queue.size >= QUEUE_LIMIT) { dropped++; return }
        queue.offer(line(LocalDateTime.now().format(stamp), tag, text))
    }

    /** android.util.Log lines worth keeping: one per resolved host name said nothing useful. */
    internal fun kept(priority: Int, tag: String?): Boolean =
        priority >= android.util.Log.DEBUG && (priority >= android.util.Log.WARN || tag != "DnsResolver")

    internal fun line(time: String, tag: String, text: String) = "$time [$tag] ${text.replace("\n", "\n    ")}\n"

    /** Écrit ce qui attend (fermeture de l'app, essais). */
    fun flush() { synchronized(this) { drain() } }

    private fun start() {
        if (writer != null) return
        writer = Thread({
            while (true) {
                try {
                    // Une ligne réveille le fil ; celles qui arrivent dans la seconde partent avec elle.
                    val first = queue.poll(30, TimeUnit.SECONDS) ?: continue
                    synchronized(this) { held = first }
                    Thread.sleep(1_000)
                    flush()
                } catch (_: InterruptedException) { return@Thread }
                catch (_: Throwable) { }
            }
        }, "tvsama-journal").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
    }

    private fun drain() {
        val target = file ?: return
        val first = held.also { held = null }
        if (first == null && queue.isEmpty() && dropped == 0) return
        val batch = StringBuilder(first.orEmpty())
        while (true) batch.append(queue.poll() ?: break)
        val lost = dropped.also { dropped = 0 }
        if (lost > 0) batch.append(line(LocalDateTime.now().format(stamp), "TvSama", "$lost ligne(s) de journal non écrites (trop d’un coup)"))
        runCatching {
            if (target.length() > LIMIT) target.renameTo(File(target.parentFile, "journal.1.txt").apply { delete() })
            java.io.FileOutputStream(target, true).use { it.write(batch.toString().toByteArray(Charsets.UTF_8)) }
        }
    }
}
