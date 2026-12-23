package com.streamflixreborn.streamflix.adapters.core

import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.models.Video

/** Contract for a robust provider adapter. */
interface MediaAdapter {
    val name: String
    
    /** 
     * Search across the provider.
     * @param query User query.
     * @param canonicalIds External IDs (IMDb, TMDB) if known.
     * @param titles List of alternative titles for matching.
     */
    suspend fun search(query: String, canonicalIds: List<String> = emptyList(), titles: List<String> = emptyList()): List<AppAdapter.Item>
    
    /** Resolve an item to its playable readers. */
    suspend fun resolve(item: AppAdapter.Item): List<Video.Server>
    
    /** Get current health metrics. */
    suspend fun health(): Health

    data class Health(
        val status: Status,
        val latencyMs: Long = -1,
        val lastError: String? = null,
        val lastCheckedAt: Long = 0,
        val successfulRequests: Long = 0,
        val totalRequests: Long = 0
    )

    enum class Status { HEALTHY, DEGRADED, BLOCKED }
}
