package fr.nekotv.desktop.player

import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpRoute
import fi.iki.elonen.NanoHTTPD
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Proxy local de lecture : libVLC ne sait pas envoyer les en-têtes privés d'une source (Referer,
 * Origin, cookies) ni passer par le client réseau de l'application (DNS, adresses tournantes,
 * segments TS enveloppés). Chaque adresse est servie par 127.0.0.1 avec la route de la source ;
 * les listes HLS sont réécrites pour que segments, clés et sous-listes passent aussi par ici.
 */
object MediaProxy {
    private val routes = ConcurrentHashMap<Int, HttpRoute>()
    private val nextRoute = AtomicInteger(1)
    private val httpErrors = ConcurrentHashMap<Int, Int>()

    /** Dernier code HTTP d'échec renvoyé par le serveur d'origine pour cette route. */
    fun lastHttpError(id: Int): Int? = httpErrors[id]
    private val server by lazy { Server().apply { start(NanoHTTPD.SOCKET_READ_TIMEOUT, true) } }

    fun register(route: HttpRoute): Int = nextRoute.getAndIncrement().also { routes[it] = route }
    fun unregister(id: Int) { routes.remove(id); httpErrors.remove(id) }

    fun url(routeId: Int, target: String): String {
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(target.toByteArray())
        val name = target.substringBefore('?').substringAfterLast('/').filter { it.isLetterOrDigit() || it == '.' || it == '-' }.take(60)
        return "http://127.0.0.1:${server.listeningPort}/m/$routeId/$encoded/${name.ifEmpty { "media" }}"
    }

    private fun length(response: okhttp3.Response): Long = response.body?.contentLength() ?: -1

    private fun isPlaylist(url: String, contentType: String?): Boolean =
        contentType?.contains("mpegurl", true) == true || url.substringBefore('?').endsWith(".m3u8", true)

    private fun rewritePlaylist(routeId: Int, base: String, text: String): String = buildString {
        fun absolute(uri: String) = runCatching { java.net.URI(base).resolve(uri.trim()).toString() }.getOrDefault(uri)
        for (line in text.lines()) {
            val trimmed = line.trim()
            when {
                trimmed.isEmpty() -> appendLine()
                trimmed.startsWith("#") -> appendLine(trimmed.replace(Regex("URI=\"([^\"]+)\"")) { m ->
                    "URI=\"${url(routeId, absolute(m.groupValues[1]))}\""
                })
                else -> appendLine(url(routeId, absolute(trimmed)))
            }
        }
    }

    private class Server : NanoHTTPD("127.0.0.1", 0) {
        override fun serve(session: IHTTPSession): Response {
            val parts = session.uri.trimStart('/').split('/')
            if (parts.size < 3 || parts[0] != "m") return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "")
            val routeId = parts[1].toIntOrNull() ?: return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "")
            val route = routes[routeId] ?: return newFixedLengthResponse(Response.Status.GONE, MIME_PLAINTEXT, "")
            val target = runCatching { String(Base64.getUrlDecoder().decode(parts[2])) }.getOrNull()
                ?: return newFixedLengthResponse(Response.Status.BAD_REQUEST, MIME_PLAINTEXT, "")
            return try {
                val spec = DataSpec.Builder().setUri(target).build()
                val builder = route.request(spec).newBuilder()
                // Une liste HLS est toujours servie entière et réécrite, même si VLC la demande par plage.
                val playlistGuess = target.substringBefore('?').endsWith(".m3u8", true) || target.substringBefore('?').endsWith(".m3u", true)
                if (!playlistGuess) session.headers["range"]?.let { builder.header("Range", it) } else builder.removeHeader("Range")
                val response = route.client.newCall(builder.build()).execute()
                if (response.code >= 400) httpErrors[routeId] = response.code
                Vlc.log("proxy ${response.code} ${response.header("Content-Type")} ${target.take(140)}")
                val body = response.body
                val type = response.header("Content-Type")
                if (body == null) {
                    response.close()
                    return newFixedLengthResponse(Response.Status.lookup(response.code) ?: Response.Status.INTERNAL_ERROR, MIME_PLAINTEXT, "")
                }
                if (response.isSuccessful && (playlistGuess || isPlaylist(response.request.url.toString(), type) ||
                        (length(response) in 1..2_000_000 && type?.startsWith("text/") == true))) {
                    val text = body.string()
                    response.close()
                    if (!text.trimStart().startsWith("#EXTM3U")) return newFixedLengthResponse(Response.Status.OK, type ?: MIME_PLAINTEXT, text)
                    val rewritten = rewritePlaylist(routeId, response.request.url.toString(), text)
                    Vlc.log("liste réécrite :\n" + rewritten.lines().take(12).joinToString("\n") { "    " + it.take(160) })
                    newFixedLengthResponse(Response.Status.OK, "application/vnd.apple.mpegurl", rewritten)
                } else {
                    val status = Response.Status.lookup(response.code) ?: Response.Status.OK
                    val length = body.contentLength()
                    val stream = body.byteStream()
                    val out = if (length >= 0) newFixedLengthResponse(status, type ?: "application/octet-stream", stream, length)
                        else newChunkedResponse(status, type ?: "application/octet-stream", stream)
                    response.header("Content-Range")?.let { out.addHeader("Content-Range", it) }
                    out.addHeader("Accept-Ranges", response.header("Accept-Ranges") ?: "bytes")
                    out
                }
            } catch (e: Exception) {
                Vlc.log("proxy échec ${target.take(140)} : $e")
                newFixedLengthResponse(Response.Status.INTERNAL_ERROR, MIME_PLAINTEXT, e.message.orEmpty())
            }
        }
    }
}
