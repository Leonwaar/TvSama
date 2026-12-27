package fr.nekotv.desktop.player

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.delay
import java.lang.management.ManagementFactory
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * Charge du lecteur dans une vraie fenêtre : args = vidéo [secondes] [masquées]. La vidéo tourne,
 * l'écran du lecteur l'affiche (commandes visibles, sauf « masquées »), et l'essai donne le temps
 * processeur du processus (décodage compris) et le nombre d'images affichées par seconde.
 */
fun main(args: Array<String>) {
    val seconds = args.getOrNull(1)?.toIntOrNull() ?: 8
    val engine = VlcEngine(false)
    engine.setMedia(Vlc.mrl(java.io.File(args[0])), emptyList(), 0)
    engine.play(); engine.prepare()
    val controller = ControllerState().apply { visible = args.getOrNull(2) != "masquées"; showTimeoutMs = 0 }
    val os = ManagementFactory.getOperatingSystemMXBean() as com.sun.management.OperatingSystemMXBean
    thread(isDaemon = true) {
        Thread.sleep(2_500)
        val cpu0 = os.processCpuTime; val frames0 = engine.frameVersion.longValue; val t0 = System.nanoTime()
        Thread.sleep(seconds * 1_000L)
        val cpu = (os.processCpuTime - cpu0) / 1e6; val wall = (System.nanoTime() - t0) / 1e6
        val frames = engine.frameVersion.longValue - frames0
        println("[charge] processeur ${"%.0f".format(cpu / wall * 100)} % d'un cœur · ${"%.1f".format(frames * 1000 / wall)} images/s affichées")
        engine.release(); engine.awaitReleased(3_000)
        exitProcess(0)
    }
    application {
        Window(onCloseRequest = ::exitApplication, state = rememberWindowState(width = 1280.dp, height = 720.dp)) {
            var position by remember { mutableLongStateOf(0L) }
            LaunchedEffect(Unit) { while (true) { position = PlayerTicks.displayed(engine.currentPosition, position, controller.isFullyVisible); delay(250) } }
            DesktopPlayerView(engine, controller, position, engine.duration, playing = true, buffering = false,
                segments = emptyList(), subtitlesAvailable = true, onPrevious = {}, onNext = {}, phone = false)
        }
    }
}
