package fr.nekotv

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class PlayerIconsTest {
    @Test fun everyMedia3DrawableRedefinedByStreamflixIsPinnedByTheApp() {
        // Release builds showed black play/pause icons and no settings button; debug builds did not.
        val media3 = androidx.media3.ui.R.drawable::class.java.fields.map { it.name }.toSet()
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "streamflix/app/src/main/res").isDirectory }
        val redefined = File(root, "streamflix/app/src/main/res").listFiles().orEmpty().filter { it.name.startsWith("drawable") }
            .flatMap { it.listFiles().orEmpty().toList() }.map { it.nameWithoutExtension }.filter { it in media3 && it.startsWith("exo_") }.toSet()
        val pinned = Regex("name=\"(exo_[a-z_]+)\"").findAll(File(root, "app/src/main/res/values/player_icons.xml").readText())
            .map { it.groupValues[1] }.toSet()
        assertEquals(emptySet<String>(), redefined - pinned)
        assertEquals(5, pinned.size)
    }
}
