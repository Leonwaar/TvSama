package com.streamflixreborn.streamflix.utils

import android.annotation.SuppressLint
import android.app.Activity
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import com.google.gson.JsonParser
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.lang.ref.WeakReference

/** Normal browser sessions handle JavaScript checks; cookies remain in Android's cookie store. */
object SourceWebSession {
    private var activity = WeakReference<Activity>(null)
    private val lock = Mutex()
    private val validatedPages = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, String>>()
    // Do not spawn a new anti-bot WebView for every provider request to the same host.
    private val validationAttempts = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private const val validationCooldownMs = 45_000L
    private fun pageKey(url: String) = runCatching {
        val cleanUrl = url.substringBefore('#').trimEnd('/')
        val uri = java.net.URI(cleanUrl)
        if (uri.scheme != "https" || uri.host.isNullOrBlank()) return@runCatching null
        val queryPart = if (uri.rawQuery.isNullOrBlank()) "" else "?${uri.rawQuery}"
        "${uri.scheme}://${uri.host.lowercase()}${uri.path.trimEnd('/')}$queryPart"
    }.getOrNull()
    fun rememberValidatedPage(url: String, html: String) {
        val key = pageKey(url) ?: return
        if (html.isBlank() || html.length > 1_000_000 || protectedPage(html)) return
        if (validatedPages.size >= 4) validatedPages.clear()
        validatedPages[key] = System.currentTimeMillis() to html
    }
    fun validatedPage(url: String): String? {
        val key = pageKey(url) ?: return null
        val saved = validatedPages[key] ?: return null
        if (System.currentTimeMillis() - saved.first < 120_000) return saved.second
        validatedPages.remove(key, saved)
        return null
    }
    private const val fallbackUserAgent = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    @Volatile private var cachedUserAgent: String? = null
    val userAgent: String
        get() = cachedUserAgent ?: synchronized(this) {
            cachedUserAgent ?: currentActivity()?.let { host ->
                runCatching { android.webkit.WebSettings.getDefaultUserAgent(host) }.getOrNull()
                    ?.takeIf(String::isNotBlank)
            }?.also { cachedUserAgent = it } ?: fallbackUserAgent
        }
    fun attach(host: Activity) {
        activity = WeakReference(host)
        // WebView's default UA costs ~250 ms (it loads the WebView provider). Resolve it once
        // off the main thread at launch instead of inside the first provider requests, which
        // otherwise all queue on the same lock.
        if (cachedUserAgent == null) {
            val context = host.applicationContext
            Thread({
                synchronized(this) {
                    if (cachedUserAgent == null) runCatching { android.webkit.WebSettings.getDefaultUserAgent(context) }
                        .getOrNull()?.takeIf(String::isNotBlank)?.let { cachedUserAgent = it }
                }
            }, "tvsama-ua-warmup").apply { priority = Thread.MIN_PRIORITY; isDaemon = true }.start()
        }
    }
    fun allowsNavigation(url: String): Boolean = url == "about:blank" || url == "about:srcdoc" ||
        runCatching { java.net.URI(url).let { it.scheme in listOf("http", "https") && !it.host.isNullOrBlank() } }.getOrDefault(false)
    fun currentActivity(): Activity? = activity.get()?.takeUnless { it.isFinishing || it.isDestroyed }
    /**
     * Anti-bot interstitials are small pages with their marker near the top. Every catalogue and
     * search page goes through this check, so the case-insensitive scan (slow on 100–250 KB of HTML)
     * covers the head of the page; the exact-case markers are still looked for in the whole body.
     */
    fun protectedPage(body: String): Boolean {
        if (exactMarkers.any { body.contains(it) }) return true
        val head = if (body.length > PROTECTED_SCAN) body.substring(0, PROTECTED_SCAN) else body
        return foldedMarkers.any { head.contains(it, ignoreCase = true) }
    }
    private const val PROTECTED_SCAN = 48 * 1024
    private val exactMarkers = listOf("Just a moment", "BotBlocker", "cf-chl-", "Human Verification", "<title>Quick check</title>")
    private val foldedMarkers = listOf("just a moment", "botblocker", "cf-chl-", "human verification", "<title>quick check</title>")

    // removed dead render() method to prevent automatic hidden WebView spawning
    // (Implementation removed)
}
