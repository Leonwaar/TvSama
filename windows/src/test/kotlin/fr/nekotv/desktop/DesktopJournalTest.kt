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
        val text = java.io.File(dir, "journal.txt").readText()
        assertTrue(text, text.contains("[Torrentio] Les pairs"))
        assertTrue(text, text.contains("[TvSamaTorrent] Metadata: files=3"))
        fr.nekotv.CrashLog.mirror = null; android.util.Log.sink = null
    }
}
