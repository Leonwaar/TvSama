package fr.nekotv

import android.content.Context
import android.content.SharedPreferences
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Collecte les erreurs et crashs survenus dans l'application afin de les afficher
 * dans une section "Diagnostics" des réglages. L'utilisateur peut ensuite copier
 * ou partager ce journal pour diagnostiquer les crashs et les sources qui ne
 * chargent pas.
 *
 * Les entrées sont conservées en mémoire (dernières 200) et survivent à la
 * fermeture de l'activité, mais pas au redémarrage du processus.
 */
object CrashLog {

    private val MAX_ENTRIES = 200
    private val entries = ConcurrentLinkedQueue<LogEntry>()
    private val counter = java.util.concurrent.atomic.AtomicLong(0)

    private val DATE_FORMAT = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault())

    /** Ajoute une entrée de journal (exception, erreur source, etc.). */
    fun log(tag: String, message: String, throwable: Throwable? = null) {
        val sw = StringWriter()
        val pw = PrintWriter(sw)
        pw.println(message)
        throwable?.printStackTrace(pw)
        entries.offer(LogEntry(counter.incrementAndGet(), DATE_FORMAT.format(Date()), tag, message, sw.toString()))
        while (entries.size > MAX_ENTRIES) entries.poll()
        // Bureau : copie dans logs/journal.txt (le journal en mémoire disparaît à la fermeture).
        mirror?.let { runCatching { it(tag, sw.toString().trimEnd()) } }
        // Mirrored to logcat for adb diagnostics; R8 strips Log.d from the projector release.
        if (BuildConfig.DEBUG) runCatching { android.util.Log.d("TvSamaJournal", "[$tag] $message") }
    }

    /** Copie de chaque entrée hors de la mémoire (bureau : fichier journal) ; null sur Android. */
    @Volatile var mirror: ((tag: String, text: String) -> Unit)? = null

    /** Retourne toutes les entrées, du plus récent au plus ancien. */
    fun snapshot(): List<LogEntry> = entries.toList().reversed()

    /** Vide le journal. */
    fun clear() { entries.clear() }

    /** Formate le journal en texte brut (prêt à être copié / partagé). */
    fun dump(): String {
        val sb = StringBuilder()
        sb.append("=== TvSama Crash & Source Log ===\n")
        sb.append("Généré le ${DATE_FORMAT.format(Date())}\n")
        sb.append("Nombre d'entrées : ${entries.size}\n\n")
        for (entry in snapshot()) {
            sb.append("--- ").append(entry.timestamp).append(" [").append(entry.tag).append("] ---\n")
            sb.append(entry.message).append("\n")
            if (entry.stackTrace.isNotBlank()) {
                sb.append(entry.stackTrace)
            }
            sb.append("\n\n")
        }
        return sb.toString()
    }

    data class LogEntry(
        val id: Long,
        val timestamp: String,
        val tag: String,
        val message: String,
        val stackTrace: String
    )
}

/** Raccourci pour logger une erreur depuis n'importe où. */
fun crashLog(tag: String, message: String, throwable: Throwable? = null) {
    CrashLog.log(tag, message, throwable)
}
