package fr.nekotv.desktop

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.awt.Frame
import java.awt.GraphicsEnvironment

/**
 * Image dans l'image sur le bureau : la fenêtre devient une vignette 16:9, au premier plan, en bas
 * à droite de l'écran.
 *
 * Sous Linux (X11, et XWayland sous GNOME), quitter le plein écran ou l'état agrandi est une
 * demande que le gestionnaire de fenêtres traite à son rythme : une taille donnée dans la même
 * image est perdue, la fenêtre revient à sa taille d'avant. Chaque étape attend donc sa réponse,
 * et la taille est redonnée tant qu'elle n'est pas prise.
 */
internal object PipWindow {
    val SIZE = DpSize(426.dp, 240.dp)
    private const val MARGIN = 20

    suspend fun enter(window: Frame, state: WindowState) {
        state.placement = WindowPlacement.Floating
        settle { !window.fullScreen() }
        // Leaving full screen gives back the window as it was before it, maximised: out of that too.
        if (window.maximised()) {
            window.extendedState = Frame.NORMAL
            settle { !window.maximised() }
        }
        val screen = GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
        val width = SIZE.width.value.toInt(); val height = SIZE.height.value.toInt()
        val x = screen.x + screen.width - width - MARGIN; val y = screen.y + screen.height - height - MARGIN
        state.size = SIZE
        state.position = WindowPosition(x.dp, y.dp)
        // Given again until it holds: the size the window manager restores can arrive after ours.
        repeat(6) {
            delay(150)
            if (window.isPip(width, height)) return@repeat
            window.setBounds(x, y, width, height)
        }
        window.isAlwaysOnTop = true
        window.toFront()
    }

    suspend fun leave(window: Frame, state: WindowState, placement: WindowPlacement) {
        window.isAlwaysOnTop = false
        state.placement = placement
        if (placement != WindowPlacement.Floating) settle { window.enlarged() }
    }

    // What the window manager did, not what was asked of it.
    private fun Frame.maximised() = extendedState and Frame.MAXIMIZED_BOTH != 0
    private fun Frame.fullScreen() = graphicsConfiguration?.device?.fullScreenWindow === this
    private fun Frame.enlarged() = maximised() || fullScreen()

    private fun Frame.isPip(width: Int, height: Int) = !enlarged() &&
        kotlin.math.abs(this.width - width) <= width / 10 && kotlin.math.abs(this.height - height) <= height / 10

    /** Waits (2 s at most) for the window manager, then a moment for the size it sends with it. */
    private suspend fun settle(done: () -> Boolean) {
        withTimeoutOrNull(2_000) { while (!done()) delay(40) }
        delay(120)
    }
}
