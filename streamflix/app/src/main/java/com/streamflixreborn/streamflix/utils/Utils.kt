package com.streamflixreborn.streamflix.utils

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import com.streamflixreborn.streamflix.providers.Provider
import com.streamflixreborn.streamflix.providers.TvSamaAnimeProvider
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.dnsoverhttps.DnsOverHttps
import java.lang.ref.WeakReference
import java.net.InetAddress
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

object DnsResolver {
    private val bootstrapClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    private val cloudflareDoh: Dns by lazy {
        runCatching {
            DnsOverHttps.Builder()
                .client(bootstrapClient)
                .url("https://cloudflare-dns.com/dns-query".toHttpUrl())
                .bootstrapDnsHosts(
                    InetAddress.getByName("1.1.1.1"),
                    InetAddress.getByName("1.0.0.1"),
                )
                .build()
        }.getOrElse { Dns.SYSTEM }
    }

    val doh: Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> =
            runCatching { cloudflareDoh.lookup(hostname) }
                .getOrNull()
                ?.takeIf { it.isNotEmpty() }
                ?: Dns.SYSTEM.lookup(hostname)
    }
}

object NetworkClient {
    const val USER_AGENT: String = TvSamaAnimeProvider.USER_AGENT

    val cookieJar: CookieJar = object : CookieJar {
        private val store = ConcurrentHashMap<String, MutableList<Cookie>>()

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val list = store.getOrPut(url.host) { java.util.Collections.synchronizedList(mutableListOf()) }
            synchronized(list) {
                for (cookie in cookies) {
                    list.removeAll { it.name == cookie.name && it.domain == cookie.domain && it.path == cookie.path }
                    if (cookie.expiresAt > System.currentTimeMillis()) {
                        list.add(cookie)
                    }
                }
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val now = System.currentTimeMillis()
            val list = store[url.host] ?: return emptyList()
            synchronized(list) {
                list.removeAll { it.expiresAt <= now }
                return list.filter { it.matches(url) }
            }
        }
    }

    val default: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(DnsResolver.doh)
            .cookieJar(cookieJar)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .addInterceptor(SourceAddresses.interceptor)
            .build()
    }

    val extractor: OkHttpClient by lazy {
        default.newBuilder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }
}

object SourceAddresses {
    private var prefs: SharedPreferences? = null
    private val currentUrls = ConcurrentHashMap<String, String>()
    private val pendingUrls = ConcurrentHashMap<String, String>()
    private val rewrites = ConcurrentHashMap<String, String>()
    private val retiredMirrors = mapOf(
        "https://flemmix.rip" to "https://flemmix.land",
        "https://flemmix.team" to "https://flemmix.land",
        "https://flemmix.style" to "https://flemmix.land",
    )

    fun setup(context: Context) {
        val shared = context.applicationContext.getSharedPreferences("source_addresses", Context.MODE_PRIVATE)
        prefs = shared
        currentUrls.clear()
        pendingUrls.clear()
        rewrites.clear()
        shared.all.forEach { (key, value) ->
            val str = value as? String ?: return@forEach
            if (key.startsWith("current:")) currentUrls[key.removePrefix("current:")] = str
            else if (key.startsWith("rewrite:")) rewrites[key.removePrefix("rewrite:")] = str
        }
    }

    private fun isSafeHttps(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        return uri.scheme?.equals("https", ignoreCase = true) == true && !uri.host.isNullOrBlank()
    }

    private fun sanitizeBase(name: String, url: String): String {
        val trimmed = retiredMirrors.entries.firstOrNull { url.startsWith(it.key) }?.let { (old, replacement) ->
            replacement + url.removePrefix(old)
        } ?: url
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return trimmed
        val origin = "${uri.scheme}://${uri.authority}/"
        val path = uri.rawPath.orEmpty()
        return when {
            name.equals("WarFlix", true) && (path.startsWith("/film/") || path.startsWith("/serie/")) -> origin
            name.equals("MyFluneo", true) && path.startsWith("/catalog") -> origin
            name.equals("Wiflix", true) -> origin
            else -> if (trimmed.endsWith("/")) trimmed else "$trimmed/"
        }
    }

    fun current(name: String, defaultUrl: String): String {
        val raw = currentUrls[name]?.takeIf { it.isNotBlank() } ?: defaultUrl
        return if (raw.isBlank()) "" else sanitizeBase(name, raw)
    }

    fun pending(name: String): String? = pendingUrls[name]

    fun rememberPending(name: String, address: String) {
        if (isSafeHttps(address)) pendingUrls[name] = address
    }

    fun update(name: String, previous: String, replacement: String): Boolean {
        if (!isSafeHttps(replacement)) return false
        val normalizedPrevious = if (previous.isBlank()) "" else sanitizeBase(name, previous)
        val normalizedReplacement = sanitizeBase(name, replacement)
        pendingUrls.remove(name)
        currentUrls[name] = normalizedReplacement
        prefs?.edit()?.putString("current:$name", normalizedReplacement)?.apply()
        val prevOrigin = runCatching { URI(normalizedPrevious) }.getOrNull()?.let { "${it.scheme}://${it.authority}" }
        val newOrigin = runCatching { URI(normalizedReplacement) }.getOrNull()?.let { "${it.scheme}://${it.authority}" }
        if (normalizedPrevious.isNotBlank()) {
            val fromBase = normalizedPrevious.trimEnd('/')
            val toBase = normalizedReplacement.trimEnd('/')
            if (fromBase != toBase) {
                rewrites[fromBase] = toBase
                prefs?.edit()?.putString("rewrite:$fromBase", toBase)?.apply()
            }
            if (prevOrigin != null && newOrigin != null && prevOrigin != newOrigin) {
                rewrites[prevOrigin] = newOrigin
                prefs?.edit()?.putString("rewrite:$prevOrigin", newOrigin)?.apply()
            }
        }
        return true
    }

