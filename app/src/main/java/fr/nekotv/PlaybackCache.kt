package fr.nekotv

import android.content.Context
import android.net.Uri
import androidx.media3.datasource.DataSourceInputStream
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal object PlaybackCache {
    fun factory(context: Context, source: VideoSource): CacheDataSource.Factory = CacheDataSource.Factory()
        .setCache(OfflineDownloads.getStreamCache(context)).setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        .setUpstreamDataSourceFactory(MediaNetwork.factory(source))

    /** Downloaded media: read-only from the download store, no network. */
    fun offlineFactory(context: Context): CacheDataSource.Factory = CacheDataSource.Factory()
        .setCache(OfflineDownloads.getCache(context)).setUpstreamDataSourceFactory(null).setCacheWriteDataSinkFactory(null)

    fun canPrefetch(context: Context): Boolean = runCatching {
        val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val unmetered = !connectivity.isActiveNetworkMetered
        unmetered && connectivity.getNetworkCapabilities(connectivity.activeNetwork)
            ?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }.getOrDefault(false)

    /** Start of the next episode fetched ahead: about 3 s of 1080p on a projector, 10–15 s elsewhere. */
    internal fun prefetchBytes(lowResource: Boolean): Long = (if (lowResource) 2L else 8L) * 1024 * 1024

    suspend fun prefetch(context: Context, source: VideoSource) = withContext(Dispatchers.IO) {
        if (source.mimeType == VIDRIFT_MIME_TYPE || !canPrefetch(context)) return@withContext
        val ahead = prefetchBytes(LowResourceDevice.isLowResource(context))
        val factory = factory(context, source)
        val uri = Uri.parse(source.url)
        val hls = uri.path.orEmpty().endsWith(".m3u8", true) || source.mimeType?.contains("mpegurl", true) == true
        if (hls) {
            fun playlist(target: Uri) = DataSourceInputStream(factory.createDataSource(), DataSpec(target)).use {
                HlsPlaylistParser().parse(target, it)
            }
            val first = playlist(uri)
            val media = when (first) {
                is HlsMediaPlaylist -> first
                is HlsMultivariantPlaylist -> first.variants.minByOrNull { it.format.bitrate.takeIf { b -> b > 0 } ?: Int.MAX_VALUE }
                    ?.let { playlist(it.url) as? HlsMediaPlaylist }
                else -> null
            } ?: return@withContext
            if (!media.hasEndTag) return@withContext // Never cache a moving live window as an adjacent episode.
            val segment = media.segments.firstOrNull() ?: return@withContext
            for (item in listOfNotNull(segment.initializationSegment, segment)) {
                currentCoroutineContext().ensureActive()
                val target = java.net.URI(media.baseUri).resolve(item.url).toString()
                val length = if (item.byteRangeLength > 0) minOf(item.byteRangeLength, ahead) else ahead
                CacheWriter(factory.createDataSource(), DataSpec.Builder().setUri(target)
                    .setPosition(item.byteRangeOffset).setLength(length).build(), null, null).cache()
            }
        } else if (uri.path.orEmpty().endsWith(".mp4", true) || source.mimeType == "video/mp4") {
            currentCoroutineContext().ensureActive()
            CacheWriter(factory.createDataSource(), DataSpec.Builder().setUri(uri).setLength(ahead).build(), null, null).cache()
        }
    }
}
