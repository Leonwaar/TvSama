package fr.nekotv.desktop

import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** Le journal Diagnostics et android.util.Log arrivent dans logs/journal.txt. */
class DesktopJournalTest {
    @Test fun journalSurDisque() {
        val dir = Files.createTempDirectory("logs").toFile()
        DesktopJournal.install(dir)
        fr.nekotv.CrashLog.log("Torrentio", "Les pairs n’ont pas envoyé le début de la vidéo")
        android.util.Log.d("TvSamaTorrent", "Metadata: files=3 peers=12")
        val journal = java.io.File(dir, "journal.txt")
        assertTrue("rien n'est écrit sur le fil qui journalise", !journal.exists() || !journal.readText().contains("Metadata"))
        DesktopJournal.flush()
        val text = journal.readText()
        assertTrue(text, text.contains("[Torrentio] Les pairs"))
        assertTrue(text, text.contains("[TvSamaTorrent] Metadata: files=3"))
        fr.nekotv.CrashLog.mirror = null; android.util.Log.sink = null
    }
}