    private fun matchesPrefixAtBoundary(url: String, prefix: String): Boolean {
        if (!url.startsWith(prefix)) return false
        if (url.length == prefix.length) return true
        val next = url[prefix.length]
        return next == '/' || next == '?' || next == '#'
    }

    fun rewrite(url: String): String {
        if (url.isBlank()) return url
        retiredMirrors.forEach { (old, current) ->
            if (matchesPrefixAtBoundary(url, old)) return current + url.removePrefix(old)
        }
        var current = url
        var steps = 0
        while (steps++ < 6) {
            val match = rewrites.entries
                .filter { (from, to) ->
                    if (from == to || !matchesPrefixAtBoundary(current, from)) return@filter false
                    val fromUri = runCatching { URI(from) }.getOrNull()
                    val toUri = runCatching { URI(to) }.getOrNull()
                    if (fromUri != null && toUri != null && fromUri.authority == toUri.authority) {
                        val firstSegment = toUri.rawPath.orEmpty().trim('/').substringBefore('/')
                        val remainder = current.removePrefix(from)
                        if (firstSegment.isNotBlank() && (remainder == "/$firstSegment" || remainder.startsWith("/$firstSegment/"))) {
                            return@filter false
                        }
                    }
                    true
                }
                .maxByOrNull { it.key.length }
                ?: break
            val next = match.value + current.removePrefix(match.key)
            if (next == current) break
            current = next
        }
        return current
    }

    val interceptor: Interceptor = Interceptor { chain ->
        val original = chain.request()
        val originalUrl = original.url.toString()
        val rewritten = rewrite(originalUrl)
        val nextBuilder = original.newBuilder()
        if (rewritten != originalUrl) {
            nextBuilder.url(rewritten)
            val newHttp = rewritten.toHttpUrlOrNull()
            if (newHttp != null && newHttp.host != original.url.host) {
                val origin = "${newHttp.scheme}://${newHttp.host}" + if ((newHttp.scheme == "https" && newHttp.port != 443) || (newHttp.scheme == "http" && newHttp.port != 80)) ":${newHttp.port}" else ""
                if (original.header("Origin") != null) nextBuilder.header("Origin", origin)
                val oldReferer = original.header("Referer")
                if (oldReferer != null) nextBuilder.header("Referer", rewrite(oldReferer))
                nextBuilder.removeHeader("Cookie")
                nextBuilder.removeHeader("Authorization")
            }
        }
        chain.proceed(nextBuilder.build())
    }
}

object SourceWebSession {
    private var activityRef: WeakReference<Activity>? = null
    private val validatedPages = ConcurrentHashMap<String, String>()

    fun attach(activity: Activity) {
        activityRef = WeakReference(activity)
    }

    fun currentActivity(): Activity? = activityRef?.get()?.takeUnless { it.isFinishing || it.isDestroyed }

    fun allowsNavigation(url: String): Boolean {
        val scheme = runCatching { URI(url).scheme?.lowercase() }.getOrNull() ?: return false
        return scheme == "https" || scheme == "http" || scheme == "about"
    }

    private fun canonicalUrl(url: String): String? {
        val parsed = url.toHttpUrlOrNull()?.takeIf { it.isHttps } ?: return null
        return parsed.newBuilder().fragment(null).build().toString()
    }

    fun rememberValidatedPage(url: String, html: String) {
        val key = canonicalUrl(url) ?: return
        if (html.isBlank()) return
        val lower = html.lowercase()
        if (lower.contains("just a moment") || lower.contains("cf-challenge") || lower.contains("attention required! | cloudflare")) return
        validatedPages[key] = html
    }

    fun validatedPage(url: String): String? {
        val key = canonicalUrl(url) ?: return null
        return validatedPages[key]
    }
}

object ArtworkRequestHeaders {
    fun withHeaders(url: String, referer: String, userAgent: String): String? =
        url.takeIf { it.isNotBlank() }
}

class ExtractionProvider(val provider: Provider) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<ExtractionProvider>
}

suspend fun extractionProvider(): Provider? = coroutineContext[ExtractionProvider]?.provider

object UserPreferences {
    const val PROVIDER_URL = "provider_url"
    const val PROVIDER_AUTOUPDATE = "provider_autoupdate"

    private var prefs: SharedPreferences? = null
    var currentProvider: Provider? = null

    var tmdbApiKey: String?
        get() = prefs?.getString("tmdb_api_key", null)
        set(value) {
            prefs?.edit()?.putString("tmdb_api_key", value)?.apply()
        }

    fun setup(context: Context) {
        prefs = context.applicationContext.getSharedPreferences("streamflix_prefs", Context.MODE_PRIVATE)
        SourceAddresses.setup(context)
    }

    fun getProviderCache(provider: Provider, key: String): String? =
        prefs?.getString("provider:${provider.name}:$key", null)

    fun setProviderCache(provider: Provider, key: String, value: String) {
        prefs?.edit()?.putString("provider:${provider.name}:$key", value)?.apply()
    }
}
