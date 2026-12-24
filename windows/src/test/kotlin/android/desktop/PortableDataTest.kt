package android.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Version portable : la mémoire d'une copie installée est reprise, pas ses caches. */
class PortableDataTest {
    @Test fun repriseDeLaMemoireSansLesCaches() {
        val from = Files.createTempDirectory("installee").toFile()
        val to = Files.createTempDirectory("data").toFile()
        File(from, "shared_prefs").mkdirs(); File(from, "shared_prefs/library.json").writeText("bibliothèque")
        File(from, "databases").mkdirs(); File(from, "databases/history.db").writeText("historique")
        File(from, "cookies.json").writeText("{}")
        File(from, "cache").mkdirs(); File(from, "cache/image.bin").writeText("x")
        File(from, "jcef").mkdirs(); File(from, "jcef/profil").writeText("x")
        Paths.importFrom(from, to)
        assertEquals("bibliothèque", File(to, "shared_prefs/library.json").readText())
        assertEquals("historique", File(to, "databases/history.db").readText())
        assertEquals("{}", File(to, "cookies.json").readText())
        assertFalse(File(to, "cache").exists())
        assertFalse(File(to, "jcef").exists())
        // Copie, pas déplacement : la copie installée garde ses données.
        assertEquals("bibliothèque", File(from, "shared_prefs/library.json").readText())
    }
}
