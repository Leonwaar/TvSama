package com.streamflixreborn.streamflix.adapters.core

import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.models.Video
import com.streamflixreborn.streamflix.providers.Provider
import com.streamflixreborn.streamflix.utils.validation.VideoValidator
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** Central, failure-isolated coordinator for provider adapters. */
object MediaAdapterManager {
    private const val REQUEST_TIMEOUT_MS = 3_000L
    private const val RESOLVE_TIMEOUT_MS = 15_000L
    private const val NEGATIVE_TTL_MS = 15_000L
    private const val MAX_BACKOFF_MS = 10 * 60_000L // 10 minutes max backoff
    private const val SEARCH_TTL_MS = 60_000L // 1 minute search cache
    private const val RESOLVE_TTL_MS = 120_000L // 2 minutes resolve cache
    private const val MAX_REDIRECT_HOPS = 5 // anti-SSRF redirect limit

    /** Providers are loaded lazily so unit tests can exercise the manager without
     * triggering every provider's static initialiser (some need Android classes). */
    private val adapters: ConcurrentHashMap<String, MediaAdapter> by lazy {
        ConcurrentHashMap<String, MediaAdapter>().apply {
            Provider.providers.keys.forEach { provider ->
                this[provider.name] = BaseMediaAdapter(provider)
            }
        }
    }
    private val health = ConcurrentHashMap<String, MediaAdapter.Health>()
    private val backoffUntil = ConcurrentHashMap<String, Long>()
    private val failures = ConcurrentHashMap<String, Int>()

    private val requests = Semaphore(12)
    private val resolverLimit = Semaphore(6)

    // Caches with timestamps
    private val searchCache = ConcurrentHashMap<String, CacheEntry<List<AppAdapter.Item>>>()
    private val negativeSearchCache = ConcurrentHashMap<String, Long>()
    private val resolveCache = ConcurrentHashMap<String, CacheEntry<List<Video.Server>>>()
    private val negativeResolveCache = ConcurrentHashMap<String, Long>()

    /** Scheduled background revalidation job. */
    private val revalidationLock = Mutex()
    private var revalidationCoroutine: Job? = null

    /** Cache entry holding data and timestamp for stale-while-revalidate support. */
    private data class CacheEntry<T>(val value: T, val timestamp: Long = System.currentTimeMillis())

    /** Admin-visible metrics per source. */
    data class AdminMetrics(
        val name: String,
        val status: MediaAdapter.Status,
        val latencyMs: Long,
        val lastError: String?,
        val successfulRequests: Long,
        val totalRequests: Long,
        val reliabilityScore: Double,
        val backoffUntilMs: Long,
        val lastCheckedAt: Long,
    )

    private fun isEligible(name: String, now: Long): Boolean {
        return (backoffUntil[name] ?: 0L) <= now
    }

