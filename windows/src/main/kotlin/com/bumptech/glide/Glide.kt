package com.bumptech.glide

import android.content.Context
import android.desktop.Paths
import android.graphics.Bitmap
import com.bumptech.glide.request.RequestOptions
import com.bumptech.glide.request.target.CustomTarget
import okhttp3.Cache
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jetbrains.skia.Image
import org.jetbrains.skia.Surface
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Paint
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.MipmapMode
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

/**
 * Chargeur d'affiches du bureau, à la manière de Glide : cache disque HTTP, cache mémoire des images
 * décodées à la taille demandée, décodage hors du fil principal, résultat livré sur le fil principal.
 */
class Glide private constructor() {
    companion object {
        private val instance = RequestManager()
        @JvmStatic fun with(context: Context): RequestManager = instance
        @JvmStatic fun get(context: Context): Glide = Glide()
    }
    fun clearMemory() = RequestManager.memory.evictAll()
    fun clearDiskCache() = runCatching { RequestManager.client.cache?.evictAll() }
}

class RequestManager internal constructor() {
    internal companion object {
        val client: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .cache(Cache(Paths.dir("cache/image_manager_disk_cache"), 250L * 1024 * 1024))
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .build()
        }
        /** Decoded pictures kept in memory: an eighth of Java's room, between 32 and 128 MB. */
        val memory = object : android.util.LruCache<String, Bitmap>(memoryBudget(Runtime.getRuntime().maxMemory())) {
            override fun sizeOf(key: String, value: Bitmap) = value.byteCount
        }
        /** Decoders: half the cores, two to four, below the interface's priority so scrolling stays smooth. */
        val pool = Executors.newFixedThreadPool(decoders(Runtime.getRuntime().availableProcessors())) {
            Thread(it, "tvsama-images").apply { isDaemon = true; priority = Thread.MIN_PRIORITY + 1 }
        }
        internal fun memoryBudget(maxHeap: Long): Int = (maxHeap / 8).coerceIn(32L shl 20, 128L shl 20).toInt()
        internal fun decoders(cores: Int): Int = (cores / 2).coerceIn(2, 4)
        val running = ConcurrentHashMap<CustomTarget<*>, Future<*>>()
    }

    fun asBitmap(): RequestBuilder<Bitmap> = RequestBuilder(this)
    fun load(url: String?): RequestBuilder<Bitmap> = RequestBuilder<Bitmap>(this).load(url)
    fun clear(target: CustomTarget<*>) {
        running.remove(target)?.cancel(true)
        target.onLoadCleared(null)
    }
}

class RequestBuilder<T> internal constructor(private val manager: RequestManager) {
    private var url: String? = null
    private var options = RequestOptions()
    fun load(url: String?) = apply { this.url = url }
    fun apply(options: RequestOptions) = apply { this.options = options }

    @Suppress("UNCHECKED_CAST")
    fun <Y : CustomTarget<T>> into(target: Y): Y {
        val source = url
        if (source.isNullOrBlank()) { target.onLoadFailed(null); return target }
        val w = options.width.takeIf { it > 0 } ?: target.width
        val h = options.height.takeIf { it > 0 } ?: target.height
        val key = "$source#${w}x$h"
        if (!options.skipMemory) RequestManager.memory.get(key)?.let { target.onResourceReady(it as T, null); return target }
        RequestManager.running.remove(target)?.cancel(true)
        RequestManager.running[target] = RequestManager.pool.submit {
            val bitmap = runCatching { fetch(source, w, h, options.diskCache) }.getOrNull()
            if (Thread.currentThread().isInterrupted) return@submit
            java.awt.EventQueue.invokeLater {
                if (RequestManager.running.remove(target) == null) return@invokeLater
                if (bitmap == null) target.onLoadFailed(null)
                else {
                    if (!options.skipMemory) RequestManager.memory.put(key, bitmap)
                    target.onResourceReady(bitmap as T, null)
                }
            }
        }
        return target
    }

    private fun fetch(source: String, w: Int, h: Int, diskCache: com.bumptech.glide.load.engine.DiskCacheStrategy): Bitmap? {
        val bytes = when {
            source.startsWith("http://") || source.startsWith("https://") -> {
                val request = Request.Builder().url(source)
                    .header("User-Agent", android.desktop.DesktopWeb.defaultUserAgent())
                    .apply { if (diskCache == com.bumptech.glide.load.engine.DiskCacheStrategy.NONE) cacheControl(okhttp3.CacheControl.FORCE_NETWORK) }
                    .build()
                RequestManager.client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return null
                    response.body?.bytes()
                }
            }
            source.startsWith("file:") -> java.io.File(java.net.URI(source)).readBytes()
            else -> java.io.File(source).takeIf { it.isFile }?.readBytes()
        } ?: return null
        val image = Image.makeFromEncoded(bytes)
        // Comme Glide (CENTER_OUTSIDE) : l'image couvre la taille demandée, sans l'agrandir.
        val scale = if (w > 0 && h > 0) maxOf(w.toFloat() / image.width, h.toFloat() / image.height).coerceAtMost(1f) else 1f
        val tw = (image.width * scale).toInt().coerceAtLeast(1)
        val th = (image.height * scale).toInt().coerceAtLeast(1)
        // Toujours décodée ici, même à sa taille : une image encodée rendue telle quelle n'était
        // décodée qu'au moment de son premier dessin, sur le fil de l'interface (saccade au défilement).
        val surface = Surface.makeRasterN32Premul(tw, th)
        surface.canvas.drawImageRect(image, Rect.makeWH(image.width.toFloat(), image.height.toFloat()), Rect.makeWH(tw.toFloat(), th.toFloat()),
            if (tw == image.width && th == image.height) org.jetbrains.skia.SamplingMode.DEFAULT else org.jetbrains.skia.SamplingMode.MITCHELL, Paint(), true)
        val scaled = surface.makeImageSnapshot()
        surface.close(); image.close()
        return Bitmap.fromImageBitmap(androidx.compose.ui.graphics.asComposeImageBitmapCompat(scaled))
    }
}
