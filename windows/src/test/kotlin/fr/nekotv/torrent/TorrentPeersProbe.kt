package fr.nekotv.torrent

import org.libtorrent4j.AddTorrentParams
import org.libtorrent4j.ErrorCode
import org.libtorrent4j.SessionHandle
import org.libtorrent4j.SessionManager
import org.libtorrent4j.swig.byte_vector
import org.libtorrent4j.swig.error_code
import org.libtorrent4j.swig.libtorrent
import kotlin.system.exitProcess

/**
 * Temps pour trouver des pairs puis les métadonnées d'un magnet, avec les réglages de l'application
 * (TorrentSession.streamingSettings). Aucun contenu n'est téléchargé : tous les fichiers sont
 * marqués « ne pas télécharger » et l'essai s'arrête aux métadonnées. args = magnet… (plusieurs
 * magnets : essayés l'un après l'autre dans la même session, comme des lectures successives).
 */
fun main(args: Array<String>) {
    fr.nekotv.desktop.NativeLibraries.install()
    val dir = java.nio.file.Files.createTempDirectory("tvsama-probe").toFile()
    val manager = SessionManager()
    manager.start(org.libtorrent4j.SessionParams().apply { setPosixDiskIO() })
    val session = SessionHandle(manager.swig())
    session.applySettings(TorrentSession.streamingSettings(80))
    listOf("router.bittorrent.com", "dht.transmissionbt.com", "router.utorrent.com").forEach { session.addDhtNode(org.libtorrent4j.Pair(it, 6881)) }
    for (magnet in args) {
        val ec = error_code()
        val params = libtorrent.parse_magnet_uri(TorrentSession.withPublicTrackers(magnet), ec)
        params.setSave_path(dir.absolutePath)
        params.set_file_priorities(byte_vector().apply { repeat(5000) { add(0) } })
        val handle = session.addTorrent(AddTorrentParams(params), ErrorCode(ec))
        session.dhtAnnounce(handle.infoHash())
        val started = System.currentTimeMillis()
        var firstPeer = -1L
        var metadata = -1L
        var peak = 0
        while (System.currentTimeMillis() - started < 30_000) {
            val status = handle.status()
            val elapsed = System.currentTimeMillis() - started
            peak = maxOf(peak, status.numPeers())
            if (firstPeer < 0 && status.numPeers() > 0) firstPeer = elapsed
            if (status.hasMetadata()) { metadata = elapsed; break }
            Thread.sleep(250)
        }
        val status = handle.status()
        handle.torrentFile()?.let { info ->
            val files = info.files()
            println("[sonde] morceaux de ${info.pieceLength() / 1024} Ko × ${info.numPieces()} ; fichiers : " +
                (0 until files.numFiles()).joinToString { "${it}=${files.fileName(it)} (${files.fileSize(it) shr 20} Mo)" })
        }
        println("[sonde] ${magnet.substringAfter("btih:").take(12)} : premier pair ${if (firstPeer < 0) "aucun" else "${firstPeer / 1000.0} s"}, " +
            "métadonnées ${if (metadata < 0) "non" else "${metadata / 1000.0} s"}, pairs max $peak, sources ${status.numSeeds()}, " +
            "DHT ${manager.dhtNodes()} nœuds, téléchargé ${status.totalPayloadDownload()} octets de contenu")
        session.removeTorrent(handle)
    }
    manager.stop(); dir.deleteRecursively()
    exitProcess(0)
}
