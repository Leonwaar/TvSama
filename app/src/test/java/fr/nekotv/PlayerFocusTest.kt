package fr.nekotv

import android.app.Application
import android.view.View
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.activity.compose.setContent
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class PlayerFocusTest {
    @get:Rule val compose = createAndroidComposeRule<PlaybackTestActivity>()

    @Test fun `the player holds the remote focus as soon as it opens`() {
        var opened by mutableStateOf(false)
        var player by mutableStateOf<View?>(null)
        compose.runOnUiThread { compose.activity.setContent {
            if (!opened) Action("Regarder") { opened = true }
            else {
                FocusOnOpen(player)
                AndroidView({ context -> View(context).apply { isFocusable = true } },
                    Modifier.size(100.dp), update = { player = it })
            }
        } }
        compose.waitForIdle()
        compose.runOnIdle { opened = true }
        compose.waitForIdle()
        assertTrue("OK must reach the player without pressing an arrow first", player!!.hasFocus())
    }

    @Test fun `the player keeps the remote when its controls fade out`() {
        lateinit var view: TvPlayerView
        compose.runOnUiThread {
            view = android.view.LayoutInflater.from(compose.activity).inflate(R.layout.tvsama_player_view, null) as TvPlayerView
            view.isFocusable = true
            compose.activity.setContentView(view)
        }
        compose.waitForIdle()
        val controls = view.findViewById<androidx.media3.ui.PlayerControlView>(androidx.media3.ui.R.id.exo_controller)
        compose.runOnUiThread {
            controls.setAnimationEnabled(false)
            controls.show()
        }
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        compose.runOnUiThread {
            view.findViewById<View>(androidx.media3.ui.R.id.exo_play_pause).requestFocus()
            controls.hideImmediately()
        }
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        assertTrue("controls must be hidden", !controls.isVisible)
        assertTrue("OK must still reach the player", view.hasFocus())
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class PlayerKeyRouteTest {
    @Test fun onlyTheConfirmKeysAreRoutedAndDescendantsAreRecognised() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val parent = android.widget.FrameLayout(context)
        val child = View(context).also { parent.addView(android.widget.FrameLayout(context).apply { addView(it) }) }
        assertTrue(child.isInside(parent))
        assertTrue(!View(context).isInside(parent))
        assertTrue(!(null as View?).isInside(parent))
        assertTrue(playerConfirmKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER))
        assertTrue("Espace = OK au clavier", playerConfirmKey(android.view.KeyEvent.KEYCODE_SPACE))
        val phone = android.content.res.Configuration().apply { keyboard = android.content.res.Configuration.KEYBOARD_NOKEYS; navigation = android.content.res.Configuration.NAVIGATION_NONAV }
        val pc = android.content.res.Configuration().apply { keyboard = android.content.res.Configuration.KEYBOARD_QWERTY; hardKeyboardHidden = android.content.res.Configuration.HARDKEYBOARDHIDDEN_NO; navigation = android.content.res.Configuration.NAVIGATION_DPAD }
        assertTrue("téléphone tactile : on garde le mode tactile", !hasKeyInput(phone, false))
        assertTrue("PC / Waydroid avec clavier", hasKeyInput(pc, false))
        assertTrue("TV", hasKeyInput(phone, true))
        assertTrue(!playerConfirmKey(android.view.KeyEvent.KEYCODE_DPAD_LEFT))
        assertTrue(playerArrowKey(android.view.KeyEvent.KEYCODE_DPAD_DOWN))
        assertTrue(!playerArrowKey(android.view.KeyEvent.KEYCODE_BACK))
        // Controls hidden: the first OK pauses even when "Épisode suivant" holds the focus.
        assertTrue(confirmGoesToPlayer(controlsShown = false, focusInPlayer = false, composeFocus = true, countdownShown = false))
        // The 6 s countdown keeps OK for "Ne pas passer".
        assertTrue(!confirmGoesToPlayer(controlsShown = false, focusInPlayer = false, composeFocus = true, countdownShown = true))
        // Controls shown: a focused Compose button (Retour…) keeps its OK.
        assertTrue(!confirmGoesToPlayer(controlsShown = true, focusInPlayer = false, composeFocus = true, countdownShown = false))
        // Focus in the player but controls hidden: routed too, so Compose cannot swallow it.
        assertTrue(confirmGoesToPlayer(controlsShown = false, focusInPlayer = true, composeFocus = false, countdownShown = false))
        // Controls shown with focus on a player button: the button gets its OK normally.
        assertTrue(!confirmGoesToPlayer(controlsShown = true, focusInPlayer = true, composeFocus = false, countdownShown = false))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class PlayerControlsAppearTest {
    @get:Rule val compose = createAndroidComposeRule<PlaybackTestActivity>()

    @Test fun controlsAreShownWithoutAnimation() {
        compose.runOnUiThread {
            val view = android.view.LayoutInflater.from(compose.activity).inflate(R.layout.tvsama_player_view, null) as TvPlayerView
            val controls = view.findViewById<androidx.media3.ui.PlayerControlView>(androidx.media3.ui.R.id.exo_controller)
            assertTrue("animation de Media3 désactivée", !controls.isAnimationEnabled)
        }
    }
}
