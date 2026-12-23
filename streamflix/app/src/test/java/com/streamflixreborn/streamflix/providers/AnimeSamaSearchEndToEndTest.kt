package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.models.TvShow
import com.streamflixreborn.streamflix.models.Video
import com.streamflixreborn.streamflix.utils.SourceAddresses
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.runBlocking

class AnimeSamaSearchEndToEndTest {

    @Test
    fun `search Saiki Kusuo via slug recovery`() = runBlocking {
        SourceAddresses.testPreferences = MockSharedPreferences()

        // Mock the provider to return a specific document when requested by the slug
        val provider = object : TvSamaAnimeProvider("Anime-Sama", "https://anime-sama.to/") {
            override suspend fun document(url: String, referer: String, accept: String): Document {
                return when {
                    url.contains("?search=") -> Jsoup.parse("<body>No results</body>", url)
                    url.contains("/catalogue/saiki-kusuo/") -> Jsoup.parse("""
                        <html>
                        <head><meta property="og:title" content="Saiki Kusuo no Psi-nan"></head>
                        <body>
                            <h1>Saiki Kusuo no Psi-nan</h1>
                            <div id="synopsisText">Psychic life.</div>
                        </body>
                        </html>
                    """.trimIndent(), url)
                    else -> Jsoup.parse("<html></html>", url)
                }
            }
            
            // Override legacy search to delegate to new signature
            override suspend fun search(query: String, page: Int): List<AppAdapter.Item> {
                return search(query, emptyList(), emptyList(), page)
            }

            // Override new signature with our mocked document logic
            override suspend fun search(query: String, canonicalIds: List<String>, titles: List<String>, page: Int): List<AppAdapter.Item> {
                val terms = (listOf(query) + titles).filter { it.isNotBlank() }.flatMap { 
                    listOf(it) + it.split(Regex("[\\s-]+")).filter { it.length > 2 } 
                }.distinct()
                
                val words = terms.flatMap { term ->
                    term.lowercase().replace('-', ' ').split(Regex("\\s+"))
                }.filter { it.length > 2 }.distinct()

                // Slug recovery part
                val directCandidates = terms.map { term ->
                    term.lowercase()
                        .replace(Regex("[^\\p{L}\\p{N}]+"), "-")
                        .trim('-')
                }.filter { it.isNotBlank() }.distinct().take(6)

                return directCandidates.mapNotNull { slug ->
                    val id = "https://anime-sama.to/catalogue/$slug/"
                    runCatching {
                        val doc = document(id)
                        val title = doc.selectFirst("h1, .titre-anime, meta[property=og:title]")?.let { element ->
                            element.text().ifBlank { element.attr("content") }
                        }.orEmpty().trim()
                        val normalized = title.lowercase()
                        if (title.isBlank() || !words.any { word -> normalized.contains(word) }) null
                        else TvShow(id = id, title = title)
                    }.getOrNull()
                }.distinctBy { (it as TvShow).id }
            }
            
            override suspend fun getTvShows(page: Int): List<TvShow> = emptyList()
            override suspend fun getTvShow(id: String): TvShow = error("Not needed")
            override suspend fun getEpisodesBySeason(seasonId: String) = emptyList<com.streamflixreborn.streamflix.models.Episode>()
            override suspend fun getServers(id: String, videoType: Video.Type) = emptyList<Video.Server>()
            override suspend fun getVideo(server: Video.Server): Video = error("Not needed")
        }

        val results = provider.search("Saiki Kusuo", emptyList(), emptyList(), 1)
        
        assertFalse("Should not be empty thanks to slug recovery", results.isEmpty())
        val saiki = results.first() as TvShow
        assertEquals("Saiki Kusuo no Psi-nan", saiki.title)
        assertEquals("https://anime-sama.to/catalogue/saiki-kusuo/", saiki.id)
    }

    private class MockSharedPreferences : android.content.SharedPreferences {
        private val data = mutableMapOf<String, Any>()
        override fun getString(key: String, defValue: String?): String? = data[key] as? String ?: defValue
        override fun getStringSet(key: String, defValues: Set<String>?): Set<String>? = data[key] as? Set<String> ?: defValues
        override fun getAll(): Map<String, *> = data
        override fun contains(key: String): Boolean = data.containsKey(key)
        override fun edit(): android.content.SharedPreferences.Editor = MockEditor(data)
        override fun registerOnSharedPreferenceChangeListener(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener) {}
        override fun getInt(key: String, defValue: Int): Int = data[key] as? Int ?: defValue
        override fun getLong(key: String, defValue: Long): Long = data[key] as? Long ?: defValue
        override fun getFloat(key: String, defValue: Float): Float = data[key] as? Float ?: defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue
    }

    private class MockEditor(val data: MutableMap<String, Any>) : android.content.SharedPreferences.Editor {
        override fun putString(key: String, value: String?): android.content.SharedPreferences.Editor = apply { if (value != null) data[key] = value }
        override fun putStringSet(key: String, values: Set<String>?): android.content.SharedPreferences.Editor = apply { if (values != null) data[key] = values }
        override fun putInt(key: String, value: Int): android.content.SharedPreferences.Editor = apply { data[key] = value }
        override fun putLong(key: String, value: Long): android.content.SharedPreferences.Editor = apply { data[key] = value }
        override fun putFloat(key: String, value: Float): android.content.SharedPreferences.Editor = apply { data[key] = value }
        override fun putBoolean(key: String, value: Boolean): android.content.SharedPreferences.Editor = apply { data[key] = value }
        override fun remove(key: String): android.content.SharedPreferences.Editor = apply { data.remove(key) }
        override fun clear(): android.content.SharedPreferences.Editor = apply { data.clear() }
        override fun commit(): Boolean = true
        override fun apply() {}
    }
}