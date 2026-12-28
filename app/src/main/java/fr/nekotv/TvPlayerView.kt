package fr.nekotv

import android.content.Context
import android.view.KeyEvent
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.media3.ui.DefaultTimeBar
import androidx.media3.ui.PlayerView

/** OK toggles play/pause at once (the controls appear to show the new state); a control reached with
 *  the arrows keeps its own OK. Directional keys reveal and focus the corresponding controls. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class TvPlayerView @JvmOverloads constructor(context: Context, attrs: android.util.AttributeSet? = null) : PlayerView(context, attrs) {
    private var consumedConfirmKey: Int? = null
    private var seekKey: Int? = null
    private var seekStartedAt = 0L

    init {
        // The player holds the focus whenever the controls are hidden. Android 8 and later then draw
        // the theme's focus highlight over all of a view without a focused look of its own, outside
        // touch mode: on a television or a projector, a white veil (the dark theme's 20 %) over the picture.
        if (android.os.Build.VERSION.SDK_INT >= 26) defaultFocusHighlightEnabled = false
        // Hiding the controls removes the focused button. Without a new owner every remote key is
        // lost until an arrow brings focus back, so the player takes it unless something else has it.
        findViewById<androidx.media3.ui.PlayerControlView>(androidx.media3.ui.R.id.exo_controller)?.apply {
            addVisibilityListener { if (it != View.VISIBLE) post { reclaimFocus() } }
            // A show requested while the hide animation runs can be dropped by Media3: OK paused the
            // video but the controls stayed hidden. Without animation they appear at once, every time.
            setAnimationEnabled(false)
        }
    }

    private fun reclaimFocus() {
        if (isAttachedToWindow && rootView.findFocus() == null) requestFocus()
        leaveTouchModeForKeys()
    }

    /**
     * After a touch or a mouse click Android is in touch mode, and the next OK / Space / arrow is
     * eaten only to leave it: pause then took two presses. With a keyboard or remote present the
     * player leaves touch mode itself, so the first press acts.
     */
    internal fun leaveTouchModeForKeys() {
        if (!isAttachedToWindow || !isInTouchMode || !hasKeyInput(resources.configuration, context.isTelevision())) return
        (rootView.findFocus() ?: this).requestFocusFromTouch()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val horizontal = event.keyCode in listOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT)
        val focus = findFocus()
        if (horizontal && (seekKey == event.keyCode || !isControllerFullyVisible || focus == null || focus === this || focus is DefaultTimeBar)) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                if (seekKey != event.keyCode) { seekKey = event.keyCode; seekStartedAt = event.eventTime }
                player?.let { active ->
                    val delta = seekIncrement(event.eventTime - seekStartedAt) * if (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                    active.seekTo((active.currentPosition + delta).coerceIn(0, active.duration.takeIf { it > 0 } ?: Long.MAX_VALUE))
                }
                showController()
                findViewById<View>(androidx.media3.ui.R.id.exo_progress)?.requestFocus()
            } else if (event.action == KeyEvent.ACTION_UP) seekKey = null
            return true
        }
        if (event.keyCode in listOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT) && !isControllerFullyVisible && event.action == KeyEvent.ACTION_DOWN) {
            showController()
            val target = if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP || event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN)
                androidx.media3.ui.R.id.exo_play_pause else androidx.media3.ui.R.id.exo_progress
            findViewById<View>(target)?.requestFocus()
            if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP || event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) return true
        }
        // Space is the keyboard's OK (PC, Waydroid, Bluetooth keyboards): same play/pause.
        if (!playerConfirmKey(event.keyCode)) return super.dispatchKeyEvent(event)
        // A fresh press is never swallowed, even if the previous release went elsewhere.
        if (consumedConfirmKey == event.keyCode && (event.action == KeyEvent.ACTION_UP || event.repeatCount > 0)) {
            if (event.action == KeyEvent.ACTION_UP) consumedConfirmKey = null
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            val focused = findFocus()
            val onControl = isControllerFullyVisible && focused != null && focused !== this && focused !is DefaultTimeBar &&
                focused.id != androidx.media3.ui.R.id.exo_play_pause
            if (!onControl) {
                // Remote OK is play/pause, like SmartTube and the stock TV players. A control the user
                // reached with the arrows (subtitles, settings, episodes) still receives its OK.
                consumedConfirmKey = event.keyCode
                if (focused is DefaultTimeBar) focused.onKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, event)
                togglePlayback()
                showController()
                findViewById<View>(androidx.media3.ui.R.id.exo_play_pause)?.requestFocus()
                return true
            }
        }
        // Native buttons keep their click handler and receive the complete key pair.
        return super.dispatchKeyEvent(event)
    }

    private fun togglePlayback() {
        val active = player ?: return
        when {
            active.playbackState == androidx.media3.common.Player.STATE_ENDED -> { active.seekTo(0); active.play() }
            active.playbackState == androidx.media3.common.Player.STATE_IDLE -> { active.prepare(); active.play() }
            active.playWhenReady -> active.pause()
            else -> active.play()
        }
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus) { consumedConfirmKey = null; seekKey = null }
    }
}

/** Gives the remote to the player once it is on screen. A request made while the view is being built
 *  is lost because it is not attached yet, and OK then does nothing until an arrow is pressed. */
@Composable
internal fun FocusOnOpen(view: View?) {
    LaunchedEffect(view) {
        if (view == null) return@LaunchedEffect
        repeat(30) {
            withFrameNanos { }
            // PlayerView hands focus to its first button (previous episode), where OK would not pause.
            val target = view.findViewById<View>(androidx.media3.ui.R.id.exo_play_pause) ?: view
            if (target.isFocused || (view.isAttachedToWindow && target.requestFocus())) {
                (view as? TvPlayerView)?.leaveTouchModeForKeys(); return@LaunchedEffect
            }
        }
    }
}

/** A keyboard (PC, Waydroid, Bluetooth) or a D-pad remote can send OK / Space / arrows. */
internal fun hasKeyInput(config: android.content.res.Configuration, television: Boolean): Boolean = television ||
    (config.keyboard == android.content.res.Configuration.KEYBOARD_QWERTY &&
        config.hardKeyboardHidden != android.content.res.Configuration.HARDKEYBOARDHIDDEN_YES) ||
    (config.navigation == android.content.res.Configuration.NAVIGATION_DPAD &&
        config.navigationHidden != android.content.res.Configuration.NAVIGATIONHIDDEN_YES)
