package com.streamflixreborn.streamflix.providers

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.extractors.Extractor
import com.streamflixreborn.streamflix.models.*
import com.streamflixreborn.streamflix.utils.DnsResolver
import com.streamflixreborn.streamflix.utils.NetworkClient
import com.streamflixreborn.streamflix.utils.SourceAddresses
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.nodes.Document
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** Current coflix-theme catalogue and the same public REST player used by the website. */
object CoflixProvider : TvSamaAnimeProvider("Coflix", "https://coflix.ac/"), CatalogueCacheProvider {
    override val animation = false
    private val client by lazy {
        OkHttpClient.Builder().dns(DnsResolver.doh).cookieJar(NetworkClient.cookieJar)
            .addInterceptor(SourceAddresses.interceptor).connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS).callTimeout(12, TimeUnit.SECONDS).build()
    }
    private data class Session(val rest: String, val resolved: JsonObject, val createdAt: Long)
    // Guest play keys are transient. Saved references remain ordinary content page URLs.
    private val sessions = ConcurrentHashMap<String, Session>()
    private val sessionLock = Mutex()

    internal fun catalogue(doc: Document): List<AppAdapter.Item> = doc.select(".md-manga-card").mapNotNull { card ->
        val link = card.selectFirst("a.md-card-link[href], a[href]") ?: return@mapNotNull null
        val id = link.absUrl("href")
        val title = card.selectFirst(".md-manga-card-name")?.text()?.ifBlank { null }
            ?: link.attr("aria-label").ifBlank { card.selectFirst("img")?.attr("alt").orEmpty() }
        if (title.isBlank()) return@mapNotNull null
        val year = card.selectFirst(".md-card-badge.year")?.text()?.takeIf { Regex("\\d{4}").matches(it) }?.plus("-01-01")
        val overview = card.selectFirst(".md-card-overlay-synopsis")?.text()
        when {
            id.contains("/film/") -> Movie(id, title, overview, released = year, poster = poster(card))
            Regex("/(serie|anime|drames)/").containsMatchIn(id) -> TvShow(id, title, overview, poster = poster(card))
            else -> null
        }
    }.distinctBy { when (it) { is Movie -> it.id; is TvShow -> it.id; else -> "" } }

    override suspend fun getHome() = listOf(Category(name, catalogue(document(baseUrl))))
    override suspend fun getMovies(page: Int) = catalogue(document(absolute("films/" + if (page > 1) "page/$page/" else ""))).filterIsInstance<Movie>()
    override suspend fun getTvShows(page: Int) = coroutineScope {
        listOf("series", "animes", "drames").map { section -> async {
            catalogue(document(absolute("$section/" + if (page > 1) "page/$page/" else ""))).filterIsInstance<TvShow>()
        } }.awaitAll().flatten().distinctBy { it.id }
    }
    override suspend fun search(query: String, page: Int) = catalogue(document("$baseUrl?s=${query(query)}&paged=$page"))

    private fun title(doc: Document) = doc.selectFirst("h1.cf-movie-title, h1")?.text().orEmpty()
    private fun cover(doc: Document) = doc.selectFirst("meta[property=og:image]")?.absUrl("content")
        ?: doc.selectFirst("[data-cover]")?.absUrl("data-cover")
    internal fun synopsis(doc: Document): String? = TvSamaAnimeProvider.synopsis(doc, ".cf-movie-synopsis, .cf-synopsis, .synopsis .content-txt")
    override suspend fun getMovie(id: String): Movie {
        val doc = document(id)
        return Movie(id, title(doc), poster = cover(doc), overview = synopsis(doc))
    }
    internal fun seasons(doc: Document, id: String): List<Season> = doc.select(".cf-episodes-panel[data-panel]").mapNotNull { panel ->
        val label = doc.select(".cf-server-tab[data-season]").firstOrNull { it.attr("data-season") == panel.attr("data-panel") }?.text().orEmpty()
        val number = Regex("(?i)saison\\s*(\\d+)").find(label)?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
        val episodes = panel.select(".cf-episode-item").mapNotNull { row ->
            val url = row.selectFirst("a[href]")?.absUrl("href") ?: Regex("""location\.href\s*=\s*['"]([^'"]+)['"]""")
                .find(row.attr("onclick"))?.groupValues?.get(1)?.let { absolute(it, doc.baseUri()) } ?: return@mapNotNull null
            val n = row.selectFirst(".cf-episode-num-badge")?.text()?.toIntOrNull() ?: return@mapNotNull null
            Episode(url, n, title = row.selectFirst(".cf-episode-title")?.text(), poster = poster(row))
        }.distinctBy { it.id }.sortedBy { it.number }
        if (episodes.isEmpty()) null else Season("$id#season=$number", number, "Saison $number", episodes = episodes)
    }
    override suspend fun getTvShow(id: String): TvShow {
        val doc = document(id)
        return TvShow(id, title(doc), overview = synopsis(doc), poster = cover(doc), seasons = seasons(doc, id))
    }
    override suspend fun getEpisodesBySeason(seasonId: String) = seasons(document(seasonId.substringBefore('#')), seasonId.substringBefore('#'))
        .firstOrNull { it.id == seasonId }?.episodes.orEmpty()

    internal fun playerConfig(doc: Document): JsonObject = doc.selectFirst(".cfp-player[data-cfp]")?.attr("data-cfp")
        ?.let { JsonParser.parseString(it).asJsonObject } ?: error("Coflix : configuration du lecteur absente")

    private suspend fun json(url: String, page: String): JsonObject = withContext(Dispatchers.IO) {
        client.newCall(Request.Builder().url(url).header("User-Agent", USER_AGENT).header("Referer", page)
            .header("Accept", "application/json").build()).execute().use { response ->
            check(response.isSuccessful) { "Coflix : lecteur HTTP ${response.code}" }
            JsonParser.parseString(response.body?.string().orEmpty()).asJsonObject
        }
    }
    private suspend fun session(page: String, refresh: Boolean = false): Session = sessionLock.withLock {
        sessions[page]?.takeIf { !refresh && System.currentTimeMillis() - it.createdAt < 5 * 60_000 }
            ?.let { return@withLock it }
        val cfg = playerConfig(document(page))
        val rest = cfg.get("rest").asString.replace("\\/", "/")
        check(rest.toHttpUrl().host == baseUrl.toHttpUrl().host) { "Coflix : domaine du lecteur incompatible" }
        val request = rest.toHttpUrl().newBuilder().apply {
            cfg.getAsJsonObject("params").entrySet().forEach { (k, v) -> addQueryParameter(k, v.asString) }
        }.build().toString()
        var resolved = json(request, page)
        repeat(8) { attempt ->
            if (resolved.get("pending")?.asBoolean == true) {
                delay(750L + attempt * 150L)
                resolved = json(request, page)
            }
        }
        check(resolved.get("ok")?.asBoolean == true) { "Coflix : aucun lecteur disponible pour ce contenu" }
        // Keep the session cache bounded across a long browsing session.
        if (sessions.size >= 40) sessions.entries.minByOrNull { it.value.createdAt }?.let { sessions.remove(it.key) }
        Session(rest, resolved, System.currentTimeMillis()).also { sessions[page] = it }
    }
    override suspend fun clearCatalogueCache(beforeMillis: Long) {
        sessions.entries.removeIf { it.value.createdAt < beforeMillis }
    }

    internal fun publishedServers(resolved: JsonObject, page: String): List<Video.Server> {
        val readers = resolved.getAsJsonArray("servers")?.sortedWith(compareByDescending<com.google.gson.JsonElement> {
            it.asJsonObject.get("active")?.asBoolean == true
        }.thenByDescending {
            it.asJsonObject.get("lang")?.asString in setOf("VFF", "VFQ")
        }.thenByDescending { it.asJsonObject.get("direct")?.asBoolean == true })?.mapNotNull { item ->
            runCatching {
                val server = item.asJsonObject
                val index = server.get("i").asInt
                val origin = server.get("src")?.asString?.toIntOrNull()?.let { "&source=$it" }.orEmpty()
                val label = listOf(server.get("host")?.asString.orEmpty(), server.get("lang")?.asString.orEmpty())
                    .filter(String::isNotBlank).joinToString(" ")
                Video.Server("$page#coflix-server=$index$origin", label, "$page#coflix-server=$index$origin")
            }.getOrNull()
        }.orEmpty()
        val downloads = resolved.getAsJsonArray("downloads")?.mapIndexedNotNull { index, item ->
            runCatching {
                val file = item.asJsonObject
                val url = page.toHttpUrl().resolve(file.get("url").asString)
                    ?.takeIf { it.isHttps || it.scheme == "http" }
                    ?.takeIf { it.username.isEmpty() && it.password.isEmpty() } ?: return@runCatching null
                val label = listOf(file.get("name")?.asString?.takeIf(String::isNotBlank) ?: url.host,
                    file.get("lang")?.asString.orEmpty(), "· lien publié").filter(String::isNotBlank).joinToString(" ")
                Video.Server("$page#coflix-download=$index", label, url.toString())
            }.getOrNull()
        }.orEmpty()
        return (readers + downloads).distinctBy { it.id }
    }

    internal fun playerIndex(resolved: JsonObject, original: Video.Server): Int {
        val page = original.id.substringBefore('#')
        val source = original.id.substringAfter("&source=", "")
        val index = original.id.substringAfter("#coflix-server=").substringBefore('&').toInt()
        val candidates = publishedServers(resolved, page).filter { candidate ->
            candidate.id.contains("#coflix-server=") && candidate.name == original.name &&
                (source.isEmpty() || candidate.id.substringAfter("&source=", "") == source)
        }
        val selected = candidates.firstOrNull { it.id.substringAfter("#coflix-server=").substringBefore('&').toInt() == index }
            ?: candidates.firstOrNull() ?: error("Coflix : ce lecteur n’est plus publié ; actualisez les sources")
        return selected.id.substringAfter("#coflix-server=").substringBefore('&').toInt()
    }

    override suspend fun getServers(id: String, videoType: Video.Type): List<Video.Server> {
        val page = id.substringBefore('#')
        return publishedServers(session(page, refresh = true).resolved, page)
    }
    internal fun mediaAddress(result: JsonObject): String {
        val fields = if (result.get("mode")?.asString == "iframe") listOf("url") else listOf("play", "url")
        return fields.firstNotNullOfOrNull { field ->
            result.get(field)?.takeUnless { it.isJsonNull }?.asString?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
        } ?: error("Coflix : adresse vidéo absente")
    }
    override suspend fun getVideo(server: Video.Server): Video {
        val page = server.id.substringBefore('#')
        if (server.id.contains("#coflix-download=")) {
            return try { Extractor.extract(server.src, server) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { Video(server.src, headers = mapOf("Referer" to page, "User-Agent" to USER_AGENT)) }
        }
        var state = session(page)
        suspend fun play(): JsonObject {
            val url = state.rest.replace(Regex("/resolve(?=\\?|$)"), "/play").toHttpUrl().newBuilder()
                .addQueryParameter("k", state.resolved.get("key").asString).addQueryParameter("i", playerIndex(state.resolved, server).toString()).build()
            return json(url.toString(), page)
        }
        var result = play()
        if (result.get("stale")?.asBoolean == true) { state = session(page, refresh = true); result = play() }
        check(result.get("ok")?.asBoolean == true) { "Coflix : serveur indisponible" }
        val url = mediaAddress(result)
        return if (result.get("mode")?.asString == "iframe") Extractor.extract(url, server.copy(src = url))
        else Video(url, headers = mapOf("Referer" to page, "User-Agent" to USER_AGENT),
            type = if (result.get("type")?.asString == "hls") "application/x-mpegURL" else null)
    }
}
