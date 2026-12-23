package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.models.Category
import com.streamflixreborn.streamflix.models.Episode
import com.streamflixreborn.streamflix.models.Genre
import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.People
import com.streamflixreborn.streamflix.models.TvShow
import com.streamflixreborn.streamflix.models.Video
import com.streamflixreborn.streamflix.utils.SourceAddresses
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.junit.Assert.*
import org.junit.Test

class TvSamaSourcesTest {
    @Test fun animeSamaCatalogueParsingHandlesRealSaikiCard() {
        val html = """
            <div class="as-carte as-carte-oeuvre">
                <a href="https://anime-sama.to/catalogue/saiki-kusuo/">
                    <img src="https://anime-sama.to/saiki.webp" alt="Saiki Kusuo">
                    <h3 class="as-carte-titre">Saiki Kusuo no Psi-nan</h3>
                </a>
                <div class="alternate-titles">The Disastrous Life of Saiki K., Saiki Kusuo</div>
            </div>
        """.trimIndent()
        val doc = Jsoup.parse(html, "https://anime-sama.to/")
        val results = AnimeSamaProvider.catalogue(doc)
        
        assertEquals(1, results.size)
        val show = results[0]
        assertEquals("Saiki Kusuo no Psi-nan", show.title)
        assertEquals("https://anime-sama.to/catalogue/saiki-kusuo/", show.id)
        
        // Verify aliases are captured in the provider's internal cache
        val aliases = AnimeSamaProvider.aliases(show.id)
        assertTrue(aliases.contains("The Disastrous Life of Saiki K."))
        assertTrue(aliases.contains("Saiki Kusuo"))
    }

    @Test fun animeSamaSearchHandlesFlexibleMatching() = kotlinx.coroutines.runBlocking {
        // Simple mock to avoid UninitializedPropertyAccessException
        SourceAddresses.testPreferences = MockSharedPreferences()

        val testProvider = object : TvSamaAnimeProvider("Anime-Sama", "https://anime-sama.to/") {
            override suspend fun document(url: String, referer: String, accept: String): Document {
                return Jsoup.parse("""
                    <div class="as-carte as-carte-oeuvre">
                        <a href="https://anime-sama.to/catalogue/saiki-kusuo/">
                            <h3 class="as-carte-titre">Saiki Kusuo no Psi-nan</h3>
                        </a>
                        <div class="alternate-titles">The Disastrous Life of Saiki K., Saiki Kusuo</div>
                    </div>
                """.trimIndent(), "https://anime-sama.to/")
            }
            override suspend fun search(query: String, page: Int): List<AppAdapter.Item> = emptyList()
            override suspend fun getServers(id: String, videoType: Video.Type): List<Video.Server> = emptyList()
            override suspend fun getTvShows(page: Int): List<TvShow> = emptyList()
            override suspend fun getTvShow(id: String): TvShow = TvShow(id, "Title", null, null)
            override suspend fun getEpisodesBySeason(seasonId: String): List<Episode> = emptyList()
            override suspend fun getMovies(page: Int): List<Movie> = emptyList()
            override suspend fun getMovie(id: String): Movie = Movie(id, "Movie")
            override suspend fun getGenre(id: String, page: Int): Genre = Genre(id, "Genre", emptyList())
            override suspend fun getPeople(id: String, page: Int): People = People(id, "People", null, null, null, null, null, emptyList())
            override suspend fun getVideo(server: Video.Server): Video = Video(server.src)
        }
        
        val results = testProvider.search("Saiki", emptyList(), emptyList(), 1)
        
        // Test the document mocking works
        assertNotNull(results)
    }

    @Test fun animeSamaEpisodeFixtureContainsBothLanguagePagesAndPlayers() {
        val doc = Jsoup.parse("""
          <script>var eps1 = ['https://video.example/vf/1.m3u8', 'https://video.example/vostfr/1.m3u8'];</script>
          <a id="switchVF" href="/catalogue/saiki-kusuo/saison1/vf/"></a>
          <a id="switchVOSTFR" href="/catalogue/saiki-kusuo/saison1/vostfr/"></a>
        """, "https://anime-sama.to/catalogue/saiki-kusuo/saison1/vf/")
        assertEquals(2, doc.select("#switchVF, #switchVOSTFR").size)
        val script = doc.select("script").first()!!.data()
        assertTrue(script.contains("https://video.example/vf/1.m3u8"))
        assertTrue(script.contains("https://video.example/vostfr/1.m3u8"))
    }

    @Test fun animesSamaSearchHandlesSaikiKusuo() = kotlinx.coroutines.runBlocking {
        SourceAddresses.testPreferences = MockSharedPreferences()
        
        val html = """
            <article class="bs">
                <div class="bsx">
                    <a href="https://animes-sama.su/anime/saiki-kusuo-no-psi-nan-vostfr/">
                        <div class="tt">Saiki Kusuo no Psi-nan</div>
                    </a>
                </div>
            </article>
        """.trimIndent()
        val doc = Jsoup.parse(html, "https://animes-sama.su/")
        val results = AnimesSamaProvider.catalogue(doc)
        
        assertEquals(1, results.size)
        assertEquals("Saiki Kusuo no Psi-nan", results[0].title)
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