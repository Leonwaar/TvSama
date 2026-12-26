package fr.nekotv.desktop.player

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import org.jetbrains.skia.EncodedImageFormat
import kotlin.system.exitProcess

/**
 * L'écran du lecteur dessine bien l'image de libVLC : args = vidéo [fichier PNG]. La vidéo est lue
 * quelques secondes, puis l'écran du lecteur (commandes masquées) est rendu dans une image ; le centre
 * doit être coloré (mire de testsrc2), pas noir. Code de sortie 0 si c'est le cas.
 */
fun main(args: Array<String>) {
    val engine = VlcEngine(false)
    engine.setMedia(Vlc.mrl(java.io.File(args[0])), emptyList(), 0)
    engine.play(); engine.prepare()
    Thread.sleep(4_000)
    val controller = ControllerState().apply { visible = false }
    val scene = ImageComposeScene(960, 540, Density(1f)) {
        DesktopPlayerView(engine, controller, engine.currentPosition, engine.duration, playing = true, buffering = false,
            segments = emptyList(), subtitlesAvailable = false, onPrevious = null, onNext = null, phone = false)
    }
    var image = scene.render()
    repeat(5) { Thread.sleep(100); image = scene.render((it + 1) * 100_000_000L) }
    val bitmap = org.jetbrains.skia.Bitmap.makeFromImage(image)
    val samples = listOf(480 to 270, 300 to 200, 660 to 340).map { (x, y) -> bitmap.getColor(x, y) }
    val colored = samples.count { c -> ((c shr 16) and 0xFF) + ((c shr 8) and 0xFF) + (c and 0xFF) > 60 }
    args.getOrNull(1)?.let { java.io.File(it).writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes) }
    println("[essai] couleurs=${samples.map { Integer.toHexString(it) }} → ${if (colored >= 2) "OK" else "ÉCHEC"}")
    scene.close(); engine.release()
    exitProcess(if (colored >= 2) 0 else 1)
}
