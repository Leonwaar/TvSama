package com.streamflixreborn.streamflix.providers

import org.junit.Assert.*
import org.junit.Test

/** FRAnime's catalogue is read as a stream into compact entries; positions address the player API. */
class FrAnimeCatalogueTest {
    private val json = """[
      {"id":11,"title":"Naruto","titleO":"Naruto","titles":{"en":"Naruto","ja":"ナルト","x":null},"format":"Série",
       "affiche":"https://img.example/n.jpg","banner":"","description":"Ninja","note":8.1,"tags":["action",{"a":1}],
       "saisons":[{"title":"Saison 1","episodes":[
          {"title":"Épisode 1","lang":{"vf":{"lecteurs":["sibnet","telechargement","vidmoly"]},"vo":{"lecteurs":[]}},"extra":{"a":[1,2]}},
          {"title":"Épisode 2","lang":{"vo":{"lecteurs":["sendvid"]}}},
          {"title":"Épisode 3","lang":{}}]},
         {"title":"Film","episodes":[]}]},
      {"id":"12","titleO":"One Piece Film Red","format":"Film","saisons":[]}
    ]"""

    @Test fun entriesKeepTitlesSeasonsAndPlayerPositions() {
        val entries = FrAnimeProvider.parseCatalogue(java.io.StringReader(json))
        assertEquals(listOf("11", "12"), entries.map { it.id })
        val naruto = entries[0]
        assertEquals(listOf("Naruto", "ナルト"), naruto.titles)
        assertEquals("https://img.example/n.jpg", naruto.poster)
        assertTrue(naruto.searchText.contains("ナルト"))
        assertEquals(listOf("sibnet", "telechargement", "vidmoly"), naruto.seasons[0].episodes[0].vf)
        assertEquals(3, naruto.seasons[0].episodes.size)

        val seasons = FrAnimeProvider.seasons(naruto, "https://franime.fr/anime/11")
        assertEquals(listOf(1, 2), seasons.map { it.number })
        // Episode 3 has no player: no episode, but the following indices are unchanged.
        assertEquals(listOf("https://franime.fr/anime/11#season=0&episode=0&lang=vf", "https://franime.fr/anime/11#season=0&episode=1&lang=vo"),
            seasons[0].episodes.map { it.id })
        assertEquals(listOf("Épisode 1 VF", "Épisode 2 VOSTFR"), seasons[0].episodes.map { it.title })
        assertEquals("Film", entries[1].format)
    }

    @Test fun repeatedPlayerNamesAreShared() {
        val entries = FrAnimeProvider.parseCatalogue(java.io.StringReader(
            """[{"id":1,"saisons":[{"episodes":[{"lang":{"vf":{"lecteurs":["sibnet"]}}},{"lang":{"vf":{"lecteurs":["sibnet"]}}}]}]}]"""))
        val (first, second) = entries[0].seasons[0].episodes
        assertSame(first.vf[0], second.vf[0])
    }
}
