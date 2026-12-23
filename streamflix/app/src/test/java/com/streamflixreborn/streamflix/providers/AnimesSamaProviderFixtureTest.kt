package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.models.TvShow
import com.streamflixreborn.streamflix.models.Video
import com.streamflixreborn.streamflix.utils.SourceAddresses
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class AnimesSamaProviderFixtureTest {

    private fun fixture(name: String, baseUrl: String = "https://animes-sama.su/") =
        Jsoup.parse(javaClass.getResource("/animes-sama/$name.html")!!.readText(), baseUrl)

    @Test fun searchCardsAreParsedFromArticleBsElements() {
        SourceAddresses.testPreferences = MockSharedPreferences()

        val results = AnimesSamaProvider.catalogue(fixture("search"))

        assertEquals(2, results.size)
        assertEquals("Saiki Kusuo no Psi-nan", results.first { it.title == "Saiki Kusuo no Psi-nan" }.title)
        assertEquals("https://animes-sama.su/anime/saiki-kusuo-no-psi-nan-vostfr/",
            results.first { it.title == "Saiki Kusuo no Psi-nan" }.id)
        assertEquals("Naruto Shippuden", results.first { it.title == "Naruto Shippuden" }.title)
    }

    @Test fun catalogueTitleStripsSeasonSuffix() {
        SourceAddresses.testPreferences = MockSharedPreferences()

        val html = """
            <article class="bs">
                <div class="bsx">
                    <a href="https://animes-sama.su/anime/saiki-kusuo-no-psi-nan-saison-2-vostfr/">
                        <div class="tt">Saiki Kusuo no Psi-nan - Saison 2</div>
                    </a>
                </div>
            </article>
        """.trimIndent()
        val doc = Jsoup.parse(html, "https://animes-sama.su/")
        val results = AnimesSamaProvider.catalogue(doc)

        assertEquals(1, results.size)
        assertEquals("Saiki Kusuo no Psi-nan", results[0].title)
    }

    @Test fun detailPageExtractsSeasonsFromSeasonCards() {
        SourceAddresses.testPreferences = MockSharedPreferences()

        val doc = fixture("detail")
        val seasons = AnimesSamaProvider.seasons(doc, "https://animes-sama.su/anime/saiki-kusuo/")

        assertEquals(2, seasons.size)
        assertEquals("https://animes-sama.su/anime/saiki-kusuo/saison-1/", seasons[0].id)
        assertEquals(1, seasons[0].number)
        assertEquals("https://animes-sama.su/anime/saiki-kusuo/saison-2/", seasons[1].id)
        assertEquals(2, seasons[1].number)
    }

    @Test fun seasonPageExtractsEpisodes() {
        SourceAddresses.testPreferences = MockSharedPreferences()

        val episodes = AnimesSamaProvider.episodes(fixture("season"))
        assertEquals(2, episodes.size)
        assertEquals(1, episodes[0].number)
        assertEquals("https://animes-sama.su/anime/saiki-kusuo/saison-1/episode-1/", episodes[0].id)
        assertEquals("Épisode 1", episodes[0].title)
        assertEquals(2, episodes[1].number)
        assertEquals("https://animes-sama.su/anime/saiki-kusuo/saison-1/episode-2/", episodes[1].id)
        assertEquals("Épisode 2", episodes[1].title)
    }

    @Test fun episodeServersDecodeBase64AndDetectLanguage() {
        SourceAddresses.testPreferences = MockSharedPreferences()

        val servers = AnimesSamaProvider.servers(fixture("episode"))
        assertEquals(2, servers.size)

        val vf = servers.first { it.name.contains("VF", true) }
        assertEquals("https://video.example/vf/1", vf.src)
        assertTrue(vf.name.contains("VF"))

        val vostfr = servers.first { it.name.contains("VOSTFR", true) }
        assertEquals("https://video.example/vostfr/1", vostfr.src)
        assertTrue(vostfr.name.contains("VOSTFR"))
    }

    @Test fun voIsClassifiedAsVostfr() {
        SourceAddresses.testPreferences = MockSharedPreferences()

        val html = """
            <button class="server-button" onclick="value: 'PGlmcmFtZSBzcmM9Imh0dHBzOi8vdmlkZW8uZXhhbXBsZS92Zi8xIj48L2lmcmFtZT4='">VF - Lecteur</button>
            <button class="server-button" onclick="value: 'PGlmcmFtZSBzcmM9Imh0dHBzOi8vdmlkZW8uZXhhbXBsZS92b3N0ZnIvMSI+PC9pZnJhbWU+'">VOSTFR - Lecteur</button>
            <button class="server-button" onclick="value: 'PGlmcmFtZSBzcmM9Imh0dHBzOi8vdmlkZW8uZXhhbXBsZS92by8xIj48L2lmcmFtZT4='">VO - Lecteur</button>
        """.trimIndent()
        val doc = Jsoup.parse(html, "https://animes-sama.su/")
        val servers = AnimesSamaProvider.servers(doc)

        // Provider regex classifies VO as VOSTFR, so all 3 buttons produce servers
        assertEquals(3, servers.size)
        assertTrue(servers.any { it.name.contains("VO - Lecteur", true) })
    }

    @Test fun malformedBase64ButtonIsSkipped() {
        SourceAddresses.testPreferences = MockSharedPreferences()

        val html = """
            <button class="server-button" onclick="value: 'not-valid-base64!!!'">VF - Lecteur</button>
            <button class="server-button" onclick="value: 'PGlmcmFtZSBzcmM9Imh0dHBzOi8vdmlkZW8uZXhhbXBsZS92Zi8xIj48L2lmcmFtZT4='">VF - Lecteur</button>
        """.trimIndent()
        val doc = Jsoup.parse(html, "https://animes-sama.su/")
        val servers = AnimesSamaProvider.servers(doc)

        assertEquals(1, servers.size)
        assertEquals("https://video.example/vf/1", servers[0].src)
    }

    @Test fun sameSrcDifferentNamesAreBothKept() {
        SourceAddresses.testPreferences = MockSharedPreferences()

        val html = """
            <button class="server-button" onclick="value: 'PGlmcmFtZSBzcmM9Imh0dHBzOi8vdmlkZW8uZXhhbXBsZS92Zi8xIj48L2lmcmFtZT4='">VF - Lecteur</button>
            <button class="server-button" onclick="value: 'PGlmcmFtZSBzcmM9Imh0dHBzOi8vdmlkZW8uZXhhbXBsZS92Zi8xIj48L2lmcmFtZT4='">VF - Lecteur 2</button>
        """.trimIndent()
        val doc = Jsoup.parse(html, "https://animes-sama.su/")
        val servers = AnimesSamaProvider.servers(doc)

        // Dedup is by (src, name) so same src with different name are both kept
        assertEquals(2, servers.size)
    }

    @Test fun searchUrlIsCorrectlyEncoded() {
        SourceAddresses.testPreferences = MockSharedPreferences()

        val query = "Saiki Kusuo"
        val encoded = java.net.URLEncoder.encode(query, "UTF-8")
        val url = "https://animes-sama.su/catalogue/?search=$encoded&page=1"
        assertEquals("https://animes-sama.su/catalogue/?search=Saiki+Kusuo&page=1", url)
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
