package com.streamflixreborn.streamflix.providers

import com.google.gson.JsonParser
import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.models.*
import com.streamflixreborn.streamflix.utils.NetworkClient
import com.streamflixreborn.streamflix.utils.SourceAddresses
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.util.concurrent.TimeUnit

/** Dooplay's published catalogue, episode pages and player AJAX, with shared browser sessions. */
open class WordPressStreamingProvider(name: String, address: String) : TvSamaAnimeProvider(name, address) {
    override val animation = false
    private val ajax by lazy { OkHttpClient.Builder().dns(com.streamflixreborn.streamflix.utils.DnsResolver.doh).addInterceptor(SourceAddresses.interceptor).cookieJar(NetworkClient.cookieJar)
        .connectTimeout(6, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).callTimeout(12, TimeUnit.SECONDS).build() }
    internal fun catalogue(doc: Document): List<AppAdapter.Item> = doc.select("article.movies, article.tvshows, .items article, .result-item").mapNotNull { card ->
        val link = card.selectFirst(".data h3 a[href], .title a[href], .poster a[href]") ?: return@mapNotNull null
        val id = link.absUrl("href")
        val title = card.selectFirst(".data h3, .title")?.text()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        when {
            card.hasClass("tvshows") || id.contains("/tvshows/") || id.contains("/series/") -> TvShow(id, title, poster = poster(card))
            card.hasClass("movies") || id.contains("/movies/") || id.contains("/film/") || id.contains("/films/") -> Movie(id, title, poster = poster(card))
            else -> null
        }
    }
    override suspend fun getHome() = listOf(Category(name, catalogue(document(baseUrl))))
    override suspend fun getMovies(page: Int) = catalogue(document(absolute("movies/" + if (page > 1) "page/$page/" else ""))).filterIsInstance<Movie>()
    override suspend fun getTvShows(page: Int) = catalogue(document(absolute("tvshows/" + if (page > 1) "page/$page/" else ""))).filterIsInstance<TvShow>()
    override suspend fun search(query: String, page: Int) = catalogue(document("$baseUrl?s=${query(query)}&paged=$page"))
    override suspend fun getMovie(id: String): Movie {
        val doc = document(id)
        return Movie(id, doc.selectFirst(".sheader .data h1, h1")?.text().orEmpty(), poster = doc.selectFirst(".sheader .poster img")?.absUrl("src"),
            overview = doc.selectFirst("#info .wp-content, .wp-content")?.text())
    }
    internal fun seasons(doc: Document, id: String): List<Season> = doc.select(".se-c").mapNotNull { block ->
        val number = block.selectFirst(".se-q .se-t")?.text()?.toIntOrNull() ?: return@mapNotNull null
        val episodes = block.select(".episodios li").mapNotNull { row ->
            val a = row.selectFirst(".episodiotitle a[href]") ?: return@mapNotNull null
            val n = Regex("(?:\\d+)\\s*-\\s*(\\d+)").find(row.selectFirst(".numerando")?.text().orEmpty())?.groupValues?.get(1)?.toIntOrNull()
                ?: Regex("(?i)(?:episodio|episode|[ée]pisode)\\s*(\\d+)").find(a.text())?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
            Episode(a.absUrl("href"), n, title = a.text(), poster = poster(row))
        }.distinctBy { it.id }.sortedBy { it.number }
        if (episodes.isEmpty()) null else Season("$id#season=$number", number, "Saison $number", episodes = episodes)
    }
    override suspend fun getTvShow(id: String): TvShow {
        val doc = document(id)
        return details(id, doc, seasons(doc, id))
    }
    override suspend fun getEpisodesBySeason(seasonId: String) = seasons(document(seasonId.substringBefore('#')), seasonId.substringBefore('#')).firstOrNull { it.id == seasonId }?.episodes.orEmpty()
    override suspend fun getServers(id: String, videoType: Video.Type): List<Video.Server> {
        val doc = document(id)
        val frames = frameServers(doc, "#dooplay_player_content iframe, .pframe iframe")
        val options = doc.select(".dooplay_player_option[data-post][data-nume][data-type]").filterNot { it.attr("data-nume") == "trailer" }
        val slots = Semaphore(3)
        val loaded = coroutineScope { options.map { option -> async { slots.withPermit {
            val fields = FormBody.Builder().add("action", "doo_player_ajax").add("post", option.attr("data-post"))
                .add("nume", option.attr("data-nume")).add("type", option.attr("data-type")).build()
            try {
                withContext(Dispatchers.IO) {
                    ajax.newCall(Request.Builder().url(absolute("wp-admin/admin-ajax.php")).post(fields)
                        .header("User-Agent", USER_AGENT).header("Referer", id).build()).execute().use { response ->
                        check(response.isSuccessful) { "$name : lecteur HTTP ${response.code}" }
                        val root = JsonParser.parseString(response.body?.string().orEmpty()).asJsonObject
                        val embed = root.get("embed_url")?.asString.orEmpty()
                        val url = if (embed.startsWith("http")) embed else frameServers(Jsoup.parse(embed, baseUrl)).firstOrNull()?.src
                        url?.let { Video.Server(it, option.selectFirst(".title")?.text() ?: option.text(), it) }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { null }
        } } }.awaitAll().filterNotNull() }
        return (frames + loaded).distinctBy { it.src }
    }
}

object BlablaStreamProvider : WordPressStreamingProvider("BlablaStream", "https://blablastream.fr/")
