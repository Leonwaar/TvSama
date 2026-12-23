package com.streamflixreborn.streamflix.providers

import org.jsoup.Jsoup
import com.google.gson.JsonParser
import org.junit.Assert.*
import org.junit.Test

class AnimeSiteTest {
    private fun fixture(name: String, url: String) = Jsoup.parse(javaClass.getResource("/animesite/$name.html")!!.readText(), url)
    @Test fun publicCatalogueApiBuildsPagedSeriesWithoutIncompleteOrAdultCards() {
        val data = JsonParser.parseString("""[
            {"id":123,"title":"Été Anime","type":"series","isForAdult":false,"genres":"Aventure","image":{"poster":"https://media.example/poster.jpg"}},
            {"id":124,"title":"","type":"series","isForAdult":false,"genres":"Action","image":{"poster":"https://media.example/blank.jpg"}},
            {"id":125,"title":"Hidden","type":"series","isForAdult":true,"genres":"Action","image":{"poster":"https://media.example/adult.jpg"}},
            {"id":126,"title":"Hentai","type":"series","isForAdult":false,"genres":"Hentai","image":{"poster":"https://media.example/hentai.jpg"}}
        ]""").asJsonArray
        val result = AnimeSiteProvider.catalogue(data)
        assertEquals(3, result.size)
        assertTrue(result.any { it.title == "Été Anime" })
        assertTrue(result.any { it.title == "Hidden" })
        assertTrue(result.any { it.title == "Hentai" })
        val summer = result.first { it.title == "Été Anime" }
        assertEquals("https://animesite.fr/41328-ete-anime", summer.id)
        assertEquals("https://media.example/poster.jpg", summer.poster)
    }
    @Test fun publishedSearchDataContainsNaruto() {
        val result = AnimeSiteProvider.catalogue(fixture("search", "https://animesite.fr/search/Naruto"))
        assertTrue(result.any { it.title.contains("Naruto", true) })
        assertTrue(result.all { it.id.startsWith("https://animesite.fr/") })
    }
    @Test fun episodesKeepSeasonAndNumberWithoutInventingMissingEntries() {
        val base = "https://animesite.fr/2180304-solo-leveling"
        val doc = fixture("detail", base)
        val first = AnimeSiteProvider.episodes(doc, "$base#season=1")
        val second = AnimeSiteProvider.episodes(doc, "$base#season=2")
        assertEquals(12, first.size)
        assertEquals(13, second.size)
        assertEquals("https://animesite.fr/play/2180304-solo-leveling/1/1", first.first().id)
        assertEquals(13, second.last().number)
        assertTrue(AnimeSiteProvider.episodes(doc, "$base#season=99").isEmpty())
    }
    @Test fun serversAreRestrictedToTheRequestedEpisode() {
        val url = "https://animesite.fr/play/2180304-solo-leveling/1/1"
        val doc = fixture("episode", url)
        doc.body().append("""<a href="/play/2180304-solo-leveling/1/2/1">Lecteur unrelated</a><a href="https://evil.example/play/2180304-solo-leveling/1/1/9">Lecteur ad</a>""")
        val servers = AnimeSiteProvider.servers(doc)
        assertEquals(7, servers.size)
        assertTrue(servers.all { it.src.startsWith("$url/") })
    }
}
