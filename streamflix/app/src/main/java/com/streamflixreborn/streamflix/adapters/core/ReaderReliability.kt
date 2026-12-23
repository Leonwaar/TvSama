package com.streamflixreborn.streamflix.adapters.core

import com.streamflixreborn.streamflix.models.Video
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.ln

/**
 * Per-reader reliability scoring.
 *
 * Each playable reader (a single [Video.Server]) keeps an exponentially weighted
 * success ratio plus the age of its latest validation. The final rank is
 * deterministic and documented in [rank]:
 *
 *   1. Reliability score  (recent success rate, weighted for freshness)
 *   2. Quality            (1080p > 720p > 480p > unknown)
 *   3. Language           (VF first, VOSTFR second, VO last — VF/VOSTFR both accepted)
 *
 * The scoring never hides a reader for being merely unproven: a reader with no
 * history starts at a neutral prior so it can still be offered. Only readers
 * explicitly measured as dead (validation failure) sink to the bottom.
 */
object ReaderReliability {
    internal const val PRIOR_SUCCESS = 0.5
    private const val EWMA_ALPHA = 0.35
    private const val FRESH_WINDOW_MS = 10 * 60_000L // 10 min: a fresh probe counts fully
    private const val STALE_WINDOW_MS = 60 * 60_000L // 1 h: after this, freshness weight is minimal

    /** Recorded state for a single reader URL. */
    data class State(
        val successRate: Double = PRIOR_SUCCESS,
        val samples: Int = 0,
        val lastLatencyMs: Long = -1,
        val lastCheckedAt: Long = 0,
        val lastError: String? = null,
    ) {
        /** Freshness in [0,1]; 1 when just validated, decaying to 0 after STALE_WINDOW_MS. */
        fun freshness(now: Long = System.currentTimeMillis()): Double {
            if (lastCheckedAt == 0L) return 0.0
            val age = (now - lastCheckedAt).coerceAtLeast(0)
            return when {
                age <= FRESH_WINDOW_MS -> 1.0
                age >= STALE_WINDOW_MS -> 0.05
                else -> 1.0 - (age - FRESH_WINDOW_MS).toDouble() / (STALE_WINDOW_MS - FRESH_WINDOW_MS)
            }
        }
    }

    private val states = ConcurrentHashMap<String, State>()
    private val totalProbes = AtomicLong(0)

    /** Identity of a reader is its URL plus language, so the same URL in VF and VOSTFR is scored separately. */
    private fun key(server: Video.Server): String = "${server.src}|${languageOf(server)}"

    fun recordSuccess(server: Video.Server, latencyMs: Long) {
        totalProbes.incrementAndGet()
        states.compute(key(server)) { _, previous ->
            val base = previous ?: State()
            val rate = (1 - EWMA_ALPHA) * base.successRate + EWMA_ALPHA * 1.0
            State(rate.coerceIn(0.0, 1.0), base.samples + 1, latencyMs, System.currentTimeMillis(), null)
        }
    }

    fun recordFailure(server: Video.Server, reason: String?) {
        totalProbes.incrementAndGet()
        states.compute(key(server)) { _, previous ->
            val base = previous ?: State()
            val rate = (1 - EWMA_ALPHA) * base.successRate + EWMA_ALPHA * 0.0
            State(rate.coerceIn(0.0, 1.0), base.samples + 1, base.lastLatencyMs, System.currentTimeMillis(), reason)
        }
    }

    fun stateOf(server: Video.Server): State = states[key(server)] ?: State()

    /** Composite score in [0,1] combining success rate and freshness. Unknown readers keep the prior. */
    fun score(server: Video.Server, now: Long = System.currentTimeMillis()): Double {
        val state = stateOf(server)
        if (state.samples == 0) return PRIOR_SUCCESS
        // Weight the observed rate by how recently we observed it.
        val freshness = state.freshness(now)
        return (state.successRate * (0.5 + 0.5 * freshness)).coerceIn(0.0, 1.0)
    }

    fun probeCount(): Long = totalProbes.get()
    fun snapshot(): Map<String, State> = states.toMap()
    fun clear() { states.clear(); totalProbes.set(0) }

    /** Deterministic final ranking: reliability, then quality, then language preference. */
    fun rank(servers: List<Video.Server>, now: Long = System.currentTimeMillis()): List<Video.Server> =
        servers.sortedWith(
            compareByDescending<Video.Server> { score(it, now) }
                .thenByDescending { qualityRank(it) }
                .thenByDescending { languageRank(it.name) }
        )

    /** 1080p/4K outrank 720p outrank 480p outrank unknown. */
    internal fun qualityRank(server: Video.Server): Int {
        val haystack = (server.name + " " + server.src).lowercase()
        return when {
            Regex("(2160|4k|uhd)").containsMatchIn(haystack) -> 5
            Regex("1080").containsMatchIn(haystack) -> 4
            Regex("720").containsMatchIn(haystack) -> 3
            Regex("480|360").containsMatchIn(haystack) -> 2
            Regex("(?i)\\b(?:hd|full ?hd)\\b").containsMatchIn(haystack) -> 4
            else -> 1
        }
    }

    /** VF (dubbed) ranks above VOSTFR, which ranks above VO-only. */
    internal fun languageRank(name: String): Int = when {
        Regex("(?i)(^|\\W)VF(\\W|$)").containsMatchIn(name) -> 3
        Regex("(?i)VOSTFR|\\bVO\\b|SUBFRENCH|SUBFR").containsMatchIn(name) -> 2
        else -> 1
    }

    /** Extracts the normalized language token used to key readers. */
    internal fun languageOf(server: Video.Server): String = when (languageRank(server.name)) {
        3 -> "VF"
        2 -> "VOSTFR"
        else -> "UNKNOWN"
    }

    /**
     * Reliability of a server expressed as a bounded "confidence" for the admin surface.
     * Combines sample count (more probes → higher confidence) with the observed rate.
     */
    fun confidence(server: Video.Server): Double {
        val state = stateOf(server)
        if (state.samples == 0) return 0.0
        val sampleWeight = (ln(state.samples.toDouble() + 1.0) / ln(11.0)).coerceIn(0.0, 1.0)
        return (state.successRate * sampleWeight).coerceIn(0.0, 1.0)
    }
}
