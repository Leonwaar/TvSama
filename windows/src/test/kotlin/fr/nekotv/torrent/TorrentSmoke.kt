package fr.nekotv.torrent

import fr.nekotv.desktop.player.Vlc
import fr.nekotv.desktop.player.VlcEngine
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.system.exitProcess

/**
 * Torrent lu comme dans l'application : session libtorrent, serveur local, puis lecteur TvSama.
 * Arguments : un magnet (par défaut Sintel, film libre de la fondation Blender, CC BY), la durée
 * de lecture en ms, l'index du fichier (épisode d'un pack).
 */
fun main(args: Array<String>) {
    val magnet = args.firstOrNull() ?: "magnet:?xt=urn:btih:08ada5a7a6183aae1e09d831df6748d566095a10&dn=Sintel"
    fr.nekotv.desktop.NativeLibraries.install() // comme main() de l'application
    val context = android.desktop.DesktopRuntime.application()
    val session = TorrentSession(context, 80)
    session.startSession()
    val started = System.currentTimeMillis()
    val url = try {
        runBlocking { withTimeout(120_000) { session.addTorrent(magnet, args.getOrNull(2)?.toIntOrNull() ?: -1) } }
    } catch (e: Throwable) { println("[torrent] échec : $e"); e.printStackTrace(); null }
    println("[torrent] adresse=$url après ${(System.currentTimeMillis() - started) / 1000} s, état=${session.state.value}")
    if (url == null) { session.stopSession(); exitProcess(2) }
    val engine = VlcEngine(false)
    var frames = false
    var firstFrameAt: Long? = null
    engine.addListener(object : VlcEngine.Listener {
        override fun onFirstFrame() { frames = true; firstFrameAt = System.currentTimeMillis() }
        override fun onError(message: String) { println("[torrent] lecteur : $message") }
    })
    engine.setMedia(url, emptyList(), 0); engine.play(); engine.prepare()
    Thread.sleep(args.getOrNull(1)?.toLong() ?: 30_000)
    println("[torrent] première image après ${firstFrameAt?.let { (it - started) / 1000.0 }} s")
    println("[torrent] position=${engine.currentPosition} durée=${engine.duration} image=$frames débit=${session.downloadRate() / 1024} Kio/s")
    engine.release(); session.stopSession()
    exitProcess(if (frames && engine.currentPosition > 2_000) 0 else 1)
}
