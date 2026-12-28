package fr.nekotv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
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
                PlayerSourceStrip(sources, sources[0], "1080p") {}
            }
        }
        val image = scene.render()
        val png = image.encodeToData(EncodedImageFormat.PNG)!!.bytes
        File("build/player-sources.png").apply { parentFile.mkdirs(); writeBytes(png) }
        scene.close()
        assertTrue(png.size > 2000)
    }

    /** Les boutons du haut du lecteur (build/player-buttons.png) : Sources ouvert, minuterie en marche et son menu. */
    @Test fun rendLesBoutonsDuLecteur() {
        val sources = listOf(VideoSource("a", "https://a", "VF", "1080p", "Wiflix"), VideoSource("b", "https://b", "VF", "720p", "Coflix"))
        val choice = PlayerSourceChoice(sources, sources[0], "1080p", shown = true) {}
        val scene = ImageComposeScene(1400, 700, Density(2f)) {
            androidx.compose.runtime.CompositionLocalProvider(LocalPlayerSources provides choice) {
                Box(Modifier.fillMaxSize().background(Color(0xFF3A4A5A))) {
                    androidx.compose.foundation.layout.Row(Modifier.align(androidx.compose.ui.Alignment.TopEnd)
                        .padding(14.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                        IconAction(R.drawable.ic_back, "Retour", Modifier.height(48.dp), label = "Retour") {}
                        PlayerSourcesButton()
                        SleepTimerButton(42 * 60_000L, open = true, onOpen = {}, onSet = {})
                        IconAction(R.drawable.ic_fullscreen, "Plein écran", Modifier.size(48.dp)) {}
                    }
                }
            }
        }
        scene.render(); val image = scene.render(1_000_000_000L)
        val png = image.encodeToData(EncodedImageFormat.PNG)!!.bytes
        File("build/player-buttons.png").apply { parentFile.mkdirs(); writeBytes(png) }
        scene.close()
        assertTrue(png.size > 2000)
    }
}
