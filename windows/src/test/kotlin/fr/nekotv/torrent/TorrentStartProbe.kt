package fr.nekotv.torrent

import kotlinx.coroutines.runBlocking
import kotlin.system.exitProcess

/**
 * Démarrage d'un torrent vu de l'intérieur, sans lecteur : la session de l'application, puis les
 * lectures d'un lecteur qui ouvre un MP4 dont l'index est à la fin (début, fin, puis début). Toutes
 * les 500 ms : débit, pairs, et l'état des morceaux attendus (terminés / demandés / en écriture).
 * args = magnet [index du fichier].
 */
fun main(args: Array<String>) {
    val magnet = args.firstOrNull() ?: "magnet:?xt=urn:btih:08ada5a7a6183aae1e09d831df6748d566095a10&dn=Sintel"
    fr.nekotv.desktop.NativeLibraries.install()
    val session = TorrentSession(android.desktop.DesktopRuntime.application(), 80)
    session.startSession()
    val started = System.currentTimeMillis()
    fun t() = "%5.1f".format((System.currentTimeMillis() - started) / 1000.0)
    val field = TorrentSession::class.java.getDeclaredField("torrentHandle").apply { isAccessible = true }
    val watching = Thread {
        while (true) {
            val th = field.get(session) as? org.libtorrent4j.TorrentHandle
            if (th != null) runCatching {
                val st = th.status()
                val queue = th.downloadQueue.filter { it.pieceIndex() < 12 || it.pieceIndex() > 975 }
                    .joinToString(" ") { "${it.pieceIndex()}:${it.finished()}/${it.requested()}/${it.writing()}" }
                val peers = th.peerInfo().sortedByDescending { it.downSpeed() }.take(6)
                    .joinToString(" ") { "${it.downSpeed() / 1024}k" }
                println("${t()} débit=${st.downloadRate() / 1024}k pairs=${st.numPeers()} | file $queue | pairs $peers")
            }
            Thread.sleep(500)
        }
    }.apply { isDaemon = true; start() }
    val url = runCatching { runBlocking { session.addTorrent(magnet, args.getOrNull(1)?.toIntOrNull() ?: -1) } }.getOrElse { println("${t()} échec $it"); null }
    println("${t()} adresse=$url")
    if (url == null) { session.stopSession(); exitProcess(2) }
    val file = session.servedFileIndex
    val size = session.availableFiles.value.first { it.index == file }.size
    fun read(offset: Long) {
        val piece = session.pieceFor(file, offset)!!
        val t0 = System.currentTimeMillis()
        val ok = session.awaitPiece(piece)
        println("${t()} lecture morceau $piece : ${System.currentTimeMillis() - t0} ms ok=$ok")
    }
    // Comme VLC sur Sintel : en-tête, 650 Ko lus d'avance, index à la fin (600 Ko), puis le début.
    for (offset in 0L until 650_000L step 131_072L) read(offset)
    for (offset in size - 600_000 until size step 131_072L) read(offset)
    read(size - 1)
    for (offset in 0L until 4_000_000L step 131_072L) read(offset)
    println("${t()} prêt à lire")
    session.stopSession()
    exitProcess(0)
}
