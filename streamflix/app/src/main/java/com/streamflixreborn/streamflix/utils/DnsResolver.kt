package com.streamflixreborn.streamflix.utils

import android.util.Log
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.dnsoverhttps.DnsOverHttps
import okhttp3.logging.HttpLoggingInterceptor
import java.net.InetAddress

object DnsResolver : Dns {
    private const val TAG = "DnsResolver"
    // Logging every DoH exchange costs a log line per lookup on the projector: debug only.
    private val logging = HttpLoggingInterceptor().setLevel(
        if (com.streamflixreborn.streamflix.BuildConfig.DEBUG) HttpLoggingInterceptor.Level.BASIC else HttpLoggingInterceptor.Level.NONE)

    /** Resolved addresses, kept 10 minutes: one DoH round trip per host instead of one per request. */
    private const val CACHE_TTL_MS = 10 * 60_000L
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<InetAddress>>>()
    /** Concurrent lookups of the same host (startup sweep) share one DoH request. */
    private val inFlight = java.util.concurrent.ConcurrentHashMap<String, Any>()

    private var client: OkHttpClient = OkHttpClient.Builder()
        .readTimeout(5, TimeUnit.SECONDS)
        .connectTimeout(5, TimeUnit.SECONDS)
        .callTimeout(6, TimeUnit.SECONDS)
        .addInterceptor(logging)
        .build()

    private var _url: String = UserPreferences.dohProviderUrl
    private var _internalDoh: Dns = buildDoh(_url)

    override fun lookup(hostname: String): List<InetAddress> {
        val key = hostname.lowercase()
        cached(key)?.let { return it }
        val lock = inFlight.computeIfAbsent(key) { Any() }
        return synchronized(lock) {
            cached(key) ?: resolve(hostname).also { if (it.isNotEmpty()) cache[key] = System.currentTimeMillis() to it }
        }.also { inFlight.remove(key, lock) }
    }

    private fun cached(key: String): List<InetAddress>? =
        cache[key]?.takeIf { System.currentTimeMillis() - it.first < CACHE_TTL_MS }?.second

    private fun resolve(hostname: String): List<InetAddress> {
        val providerName = if (_url.isEmpty()) "SYSTEM" else _url
        Log.d(TAG, "Resolving host: $hostname using provider: $providerName")
        return try {
            val addresses = _internalDoh.lookup(hostname)
            Log.d(TAG, "Resolved $hostname to: ${addresses.joinToString { it.hostAddress ?: "" }}")
            addresses
        } catch (e: Exception) {
            Log.e(TAG, "Failed to resolve $hostname with $providerName: ${e.message}")
            if (_internalDoh === Dns.SYSTEM) {
                throw e
            }

            Log.w(TAG, "Falling back to system DNS for host: $hostname")
            val fallbackAddresses = Dns.SYSTEM.lookup(hostname)
            Log.d(TAG, "System DNS resolved $hostname to: ${fallbackAddresses.joinToString { it.hostAddress ?: "" }}")
            fallbackAddresses
        }
    }

    val doh: Dns get() = this

    @Synchronized
    fun setDnsUrl(newUrl: String) {
        Log.i(TAG, "DNS Change Requested: New URL = '$newUrl' (Current = '$_url')")
        if (newUrl != _url) {
            _url = newUrl
            _internalDoh = buildDoh(_url)
            cache.clear()
            Log.i(TAG, "DNS Engine updated successfully to: ${if (newUrl.isEmpty()) "SYSTEM" else newUrl}")
        } else {
            Log.d(TAG, "DNS URL is the same as current, skipping update.")
        }
    }

    @Synchronized
    private fun buildDoh(url: String): Dns {
        return if (url.isNotEmpty()) {
            try {
                DnsOverHttps.Builder()
                    .client(client)
                    .url(url.toHttpUrl())
                    .build()
            } catch (e: Exception) {
                Log.e(TAG, "Error building DoH for $url, falling back to SYSTEM: ${e.message}")
                Dns.SYSTEM
            }
        } else {
            Log.d(TAG, "No DoH URL provided, using SYSTEM DNS")
            Dns.SYSTEM
        }
    }
}
