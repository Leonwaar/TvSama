package fr.nekotv

import android.content.Context
import androidx.media3.datasource.DataSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Bureau : préchargement de l'épisode suivant. Le début du flux (liste HLS et premier segment, ou
 * les premiers Mo d'un fichier) est demandé à l'avance par le client réseau de l'application,
 * dont le cache disque sert ensuite la lecture.
 */
internal object PlaybackCache {
    fun canPrefetch(context: Context): Boolean = runCatching {
        val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val metered = connectivity.isActiveNetworkMetered
        !metered
    }.getOrDefault(true)

    suspend fun prefetch(context: Context, source: VideoSource) = withContext(Dispatchers.IO) {
        if (source.mimeType == VIDRIFT_MIME_TYPE || !canPrefetch(context) || isOfflinePlayback(source)) return@withContext
        // A PC has the room for 10–15 s of 1080p; a modest one (see ActivityManager) the first 2 MB.
        val ahead = (if (LowResourceDevice.isLowResource(context)) 2L else 8L) * 1024 * 1024
        val route = MediaNetwork.factory(source).desktopRoute()
        fun get(url: String, length: Long = -1): okhttp3.Response =
            route.client.newCall(route.request(DataSpec.Builder().setUri(url).setLength(length).build())).execute()
        val hls = source.url.substringBefore('?').endsWith(".m3u8", true) || source.mimeType?.contains("mpegurl", true) == true
        runCatching {
            if (hls) {
                var url = source.url
                var text = get(url).use { it.body?.string().orEmpty() }
                if (text.contains("#EXT-X-STREAM-INF")) {
                    val variant = text.lines().firstOrNull { it.isNotBlank() && !it.startsWith("#") } ?: return@runCatching
                    url = java.net.URI(url).resolve(variant.trim()).toString()
                    text = get(url).use { it.body?.string().orEmpty() }
                }
                if (!text.contains("#EXT-X-ENDLIST")) return@runCatching // Never cache a moving live window.
                val segment = text.lines().firstOrNull { it.isNotBlank() && !it.startsWith("#") } ?: return@runCatching
                currentCoroutineContext().ensureActive()
                get(java.net.URI(url).resolve(segment.trim()).toString(), ahead).use { it.body?.bytes() }
            } else if (source.url.substringBefore('?').endsWith(".mp4", true) || source.mimeType == "video/mp4") {
                currentCoroutineContext().ensureActive()
                get(source.url, ahead).use { it.body?.bytes() }
            }
        }
    }
}
