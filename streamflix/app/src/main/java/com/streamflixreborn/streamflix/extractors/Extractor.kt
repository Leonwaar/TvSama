package com.streamflixreborn.streamflix.extractors

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.streamflixreborn.streamflix.StreamFlixApp
import com.streamflixreborn.streamflix.models.Video
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

abstract class Extractor {
    open val name: String get() = javaClass.simpleName
    open val mainUrl: String get() = ""
    open val aliasUrls: List<String> get() = emptyList()
    open val rotatingDomain: List<Regex> get() = emptyList()
    protected open var referer: String = ""

    abstract suspend fun extract(link: String): Video

    companion object {
        suspend fun extract(link: String, server: Video.Server? = null): Video {
            if (link.endsWith(".m3u8", true) || link.endsWith(".mpd", true) || link.endsWith(".mp4", true)) {
                return Video(source = link)
            }
            val extractor = find(link)
                ?: throw IllegalStateException("Extracteur natif indisponible pour $link")
            return extractor.extract(link)
        }

        /** Every native extractor shipped with the library. Built lazily, one failing
         *  constructor never disables the others. */
        private val registry: List<Extractor> by lazy {
            listOf<() -> Extractor>(
                { DoodLaExtractor() },
                { DoodLaExtractor.DoodLiExtractor() },
                { DoodLaExtractor.DoodExtractor() },
                { ApiVoirFilmExtractor() },
                { ChillxExtractor() },
                { ChillxExtractor.JeanExtractor() },
                { ChillxExtractor.MoviesapiExtractor() },
                { AmazonDriveExtractor() },
                { BigWarpExtractor() },
                { CloseloadExtractor() },
                { LamovieExtractor() },
                { EinschaltenExtractor() },
                { DailymotionExtractor() },
                { GxPlayerExtractor() },
                { FilemoonExtractor() },
                { FsvidExtractor() },
                { GoodstreamExtractor() },
                { StreamSBExtractor() },
                { Mp4UploadExtractor() },
                { VkSpeedExtractor() },
                { StreamlareExtractor() },
                { NinjaStreamExtractor() },
                { UchExtractor() },
                { GoogleDriveExtractor() },
                { LuluVdoExtractor() },
                { NekostreamExtractor() },
                { JKPlayerExtractor() },
                { MixDropExtractor() },
                { MoviesapiExtractor() },
                { LoadXExtractor() },
                { MagaSavorExtractor() },
                { GuploadExtractor() },
                { MailRuExtractor() },
                { OkruExtractor() },
                { MaxstreamExtractor() },
                { PDrainExtractor() },
                { RpmvidExtractor() },
                { StreamtapeExtractor() },
                { PrimeSrcExtractor() },
                { OneuploadExtractor() },
                { MyFileStorageExtractor() },
                { NuuploadExtractor() },
                { OnRegardeOuExtractor() },
                { MoflixExtractor() },
                { ShareCloudyExtractor() },
                { PcloudExtractor() },
                { StreamWishExtractor() },
                { StreamWishExtractor.UqloadsXyz() },
                { StreamWishExtractor.SwiftPlayersExtractor() },
                { StreamWishExtractor.SwishExtractor() },
                { StreamWishExtractor.HlswishExtractor() },
                { StreamWishExtractor.PlayerwishExtractor() },
                { UqloadExtractor() },
                { UpzoneExtractor() },
                { VideasyExtractor() },
                { StreamhubExtractor() },
                { SaveFilesExtractor() },
                { RidooExtractor() },
                { StreamixExtractor() },
                { DroploadExtractor() },
                { VidnestExtractor() },
                { VeevExtractor() },
                { PlusPomlaExtractor() },
                { StreamrubyExtractor() },
                { USTRExtractor() },
                { VidPlyExtractor() },
                { VidflixExtractor() },
                { VoeExtractor() },
                { VidLinkExtractor() },
                { UpZurExtractor() },
                { VidozaExtractor() },
                { TwoEmbedExtractor() },
                { VidMoLyExtractor() },
                { VidMoLyExtractor.ToDomain() },
                { VidHideExtractor() },
                { HxfileExtractor() },
                { StreamUpExtractor() },
                { VidoraExtractor() },
                { VidaraExtractor() },
                { VidzeeExtractor() },
                { MStreamDayExtractor() },
                { VidzyExtractor() },
                { VidsonicExtractor() },
                { VidxGoExtractor() },
                { VideoSibNetExtractor() },
                { VidsrcRuExtractor() },
                { VidsrcToExtractor() },
                { SupervideoExtractor() },
                { RabbitstreamExtractor() },
                { RabbitstreamExtractor.MegacloudExtractor() },
                { RabbitstreamExtractor.DokicloudExtractor() },
                { RabbitstreamExtractor.PremiumEmbedingExtractor() },
                { VidplayExtractor() },
                { VidplayExtractor.MyCloud() },
                { VidplayExtractor.VidplayOnline() },
                { VidGuardExtractor() },
                { VtubeExtractor() },
                { YourUploadExtractor() },
                { VidrockExtractor() },
                { VidsrcNetExtractor() },
                { ZillaExtractor() },
                { VixSrcExtractor() },
                { FrembedExtractor() },
                { AfterDarkExtractor() },
                { VixcloudExtractor() }
            ).mapNotNull { runCatching { it() }.getOrNull() }
        }

        private fun hostOf(url: String): String = runCatching { java.net.URI(url.trim()).host.orEmpty() }
            .getOrDefault("").lowercase().removePrefix("www.")

        /** Second-level label: "vidmoly" for vidmoly.me / vidmoly.to (rotating TLDs). */
        private fun label(host: String): String = host.split('.').let { if (it.size >= 2) it[it.size - 2] else host }

        fun find(link: String): Extractor? {
            val host = hostOf(link)
            if (host.isBlank()) return null
            fun hosts(e: Extractor) = (listOf(e.mainUrl) + e.aliasUrls).map(::hostOf).filter(String::isNotBlank)
            registry.firstOrNull { e -> hosts(e).any { it == host || host.endsWith(".$it") } }?.let { return it }
            val hostPath = host + runCatching { java.net.URI(link.trim()).rawPath.orEmpty() }.getOrDefault("")
            registry.firstOrNull { e -> e.rotatingDomain.any { it.containsMatchIn(hostPath) } }?.let { return it }
            val hostLabel = label(host)
            if (hostLabel.length < 4) return null
            return registry.firstOrNull { e -> hosts(e).any { label(it) == hostLabel } }
        }
    }
}
internal suspend fun runWebExtraction(
    context: Context,
    url: String,
    registerBridge: ((WebView, (Video) -> Unit, (Throwable) -> Unit) -> Unit)? = null,
    onRequest: (String, (Video) -> Unit) -> Unit = { reqUrl, complete ->
        if (reqUrl.contains(".m3u8", true) || reqUrl.contains(".mpd", true) || reqUrl.contains(".mp4", true)) {
            complete(Video(source = reqUrl))
        }
    }
): Video = withContext(Dispatchers.Main.immediate) {
    val deferred = CompletableDeferred<Video>()
    val done = AtomicBoolean(false)
    val webView = WebView(context)
    val mainHandler = Handler(Looper.getMainLooper())

    fun cleanup() {
        val destroy = Runnable {
            runCatching {
                webView.stopLoading()
                webView.destroy()
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) destroy.run() else mainHandler.post(destroy)
    }

    fun complete(video: Video) {
        if (done.compareAndSet(false, true)) {
            deferred.complete(video)
            cleanup()
        }
    }

    fun fail(error: Throwable) {
        if (done.compareAndSet(false, true)) {
            deferred.completeExceptionally(error)
            cleanup()
        }
    }

    registerBridge?.invoke(webView, ::complete, ::fail)

    webView.webViewClient = object : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
            val reqUrl = request?.url?.toString().orEmpty()
            if (reqUrl.isNotBlank()) onRequest(reqUrl, ::complete)
            return super.shouldInterceptRequest(view, request)
        }

        override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
            fail(IllegalStateException("WebView renderer crashed"))
            return true
        }
    }

    webView.loadUrl(url)
    try {
        deferred.await()
    } finally {
        cleanup()
    }
}
