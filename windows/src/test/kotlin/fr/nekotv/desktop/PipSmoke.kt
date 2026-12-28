package fr.nekotv.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.delay

/**
 * Essai à la main de l'image dans l'image avec un vrai gestionnaire de fenêtres (Xvfb + openbox) :
 * la fenêtre part agrandie (ou en plein écran avec « full »), passe en image dans l'image, puis en
 * revient, et note à chaque étape ce que la fenêtre est vraiment. « old » rejoue l'ancienne façon
 * (état et taille donnés dans la même image).
 *
 *   java -cp … fr.nekotv.desktop.PipSmokeKt [old] [full]
 */
fun main(args: Array<String>) = application {
    val old = "old" in args
    val startFull = "full" in args
    val state = rememberWindowState(placement = WindowPlacement.Maximized, size = DpSize(1280.dp, 720.dp), position = WindowPosition(Alignment.Center))
    var pip by remember { mutableStateOf(false) }
    var before by remember { mutableStateOf<WindowPlacement?>(null) }
    Window(onCloseRequest = ::exitApplication, state = state, title = "PipSmoke", alwaysOnTop = pip) {
        Box(Modifier.fillMaxSize().background(Color(0xFF203040)))
        fun log(step: String) = println("$step : ${window.x},${window.y} ${window.width}×${window.height} état=${window.extendedState} " +
            "pleinÉcran=${window.graphicsConfiguration.device.fullScreenWindow === window} dessus=${window.isAlwaysOnTop} placement=${state.placement}")
        LaunchedEffect(pip) {
            if (old) {
                if (pip) {
                    before = state.placement
                    state.placement = WindowPlacement.Floating
                    val screen = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
                    state.size = DpSize(426.dp, 240.dp)
                    state.position = WindowPosition((screen.x + screen.width - 446).dp, (screen.y + screen.height - 260).dp)
                } else before?.let { state.placement = it; before = null }
            } else {
                if (pip) { before = state.placement; PipWindow.enter(window, state) }
                else before?.let { PipWindow.leave(window, state, it); before = null }
            }
        }
        LaunchedEffect(Unit) {
            delay(2_500); log("départ")
            if (startFull) { state.placement = WindowPlacement.Fullscreen; delay(1_500); log("plein écran") }
            pip = true; delay(2_500); log("image dans l'image")
            pip = false; delay(2_500); log("retour")
            exitApplication()
        }
    }
}
