package fr.nekotv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Rendu du bandeau des sources du lecteur (build/player-sources.png), une carte par source. */
class PlayerSourceStripRenderTest {
    @Test fun rendDesCartesUniques() {
        val sources = listOf(
            VideoSource("a", "https://a", "VF", "1080p", "Wiflix", latencyMs = 140),
            VideoSource("b", "https://b", "VOSTFR", "720p", "FrenchAnime", latencyMs = 320),
            VideoSource("c", "magnet:?xt=urn:btih:c", "VF", "2160p", "Torrentio", mimeType = "application/x-bittorrent", seeders = 58),
            VideoSource("d", "https://d", "VF", "1080p", "Coflix"),
        )
        val scene = ImageComposeScene(1600, 140, Density(2f)) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                PlayerSourceStrip(sources, sources[0], "1080p", onFocusInside = {}) {}
            }
        }
        val image = scene.render()
        val png = image.encodeToData(EncodedImageFormat.PNG)!!.bytes
        File("build/player-sources.png").apply { parentFile.mkdirs(); writeBytes(png) }
        scene.close()
        assertTrue(png.size > 2000)
    }
}