    /** Concurrent search across all eligible adapters with stale-while-revalidate. */
    suspend fun search(query: String, canonicalIds: List<String> = emptyList(), titles: List<String> = emptyList()): List<AppAdapter.Item> = coroutineScope {
        val now = System.currentTimeMillis()
        val cacheKey = "search|$query|${canonicalIds.joinToString(",")}|${titles.joinToString(",")}"

        // Check fresh cache first
        val freshCache = searchCache[cacheKey]?.takeIf { now - it.timestamp < SEARCH_TTL_MS }
        if (freshCache != null && freshCache.value.isNotEmpty()) {
            return@coroutineScope freshCache.value
        }

        // Check negative cache
        if (negativeSearchCache[cacheKey]?.let { now - it < NEGATIVE_TTL_MS } == true) return@coroutineScope emptyList()

        // Also return stale cache if available (even if expired) while revalidating
        val staleCache = searchCache[cacheKey]?.value ?: emptyList()

        val results = adapters.values.filter { isEligible(it.name, now) }.map { adapter ->
            async {
                requests.withPermit {
                    try {
                        val items = withTimeoutOrNull(REQUEST_TIMEOUT_MS) {
                            adapter.search(query, canonicalIds, titles)
                        }
                        if (items != null) {
                            recordSuccess(adapter.name)
                            items
                        } else {
                            handleProviderError(adapter.name, java.util.concurrent.TimeoutException("Search timed out after $REQUEST_TIMEOUT_MS ms"))
                            emptyList()
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        handleProviderError(adapter.name, e)
                        emptyList<AppAdapter.Item>()
                    }
                }
            }
        }.awaitAll().flatten()
            .distinctBy { it.toString() }

        if (results.isEmpty()) {
            negativeSearchCache[cacheKey] = now
            if (staleCache.isNotEmpty()) {
                searchCache[cacheKey] = CacheEntry(staleCache, now)
            }
        } else {
            searchCache[cacheKey] = CacheEntry(results, now)
            negativeSearchCache.remove(cacheKey)
        }
        
        results
    }

    /** Concurrent resolution with reliability probes and stale-while-revalidate. */
    suspend fun resolve(item: AppAdapter.Item): List<Video.Server> = coroutineScope {
        val now = System.currentTimeMillis()
        val cacheKey = "resolve|${item.toString()}"

        // Check fresh cache first
        val freshCache = resolveCache[cacheKey]?.takeIf { now - it.timestamp < RESOLVE_TTL_MS }
        if (freshCache != null && freshCache.value.isNotEmpty()) {
            return@coroutineScope freshCache.value
        }

        // Check negative cache
        if (negativeResolveCache[cacheKey]?.let { now - it < NEGATIVE_TTL_MS } == true) return@coroutineScope emptyList()

        // Also return stale cache if available (even if expired) while revalidating
        val staleCache = resolveCache[cacheKey]?.value ?: emptyList()

        val servers = adapters.values.filter { isEligible(it.name, now) }.map { adapter ->
            async {
                resolverLimit.withPermit {
                    try {
                        val validCandidates = withTimeoutOrNull(RESOLVE_TIMEOUT_MS) {
                            val candidates = adapter.resolve(item)
                            // Reliability Probe: test each candidate
                            candidates.filter { server ->
                                validateServer(adapter.name, server)
                            }
                        }
                        validCandidates ?: run {
                            handleProviderError(adapter.name, java.util.concurrent.TimeoutException("Resolve timed out after $RESOLVE_TIMEOUT_MS ms"))
                            emptyList()
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        handleProviderError(adapter.name, e)
                        emptyList<Video.Server>()
                    }
                }
            }
        }.awaitAll().flatten()
            .distinctBy { it.src }
            .sortedWith(compareByDescending<Video.Server> { ReaderReliability.confidence(it) }
                .thenByDescending { it.name.contains("1080", true) || it.name.contains("FHD", true) }
                .thenByDescending { it.name.contains("VF", true) })

        if (servers.isEmpty()) {
            negativeResolveCache[cacheKey] = now
            if (staleCache.isNotEmpty()) {
                resolveCache[cacheKey] = CacheEntry(staleCache, now)
            }
        } else {
            resolveCache[cacheKey] = CacheEntry(servers, now)
            negativeResolveCache.remove(cacheKey)
        }
        
        servers
    }

    private suspend fun validateServer(adapterName: String, server: Video.Server): Boolean {
        // Real VideoValidator probe
        val result = withContext(Dispatchers.IO) { VideoValidator.validate(server) }
        if (result.isValid) {
            ReaderReliability.recordSuccess(server, -1)
        } else {
            ReaderReliability.recordFailure(server, result.reason)
            if (result.blocked) {
                // Surface-level block signal: mark provider degraded without killing all readers.
                handleProviderError(adapterName, IllegalStateException(result.reason ?: "validation failed"))
            }
        }
        return result.isValid
    }

    private fun recordSuccess(name: String) {
        failures.remove(name)
        backoffUntil.remove(name)
        val current = health[name] ?: MediaAdapter.Health(MediaAdapter.Status.HEALTHY)
        health[name] = current.copy(
            status = MediaAdapter.Status.HEALTHY,
            successfulRequests = current.successfulRequests + 1,
            totalRequests = current.totalRequests + 1,
            lastCheckedAt = System.currentTimeMillis()
        )
    }

    private fun handleProviderError(name: String, e: Exception) {
        val message = e.message.orEmpty()
        val isBlocking = message.contains("captcha", true) || message.contains("403") || message.contains("429") || message.contains("Cloudflare", true)

        val failCount = (failures[name] ?: 0) + 1
        failures[name] = failCount

        val backoff = if (isBlocking) {
            MAX_BACKOFF_MS
        } else {
            (TimeUnit.SECONDS.toMillis(1) * (1 shl (failCount - 1))).coerceAtMost(MAX_BACKOFF_MS)
        }

        backoffUntil[name] = System.currentTimeMillis() + backoff
        val current = health[name] ?: MediaAdapter.Health(MediaAdapter.Status.HEALTHY)
        health[name] = current.copy(
            status = if (isBlocking) MediaAdapter.Status.BLOCKED else MediaAdapter.Status.DEGRADED,
            lastError = message,
            totalRequests = current.totalRequests + 1,
            lastCheckedAt = System.currentTimeMillis()
        )
    }

    /** Starts background revalidation of cached resolve entries every 30 s. Idempotent. */
    suspend fun startBackgroundRevalidation(scope: CoroutineScope = GlobalScope) {
        revalidationLock.withLock {
            if (revalidationCoroutine?.isActive == true) return@withLock
            revalidationCoroutine = scope.launch {
                while (isActive) {
                    try {
                        delay(30_000L)
                        revalidateAll()
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { /* swallow */ }
                }
            }
        }
    }

    /** Stops background revalidation. */
    suspend fun stopBackgroundRevalidation() {
        revalidationLock.withLock { revalidationCoroutine?.cancel(); revalidationCoroutine = null }
    }

    /** Re-evaluates every cached resolve entry; drops dead entries, refreshes live ones. */
    private suspend fun revalidateAll() = coroutineScope {
        val now = System.currentTimeMillis()
        for ((key, entry) in resolveCache.toMap()) {
            val age = now - entry.timestamp
            if (age >= RESOLVE_TTL_MS && age < RESOLVE_TTL_MS * 2) {
                // Stale but not expired: probe in the background without blocking callers.
                val items = entry.value
                val stillValid = items.filter { server ->
                    now - ReaderReliability.stateOf(server).lastCheckedAt > RESOLVE_TTL_MS
                }
                stillValid.forEach { server ->
                    launch(Dispatchers.IO) {
                        val result = VideoValidator.validate(server)
                        if (result.isValid) {
                            ReaderReliability.recordSuccess(server, -1)
                        } else {
                            ReaderReliability.recordFailure(server, result.reason)
                            if (result.blocked) {
                                resolveCache.remove(key)
                            }
                        }
                    }
                }
            }
        }
    }

    /** Admin-facing snapshot of every registered source. */
    fun getAdminMetrics(): List<AdminMetrics> = adapters.values.map { adapter ->
        val h = health[adapter.name] ?: MediaAdapter.Health(MediaAdapter.Status.HEALTHY)
        AdminMetrics(
            name = adapter.name,
            status = h.status,
            latencyMs = h.latencyMs,
            lastError = h.lastError,
            successfulRequests = h.successfulRequests,
            totalRequests = h.totalRequests,
            reliabilityScore = h.totalRequests.takeIf { it > 0 }?.let { h.successfulRequests.toDouble() / it } ?: 0.0,
            backoffUntilMs = backoffUntil[adapter.name] ?: 0L,
            lastCheckedAt = h.lastCheckedAt,
        )
    }

    fun getAdapterHealth(): Map<String, MediaAdapter.Health> = health.toMap()

    fun getStatus(name: String): MediaAdapter.Status = health[name]?.status ?: MediaAdapter.Status.HEALTHY

    fun probeCount(): Long = ReaderReliability.probeCount()
}
