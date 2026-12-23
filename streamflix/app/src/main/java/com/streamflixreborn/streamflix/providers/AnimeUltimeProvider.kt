package com.streamflixreborn.streamflix.providers

import com.google.gson.JsonParser
import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.models.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.nodes.Document
import java.util.concurrent.TimeUnit

object AnimeUltimeProvider : TvSamaAnimeProvider("Anime-Ultime", "https://v5.anime-ultime.net/") {
    private val api by lazy { OkHttpClient.Builder().dns(com.streamflixreborn.streamflix.utils.DnsResolver.doh).addInterceptor(com.streamflixreborn.streamflix.utils.SourceAddresses.interceptor).connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS).callTimeout(12, TimeUnit.SECONDS).build() }

    private suspend fun post(path: String, fields: Map<String, String>) = withContext(Dispatchers.IO) {
        val form = FormBody.Builder().apply { fields.forEach { (key, value) -> add(key, value) } }.build()
        api.newCall(Request.Builder().url(absolute(path)).post(form)
            .header("User-Agent", USER_AGENT).header("Referer", baseUrl)
            .header("X-Requested-With", "XMLHttpRequest").build()).execute().use { response ->
            check(response.isSuccessful) { "Anime-Ultime : HTTP ${response.code}" }
            JsonParser.parseString(response.body?.string().orEmpty())
        }
    }

    internal fun catalogue(doc: Document): List<TvShow> = doc.select("li").mapNotNull { card ->
        val link = card.selectFirst("a[href$=-streaming.html]") ?: return@mapNotNull null
        val title = card.selectFirst("img[alt]")?.attr("alt")?.takeIf { it.isNotBlank() }
            ?: return@mapNotNull null
        TvShow(link.absUrl("href"), title, poster = poster(card))
    }.distinctBy { it.id }

    override suspend fun getTvShows(page: Int) = if (page == 1) catalogue(document(baseUrl)) else emptyList()
    override suspend fun search(query: String, page: Int): List<AppAdapter.Item> {
        if (page != 1 || query.length < 2) return emptyList()
        return post("MenuSearch.html", mapOf("search" to query)).asJsonArray.mapNotNull { value ->
            val item = value.asJsonObject
            if (item.get("format")?.asString != "Episode") return@mapNotNull null
            TvShow(absolute(item.get("url").asString), item.get("title").asString,
                poster = item.get("img_url")?.asString)
        }
    }

    internal fun episodes(doc: Document): List<Episode> = doc.select("li.file a[href]").mapNotNull { a ->
        val url = a.absUrl("href")
        if (a.attr("href").isBlank()) return@mapNotNull null
        val number = Regex("(?i)-(?:Episode|Film|OAV|OVA|Special)-([0-9]+)-").find(url)?.groupValues?.get(1)?.toIntOrNull()
            ?: return@mapNotNull null
        val kind = Regex("(?i)-(Episode|Film|OAV|OVA|Special)-").find(url)?.groupValues?.get(1).orEmpty()
        val language = if (url.contains("-vostfr-", true)) "VOSTFR" else if (url.contains("-vf-", true)) "VF" else ""
        Episode(url, number, title = "${if (kind.equals("Film", true)) "Film" else if (kind.equals("Episode", true)) "Épisode" else kind.uppercase()} $number $language")
    }.distinctBy { it.id }.sortedBy { it.number }

    override suspend fun getTvShow(id: String): TvShow {
        val doc = document(id)
        val title = doc.selectFirst("h1")?.ownText().orEmpty()
            .replace(Regex("(?i)\\s+(vostfr|vf)$"), "").trim()
        return details(id, doc, listOf(Season(id, 1, "Épisodes", episodes = episodes(doc))))
            .copy(title = title, poster = doc.selectFirst("img[title][src*=anime-ultime.net]")?.absUrl("src"))
    }
    override suspend fun getEpisodesBySeason(seasonId: String) = episodes(document(seasonId))

    override suspend fun getServers(id: String, videoType: Video.Type): List<Video.Server> {
        val player = document(id).selectFirst(".AUVideoPlayer[data-serie][data-focus]")
            ?: error("Anime-Ultime : lecteur absent")
        val data = post("VideoPlayer.html", mapOf("idfile" to "0", "idserie" to player.attr("data-serie"),
            "focusFile" to player.attr("data-focus"))).asJsonObject
        check(data.get("idfile")?.asString == player.attr("data-focus")) { "Anime-Ultime : épisode incorrect" }
        val language = if (id.contains("-vostfr-", true)) "VOSTFR" else if (id.contains("-vf-", true)) "VF" else ""
        return data.getAsJsonArray("formats").mapNotNull { quality ->
            val url = data.getAsJsonObject(quality.asString)?.getAsJsonObject("mp4")?.get("url")?.asString
                ?: return@mapNotNull null
            Video.Server(id + "#" + quality.asString, "Anime-Ultime ${quality.asString} $language", url)
        }
    }
    override suspend fun getVideo(server: Video.Server) = Video(server.src,
        headers = mapOf("Referer" to baseUrl, "User-Agent" to USER_AGENT))
}
