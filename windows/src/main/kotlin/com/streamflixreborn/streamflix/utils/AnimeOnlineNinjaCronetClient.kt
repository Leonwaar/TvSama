package com.streamflixreborn.streamflix.utils

import android.content.Context
import android.desktop.Paths
import android.webkit.CookieManager
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Bureau : même API que la version Android (Cronet), servie par OkHttp (HTTP/2, cache disque,
 * cookies partagés avec le navigateur intégré, redirections suivies).
 */
object AnimeOnlineNinjaCronetClient {
    private const val CACHE_SIZE_BYTES = 20L * 1024L * 1024L

    data class Response(
        val statusCode: Int,
        val finalUrl: String,
        val headers: Map<String, List<String>>,
        val body: ByteArray,
    ) {
        val isSuccessful: Boolean get() = statusCode in 200..299

        fun bodyAsString(): String = body.toString(Charsets.UTF_8)
    }

    fun interface Callback {
        fun onComplete(result: Result<Response>)
    }

    class Call internal constructor() {
        @Volatile private var call: okhttp3.Call? = null
        private val cancelled = AtomicBoolean(false)

        internal fun attach(call: okhttp3.Call) {
            this.call = call
            if (cancelled.get()) call.cancel()
        }

        fun cancel() {
            cancelled.set(true)
            call?.cancel()
        }

        internal fun isCancelled(): Boolean = cancelled.get()
    }

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .cache(Cache(Paths.dir("cache/anime-ninja-cronet"), CACHE_SIZE_BYTES))
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .cookieJar(object : okhttp3.CookieJar {
                override fun saveFromResponse(url: okhttp3.HttpUrl, cookies: List<okhttp3.Cookie>) {
                    val manager = CookieManager.getInstance()
                    cookies.forEach { manager.setCookie(url.toString(), it.toString()) }
                    manager.flush()
                }
                override fun loadForRequest(url: okhttp3.HttpUrl): List<okhttp3.Cookie> = emptyList()
            })
            .build()
    }

    fun init(context: Context) {
        client
    }

    suspend fun get(
        context: Context,
        url: String,
        headers: Map<String, String>,
        useCache: Boolean = true,
    ): Response = suspendCancellableCoroutine { continuation ->
        val call = get(context, url, headers, useCache) { result ->
            if (!continuation.isActive) return@get
            result.fold(continuation::resume, continuation::resumeWithException)
        }
        continuation.invokeOnCancellation { call.cancel() }
    }

    fun get(
        context: Context,
        url: String,
        headers: Map<String, String>,
        useCache: Boolean = true,
        callback: Callback,
    ): Call {
        val call = Call()
        val completed = AtomicBoolean(false)
        fun complete(result: Result<Response>) {
            if (!call.isCancelled() && completed.compareAndSet(false, true)) callback.onComplete(result)
        }
        val builder = Request.Builder().url(url).get()
        if (!useCache) builder.cacheControl(CacheControl.FORCE_NETWORK)
        headers.forEach { (name, value) -> if (value.isNotBlank()) builder.addHeader(name, value) }
        val okCall = client.newCall(builder.build())
        call.attach(okCall)
        okCall.enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) = complete(Result.failure(e))
            override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                response.use {
                    val body = runCatching { it.body?.bytes() ?: ByteArray(0) }
                    body.onFailure { error -> complete(Result.failure(error)); return }
                    complete(Result.success(Response(
                        statusCode = it.code,
                        finalUrl = it.request.url.toString(),
                        headers = it.headers.toMultimap(),
                        body = body.getOrThrow(),
                    )))
                }
            }
        })
        return call
    }
}
