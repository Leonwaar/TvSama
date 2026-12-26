package fr.nekotv.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import fr.nekotv.WheelLazyRow
import kotlin.system.exitProcess

/**
 * Vraie fenêtre de bureau sous X11, dans un écran virtuel : `env -u WAYLAND_DISPLAY XDG_SESSION_TYPE=x11
 * xvfb-run java -Dawt.robot.screenshotMethod=x11 … HorizontalScrollSmokeKt` (sous une session Wayland,
 * sans cela, le Robot passe par le portail de bureau à distance du vrai bureau et attend son accord) :
 * une page de rangées et de vrais gestes envoyés au serveur X par java.awt.Robot (boutons X 6 et 7,
 * le défilement horizontal du pavé tactile). args[0] = "brut" pour se passer de [HorizontalScroll].
 * Attendu : 3 gestes à droite puis 1 à gauche déplacent la rangée de 2 crans, la molette verticale
 * au-dessus de la rangée fait défiler la page. Code de sortie 0 si c'est le cas.
 */
fun main(args: Array<String>) {
    if (args.firstOrNull() != "brut") HorizontalScroll.install()
    var rowOffset = 0
    var pageOffset = 0
    // Created before the window: a Robot created while Compose starts AWT can lock both up.
    val robot = java.awt.Robot().apply { autoDelay = 120 }
    Thread {
        Thread.sleep(3_000)
        robot.mouseMove(300, 120)
        // Boutons Java 4 et 5 du Robot = boutons X 6 et 7 : un geste horizontal du pavé tactile.
        repeat(3) { robot.mousePress(java.awt.event.InputEvent.getMaskForButton(5)); robot.mouseRelease(java.awt.event.InputEvent.getMaskForButton(5)) }
        Thread.sleep(1_000)
        robot.mousePress(java.awt.event.InputEvent.getMaskForButton(4)); robot.mouseRelease(java.awt.event.InputEvent.getMaskForButton(4))
        Thread.sleep(1_000)
        val afterGestures = rowOffset
        robot.mouseWheel(2)
        Thread.sleep(1_500)
        val ok = afterGestures > 0 && rowOffset == afterGestures && pageOffset > 0
        println("[essai] rangée après les gestes : $afterGestures, page après la molette : $pageOffset → ${if (ok) "OK" else "ÉCHEC"}")
        exitProcess(if (ok) 0 else 1)
    }.start()
    application {
        Window(onCloseRequest = ::exitApplication, state = rememberWindowState(position = WindowPosition(0.dp, 0.dp), size = DpSize(800.dp, 600.dp))) {
            val page = rememberLazyListState()
            val row = rememberLazyListState()
            LaunchedEffect(Unit) { snapshotFlow { row.firstVisibleItemIndex * 150 + row.firstVisibleItemScrollOffset }.collect { rowOffset = it } }
            LaunchedEffect(Unit) { snapshotFlow { page.firstVisibleItemIndex * 200 + page.firstVisibleItemScrollOffset }.collect { pageOffset = it } }
            LazyColumn(state = page) {
                items(8) { index ->
                    if (index == 0) WheelLazyRow(Modifier.height(200.dp), state = row) { items(30) { Box(Modifier.size(150.dp, 200.dp)) } }
                    else Box(Modifier.size(800.dp, 200.dp))
                }
            }
        }
    }
}
