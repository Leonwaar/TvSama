package com.streamflixreborn.streamflix.providers

import org.junit.Test
import java.net.URLEncoder

class AnimesSamaDebugUrlTest {
    @Test
    fun testUrl() {
        val baseUrl = "https://animes-sama.su/"
        val query = "Saiki Kusuo"
        val encodedQuery = URLEncoder.encode(query, "UTF-8")
        val url = "${baseUrl}catalogue/?search=${encodedQuery}&page=1"
        println("URL: $url")
    }
}
