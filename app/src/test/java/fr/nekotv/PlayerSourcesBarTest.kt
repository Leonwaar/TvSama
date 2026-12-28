package fr.nekotv

import android.app.Application
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Le bouton « Sources » du lecteur : il ouvre et referme le bandeau des sources au-dessus de
 * l'image (pas de panneau sur le côté), qui n'est pas affiché sans lui.
 */
@RunWith(RobolectricTestRunner::class)
// A television's width: every card of the strip on screen.
@Config(sdk = [28], application = Application::class, qualifiers = "w1280dp-h720dp")
class PlayerSourcesBarTest {
    @get:Rule val compose = createAndroidComposeRule<PlaybackTestActivity>()

    private val sources = listOf(
        VideoSource("Serveur A", "https://a.example/master.m3u8", "VF", "720p", "Coflix"),
        VideoSource("Serveur B", "https://b.example/master.m3u8", "VF", "1080p", "WarFlix"),
        VideoSource("Serveur C", "https://c.example/master.m3u8", "VOSTFR", "1080p", "Movix"),
    )

    /** The page around the player, as MainActivity builds it: the strip, then the player's button. */
    private fun show(current: VideoSource, chosen: (VideoSource) -> Unit, list: List<VideoSource> = sources): () -> Boolean {
        var open by mutableStateOf(false)
        compose.runOnUiThread { compose.activity.setContent {
            val choice = PlayerSourceChoice(list, current, "1080p", shown = open, show = { open = it }) { chosen(it) }
            Column(Modifier.fillMaxSize()) {
                PlayerSourcesBar(choice)
                CompositionLocalProvider(LocalPlayerSources provides choice) { PlayerSourcesButton() }
            }
        } }
        compose.waitForIdle()
        return { open }
    }

    @Test fun `le bandeau n'est pas affiche tant que Sources ne l'ouvre pas`() {
        val open = show(sources[1], {})
        compose.onNodeWithText("Movix", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Sources").performClick()
        compose.waitForIdle()
        assertTrue(open())
        // Sur la source qui joue : un appui sur une flèche suffit pour en changer.
        compose.onNodeWithText("WarFlix", substring = true).assertIsFocused()
        compose.onNodeWithText("Movix", substring = true).assertExists()
        compose.onNodeWithText("trouvées", substring = true).assertDoesNotExist()
    }

    @Test fun `OK sur une autre source en change et referme le bandeau`() {
        var chosen: VideoSource? = null
        val open = show(sources[1], { chosen = it })
        compose.onNodeWithText("Sources").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Movix", substring = true).performClick()
        compose.waitForIdle()
        assertEquals(sources[2], chosen)
        assertFalse(open())
        compose.onNodeWithText("Movix", substring = true).assertDoesNotExist()
    }

    @Test fun `Sources une seconde fois, ou la source en cours, referme sans rien changer`() {
        var chosen: VideoSource? = null
        val open = show(sources[0], { chosen = it })
        compose.onNodeWithText("Sources").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Masquer les sources").performClick()
        compose.waitForIdle()
        assertFalse(open())
        compose.onNodeWithText("Sources").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Coflix", substring = true).performClick()
        compose.waitForIdle()
        assertFalse(open())
        assertNull("Aucun changement de source", chosen)
    }

    @Test fun `une seule source, pas de bouton`() {
        show(sources[0], {}, list = sources.take(1))
        compose.onNodeWithContentDescription("Sources", substring = true).assertDoesNotExist()
    }
}
