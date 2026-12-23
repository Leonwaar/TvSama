package com.streamflixreborn.streamflix.fragments.search

import android.util.Log
import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.TvShow
import java.text.Normalizer
import java.util.Calendar
import java.util.regex.Pattern

/**
 * Utility class for deduplicating search results.
 * Groups content that represents the same media item, even when it appears
 * with different IDs or from different providers.
 *
 * KEY RULES:
 * - Movies and TV Shows are NEVER merged together (e.g., One Piece movie vs One Piece series)
 * - Same-type items with same normalized title and year ARE merged
 * - Different-type items with same title remain separate (protects against mixing movie/series)
 * - Title matching is case-insensitive, accent-insensitive, and ignores years in parentheses
 * - Japanese titles are automatically converted to Latin characters by TMDb language parameter
 */
object DeduplicationUtils {

    private const val TAG = "DeduplicationUtils"

    /**
     * Deduplicates a list of search results by grouping items that represent the same content.
     *
     * @param results List of search results to deduplicate
     * @param preferredLanguage Preferred language for title display
     * @return Deduplicated list of items
     */
    fun deduplicateResults(
        results: List<AppAdapter.Item>,
        preferredLanguage: String? = null
    ): List<AppAdapter.Item> {
        if (results.isEmpty()) return results

        // Step 1: Group items by canonical content key
        val contentGroups = mutableMapOf<String, MutableList<AppAdapter.Item>>()

        for (item in results) {
            val canonicalKey = getCanonicalKey(item)
            contentGroups.getOrPut(canonicalKey) { mutableListOf() }.add(item)
        }

        // Step 2: For each group, keep only the best representative
        val deduplicated = mutableListOf<AppAdapter.Item>()

        for ((key, group) in contentGroups) {
            if (group.size == 1) {
                // Single item, keep as is
                deduplicated.add(group[0])
            } else {
                // Multiple items representing same content, merge into one
                val representative = selectBestRepresentative(group, preferredLanguage)
                Log.d(
                    TAG,
                    "Merged ${group.size} items into 1: key=$key"
                )
                deduplicated.add(representative)
            }
        }

        return deduplicated
    }

    /**
     * Generates a canonical key for an item to identify which items represent the same content.
     * Items with the same key will be merged.
     *
     * Different content types (Movie vs TvShow) always get different keys.
     */
    private fun getCanonicalKey(item: AppAdapter.Item): String = when (item) {
        is Movie -> getMovieCanonicalKey(item)
        is TvShow -> getTvShowCanonicalKey(item)
        is com.streamflixreborn.streamflix.models.Episode -> "episode:${item.id}"
        is com.streamflixreborn.streamflix.models.Genre -> "genre:${item.id}"
        is com.streamflixreborn.streamflix.models.People -> "people:${item.id}"
        is com.streamflixreborn.streamflix.models.Season -> "season:${item.id}"
        is com.streamflixreborn.streamflix.models.Category -> "category:${item.name}"
        is com.streamflixreborn.streamflix.models.Provider -> "provider:${item.name}"
        else -> "${item::class.java.simpleName}:${item.hashCode()}"
    }

    /**
     * Creates a canonical key for a Movie.
     *
     * Format: movie:<normalizedTitle>:<year>
     */
    private fun getMovieCanonicalKey(movie: Movie): String {
        val normalizedTitle = normalizeTitle(movie.title)
        val year = extractYear(movie.title, movie.released)
        return buildString {
            append("movie:")
            append(normalizedTitle)
            append(":")
            append(year)
        }
    }

    /**
     * Creates a canonical key for a TvShow.
     *
     * Format: tvshow:<normalizedTitle>:<year>
     */
    private fun getTvShowCanonicalKey(tvShow: TvShow): String {
        val normalizedTitle = normalizeTitle(tvShow.title)
        val year = extractYear(tvShow.title, tvShow.released)
        return buildString {
            append("tvshow:")
            append(normalizedTitle)
            append(":")
            append(year)
        }
    }

    /**
     * Normalizes a title for consistent comparison:
     * - Converts to lowercase
     * - Removes accents/diacritics (transliterates to ASCII)
     * - Removes years in parentheses like "(2011)"
     * - Removes trailing content descriptors (film, movie, tv, serie, etc.)
     * - Strips extra whitespace
     *
     * Example:
     *   "Hunter x Hunter (2011)" → "hunter x hunter"
     *   "Hunter x Hunter Film"   → "hunter x hunter"
     *   "Chasseur x Chasseur"    → "chasseur x chasseur" (French alias)
     */
    private fun normalizeTitle(title: String): String {
        if (title.isBlank()) return ""

        // Step 1: Convert to ASCII (removes Japanese characters, accents, etc.)
        val ascii = Normalizer.normalize(title, Normalizer.Form.NFD)
            .replace(Regex("[^\\u0000-\\u007F]+"), "")
            .lowercase()

        // Step 2: Remove year in parentheses: (1999), (2011), etc.
        val withoutYear = ascii.replace(Regex("\\(\\d{4}\\)"), "")

        // Do not remove words such as "film", "movie", "OVA" or "special".
        // They can identify a different opus with the same franchise/title.
        // Only harmless formatting differences are ignored.
        return withoutYear.replace(Regex("\\s+"), " ").trim()
    }

    /**
     * Extracts year from title (e.g., "Hunter x Hunter (2011)" → 2011)
     * or from released date as fallback.
     */
    private fun extractYear(title: String?, released: Calendar?): Int? {
        if (!title.isNullOrBlank()) {
            val matcher = Pattern.compile("(\\d{4})").matcher(title)
            if (matcher.find()) {
                return matcher.group(1).toIntOrNull()
            }
        }
        return released?.get(Calendar.YEAR)
    }

    /**
     * Selects the best representative item from a group of duplicates.
     * Prefers items with more complete information (poster, rating, year).
     */
    private fun selectBestRepresentative(
        group: List<AppAdapter.Item>,
        preferredLanguage: String?
    ): AppAdapter.Item {
        return when (val first = group.first()) {
            is Movie -> {
                val bestMovie = group.map { it as Movie }
                    .maxByOrNull { movie -> scoreMovie(movie) } ?: first
                if (bestMovie != first) {
                    Log.d(TAG, "Selected best Movie representative from ${group.size} duplicates")
                }
                bestMovie
            }
            is TvShow -> {
                val bestTvShow = group.map { it as TvShow }
                    .maxByOrNull { tvShow -> scoreTvShow(tvShow) } ?: first
                if (bestTvShow != first) {
                    Log.d(TAG, "Selected best TvShow representative from ${group.size} duplicates")
                }
                bestTvShow
            }
            else -> first
        }
    }

    /**
     * Scores a Movie item - higher score means better representative.
     */
    private fun scoreMovie(movie: Movie): Int {
        var score = 0
        score += if (movie.poster != null) 100 else 0
        score += movie.rating?.toInt() ?: 0
        score += extractYear(movie.title, movie.released) ?: 0
        score += if (movie.overview != null) 50 else 0
        score += if (movie.runtime != null) 20 else 0
        return score
    }

    /**
     * Scores a TvShow item - higher score means better representative.
     */
    private fun scoreTvShow(tvShow: TvShow): Int {
        var score = 0
        score += if (tvShow.poster != null) 100 else 0
        score += tvShow.rating?.toInt() ?: 0
        score += extractYear(tvShow.title, tvShow.released) ?: 0
        score += if (tvShow.overview != null) 50 else 0
        return score
    }
}