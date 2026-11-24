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
    abstract suspend fun extract(link: String): Video

    companion object {
        suspend fun extract(link: String, server: Video.Server? = null): Video {
            if (link.endsWith(".m3u8", true) || link.endsWith(".mpd", true) || link.endsWith(".mp4", true)) {
                return Video(source = link)
            }
            throw IllegalStateException("Extracteur natif indisponible pour $link")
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

class VidsrcRuExtractor : Extractor() {
    override suspend fun extract(link: String): Video =
        runWebExtraction(StreamFlixApp.instance, link)
}

class VidLinkExtractor : Extractor() {
    @SuppressLint("JavascriptInterface")
    override suspend fun extract(link: String): Video =
        runWebExtraction(
            StreamFlixApp.instance,
            link,
            registerBridge = { webView, complete, _ ->
                webView.addJavascriptInterface(
                    object {
                        @JavascriptInterface
                        fun onStreamFound(payload: String) {
                            val playlist = runCatching {
                                JSONObject(payload).optJSONObject("stream")?.optString("playlist").orEmpty()
                            }.getOrDefault("")
                            if (playlist.isNotBlank()) {
                                complete(Video(source = playlist))
                            }
                        }
                    },
                    "Android"
                )
            }
        )
}

class StreamWishExtractor : Extractor() {
    override suspend fun extract(link: String): Video =
        resolveRedirectWithWebView(StreamFlixApp.instance, link, link)

    suspend fun resolveRedirectWithWebView(context: Context, url: String, referer: String): Video =
        runWebExtraction(context, url)
}
