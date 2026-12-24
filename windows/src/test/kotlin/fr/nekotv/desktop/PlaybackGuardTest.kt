package fr.nekotv.desktop

import android.desktop.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Lecture interrompue par un plantage natif : rapport rangé dans logs/, lecture prudente ensuite. */
class PlaybackGuardTest {
    @Test fun lesRapportsNatifsRecentsSontCopiesDansLogs() {
        File(Paths.dir("logs"), "hs_err_pid4242.log").delete()
        val launch = Files.createTempDirectory("lancement").toFile()
        val recent = File(launch, "hs_err_pid4242.log").apply { writeText("rapport") }
        val old = File(launch, "hs_err_pid17.log").apply { writeText("ancien"); setLastModified(System.currentTimeMillis() - 30L * 24 * 3600 * 1000) }
        File(launch, "autre.log").writeText("x")
        val moved = PlaybackGuard.collectNativeReports(listOf(launch, null))
        assertEquals(listOf("hs_err_pid4242.log"), moved.map { it.name })
        assertTrue(File(Paths.dir("logs"), "hs_err_pid4242.log").isFile)
        assertTrue(recent.exists()) // l'original reste où l'utilisateur l'a
        assertTrue(old.exists())
        // Déjà copié : pas une seconde fois.
        assertTrue(PlaybackGuard.collectNativeReports(listOf(launch)).isEmpty())
    }

    @Test fun uneLectureInterrompuePasseEnLecturePrudente() {
        val logs = Paths.dir("logs")
        File(logs, "lecture-prudente").delete()
        PlaybackGuard.started()
        assertTrue(File(logs, "lecture-en-cours").isFile)
        PlaybackGuard.install(emptyList())
        assertTrue(PlaybackGuard.safe)
        assertFalse(File(logs, "lecture-en-cours").isFile)
        File(logs, "lecture-prudente").delete()
    }
}
