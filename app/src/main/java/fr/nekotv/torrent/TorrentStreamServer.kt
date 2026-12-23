package fr.nekotv.torrent

import fi.iki.elonen.NanoHTTPD
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * Serveur HTTP local pour streamer séquentiellement les morceaux d'un torrent vers ExoPlayer.
 * Sert les fichiers depuis le répertoire de téléchargement du torrent en supportant les requêtes Range.
 */
class TorrentStreamServer(private val torrentSession: TorrentSession, port: Int = 0) : NanoHTTPD("127.0.0.1", port) {

    override fun serve(session: IHTTPSession): Response {
        val uri = session.uri
        // uri format: /0, /1, /2 ... pour fichier index 0, 1, 2
        val fileIndex = uri.trimStart('/').toIntOrNull() ?: return newFixedLengthResponse(
            Response.Status.BAD_REQUEST, "text/plain", "Invalid file index"
        )

        // Récupérer le fichier via la session
        val files = torrentSession.availableFiles.value
        val fileInfo = files.firstOrNull { it.index == fileIndex } ?: return newFixedLengthResponse(
            Response.Status.NOT_FOUND, "text/plain", "File index out of range"
        )

        // libtorrent stores multi-file torrents under <save path>/<torrent name>/...: keep the full path.
        val file = File(torrentSession.downloadDir, fileInfo.path)
        // Sparse storage creates the file lazily; wait for the header piece rather than answering text.
        val first = torrentSession.pieceFor(fileIndex, 0L)
        if (first != null) torrentSession.awaitPiece(first)
        if (!file.exists()) return newFixedLengthResponse(Response.Status.SERVICE_UNAVAILABLE, "text/plain", "Downloading...")
        return serveFile(session, file, fileIndex, fileInfo.size)
    }

    /** Reads only bytes whose torrent piece is downloaded; sparse holes are never served as zeros. */
    private inner class PieceAwareStream(file: File, private var position: Long, private val fileIndex: Int) : InputStream() {
        private val raf = java.io.RandomAccessFile(file, "r")
        private var readyUntil = -1L
        private fun ensure(): Boolean {
            if (position <= readyUntil) return true
            val piece = torrentSession.pieceFor(fileIndex, position) ?: return false
            if (!torrentSession.awaitPiece(piece)) return false
            // The rest of this piece is now available too.
            readyUntil = position + (torrentSession.bytesLeftInPiece(fileIndex, position) ?: 1L) - 1
            return true
        }
        override fun read(): Int { val b = ByteArray(1); return if (read(b, 0, 1) <= 0) -1 else b[0].toInt() and 0xff }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (!ensure()) throw IOException("Morceau du torrent indisponible")
            val allowed = minOf(len.toLong(), readyUntil - position + 1).toInt().coerceAtLeast(1)
            raf.seek(position)
            val n = raf.read(b, off, allowed)
            if (n > 0) position += n
            return n
        }
        override fun close() { raf.close() }
    }

    private fun serveFile(session: IHTTPSession, file: File, fileIndex: Int, declaredSize: Long): Response {
        val rangeHeader = session.headers["range"]
        val fileLen = if (declaredSize > 0) declaredSize else file.length()
        val mime = when (file.extension.lowercase()) { "mkv" -> "video/x-matroska"; "webm" -> "video/webm"; "avi" -> "video/x-msvideo"; "ts" -> "video/mp2t"; else -> "video/mp4" }

        if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
            val range = rangeHeader.substring(6).split("-")
            val start = range[0].toLongOrNull()
            val requestedEnd = range.getOrNull(1)?.takeIf(String::isNotEmpty)
            val end = requestedEnd?.toLongOrNull()?.coerceAtMost(fileLen - 1) ?: (fileLen - 1)
            if (range.size != 2 || start == null || start !in 0 until fileLen || end < start ||
                (requestedEnd != null && requestedEnd.toLongOrNull() == null)) {
                return newFixedLengthResponse(Response.Status.RANGE_NOT_SATISFIABLE, "text/plain", "").apply {
                    addHeader("Content-Range", "bytes */$fileLen")
                }
            }
            val contentLen = end - start + 1

            val response = newFixedLengthResponse(Response.Status.PARTIAL_CONTENT, mime, PieceAwareStream(file, start, fileIndex), contentLen)
            response.addHeader("Content-Range", "bytes $start-$end/$fileLen")
            response.addHeader("Accept-Ranges", "bytes")
            return response
        } else {
            val response = newFixedLengthResponse(Response.Status.OK, mime, PieceAwareStream(file, 0L, fileIndex), fileLen)
            response.addHeader("Accept-Ranges", "bytes")
            return response
        }
    }
}
