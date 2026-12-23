package com.streamflixreborn.streamflix.adapters.core

import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.TvShow
import com.streamflixreborn.streamflix.models.Video
import com.streamflixreborn.streamflix.providers.Provider
import kotlinx.coroutines.withTimeoutOrNull

/** Standard wrapper for legacy Providers to support robust matching and reliability. */
open class BaseMediaAdapter(private val provider: Provider) : MediaAdapter {
    override val name: String get() = provider.name

    private var metrics = MediaAdapter.Health(MediaAdapter.Status.HEALTHY)

    override suspend fun search(query: String, canonicalIds: List<String>, titles: List<String>): List<AppAdapter.Item> {
        metrics = metrics.copy(totalRequests = metrics.totalRequests + 1)
        val started = System.currentTimeMillis()
        
        try {
            // 1. Attempt search with query and aliases, preferring the new signature
            val searchTerms = (listOf(query) + titles).filter { it.isNotBlank() }.distinct()
            val rawResults = searchTerms.flatMap { term ->
                try {
                    if (provider is com.streamflixreborn.streamflix.providers.AnimeSamaProvider) {
                        provider.search(term, canonicalIds, titles, 1)
                    } else {
                        provider.search(term, 1)
                    }
                } catch (e: Exception) { emptyList() }
            }.distinctBy { it.toString() }

            // 2. Filter and Match results
            val matched = rawResults.filter { item ->
                when (item) {
                    is Movie -> matches(item, query, titles)
                    is TvShow -> matches(item, query, titles)
                    else -> false
                }
            }

            metrics = metrics.copy(
                successfulRequests = metrics.successfulRequests + 1,
                latencyMs = System.currentTimeMillis() - started,
                lastCheckedAt = System.currentTimeMillis()
            )
            return matched
        } catch (e: Exception) {
            metrics = metrics.copy(lastError = e.message, lastCheckedAt = System.currentTimeMillis())
            throw e
        }
    }

    override suspend fun resolve(item: AppAdapter.Item): List<Video.Server> {
        val started = System.currentTimeMillis()
        try {
            val servers = provider.resolve(item)
            metrics = metrics.copy(latencyMs = System.currentTimeMillis() - started)
            return servers
        } catch (e: Exception) {
            metrics = metrics.copy(lastError = e.message)
            throw e
        }
    }

    override suspend fun health(): MediaAdapter.Health = metrics

    /** Similarity-based matching with threshold rejection. */
    private fun matches(item: AppAdapter.Item, query: String, aliases: List<String>): Boolean {
        val itemTitle = when (item) {
            is Movie -> item.title
            is TvShow -> item.title
            else -> return false
        }
        
        val itemYear = when (item) {
            is Movie -> item.released?.get(java.util.Calendar.YEAR)
            is TvShow -> item.released?.get(java.util.Calendar.YEAR)
            else -> null
        }

        // Use AdapterMatching.decide for robust matching (normalization, Levenshtein, year ±1 tolerance).
        val fiche = com.streamflixreborn.streamflix.models.StreamflixAnime(
            title = query,
            tag = "Série",
            year = itemYear ?: 0,
            episodes = emptyList()
        )
        val candidate = com.streamflixreborn.streamflix.models.StreamflixAnime(
            title = itemTitle,
            tag = "Série",
            year = itemYear ?: 0,
            episodes = emptyList()
        )

        return AdapterMatching.decide(fiche, candidate).accepted ||
            aliases.any { alias ->
                val aliasFiche = com.streamflixreborn.streamflix.models.StreamflixAnime(
                    title = alias,
                    tag = "Série",
                    year = itemYear ?: 0,
                    episodes = emptyList()
                )
                AdapterMatching.decide(aliasFiche, candidate).accepted
            }
    }

}
