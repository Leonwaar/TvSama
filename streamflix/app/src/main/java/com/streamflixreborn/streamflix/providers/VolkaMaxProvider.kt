package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.extractors.Extractor
import com.streamflixreborn.streamflix.models.Video
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.net.URI
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit

data class DirectEvent(
    val id: String,
    val title: String,
    val competition: String,
    val startsAt: Long,
    val isLive: Boolean,
    val url: String,
)

/** Volkamax redirects to BZH Sport; the calendar is parsed separately from film/anime catalogues. */
object VolkaMaxProvider {
    const val NAME = "Volkamax Direct"
    const val BASE_URL = "https://volkamax.club/"
    private val zone = ZoneId.of("Europe/Paris")
    private val client by lazy { OkHttpClient.Builder().dns(com.streamflixreborn.streamflix.utils.DnsResolver.doh)
        .cookieJar(com.streamflixreborn.streamflix.utils.NetworkClient.cookieJar)
        .addInterceptor(com.streamflixreborn.streamflix.utils.SourceAddresses.interceptor).followRedirects(true)
        .connectTimeout(6, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).callTimeout(12, TimeUnit.SECONDS).build() }

    suspend fun events(now: Instant = Instant.now()): List<DirectEvent> = withContext(Dispatchers.IO) {
        var failure: Exception? = null
        for (address in listOf(com.streamflixreborn.streamflix.utils.SourceAddresses.current("VolkaMax", BASE_URL), "https://bzh.lat/").distinct()) {
            try {
                val req = Request.Builder().url(address).header("User-Agent", TvSamaAnimeProvider.USER_AGENT).build()
                client.newCall(req).execute().use { response ->
                    check(response.isSuccessful) { "$NAME : HTTP ${response.code}" }
                    val doc = Jsoup.parse(response.body?.string().orEmpty(), response.request.url.toString())
                    check(doc.selectFirst("tbody.events") != null) { "$NAME : calendrier absent ou page de protection" }
                    val parsed = parse(doc, now)
                    check(parsed.isNotEmpty() || doc.select("tr.event").isEmpty()) { "$NAME : format du calendrier non reconnu" }
                    return@withContext parsed
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { failure = e }
        }
        throw IllegalStateException("$NAME : calendrier indisponible", failure)
    }

    internal fun parse(doc: Document, now: Instant): List<DirectEvent> = doc.select("tbody.events tr.event").mapNotNull { row ->
        val link = row.selectFirst("a[href*=-streaming-direct]") ?: return@mapNotNull null
        val title = row.selectFirst(".event-title, .home")?.text()?.trim().orEmpty()
        val clock = row.selectFirst("td.dt")?.text()?.trim().orEmpty()
        if (title.isBlank() || !Regex("\\d{1,2}:\\d{2}").matches(clock)) return@mapNotNull null
        val dateText = row.select("td").getOrNull(1)?.text()?.trim().orEmpty()
        val today = now.atZone(zone).toLocalDate()
        val date = when {
            dateText.equals("aujourd'hui", true) || dateText.equals("today", true) -> today
            dateText.equals("demain", true) || dateText.equals("tomorrow", true) -> today.plusDays(1)
            else -> runCatching { LocalDate.parse(dateText, DateTimeFormatter.ofPattern("dd-MMM-yyyy", Locale.ENGLISH)) }
                .getOrNull() ?: return@mapNotNull null
        }
        val (hour, minute) = clock.split(':').map { it.toInt() }
        val startsAt = runCatching { date.atTime(hour, minute).atZone(zone).toInstant() }.getOrNull() ?: return@mapNotNull null
        val category = row.select("td").getOrNull(3)?.text()?.trim().orEmpty()
        val hasLiveBadge = row.select("td img[src]").any { it.attr("src").substringAfterLast('/').equals("live.gif", true) }
        val live = hasLiveBadge && !startsAt.isAfter(now)
        val url = link.absUrl("href")
        DirectEvent(link.attr("k").ifBlank { url }, title, category, startsAt.toEpochMilli(), live, url)
    }.distinctBy { it.id }.sortedBy { it.startsAt }

    suspend fun servers(eventUrl: String): List<Video.Server> = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(eventUrl).header("User-Agent", TvSamaAnimeProvider.USER_AGENT).build()
        client.newBuilder().callTimeout(4, TimeUnit.SECONDS).build().newCall(request).execute().use { response ->
            check(response.isSuccessful) { "$NAME : HTTP ${response.code}" }
            val doc = Jsoup.parse(response.body?.string().orEmpty(), response.request.url.toString())
            servers(doc, response.request.url.toString())
        }
    }

    internal fun servers(doc: Document, eventUrl: String): List<Video.Server> {
        val code = doc.select("script").joinToString("\n") { it.data() }
        val embedded = Regex("""embeds\[\d+]\s*=\s*['"]<iframe[^>]+src=\\?['"]([^'"]+)""")
            .findAll(code).mapNotNull { match ->
                val url = runCatching { URI(eventUrl).resolve(match.groupValues[1].trimEnd('\\').replace("\\/", "/")).toString() }
                    .getOrNull() ?: return@mapNotNull null
                if (url.startsWith("https://") || url.startsWith("http://"))
                    Video.Server(url, URI(url).host.orEmpty(), url) else null
            }.toList()
        val arrays = Regex("""(?:const|let|var)\s+embeds\s*=\s*\[([\s\S]*?)]\s*;""")
            .findAll(code).flatMap { match ->
                TvSamaAnimeProvider.frameServers(Jsoup.parse(match.groupValues[1].replace("\\\"", "\"").replace("\\/", "/"), eventUrl)).asSequence()
            }.toList()
        val frames = doc.select("iframe[src], iframe[data-src]").mapNotNull { frame ->
            val url = frame.absUrl("src").ifBlank { frame.absUrl("data-src") }
            if (url.startsWith("https://") || url.startsWith("http://")) Video.Server(url, URI(url).host.orEmpty(), url) else null
        }
        val labels = Regex("""titles\[(\d+)]\s*=\s*['"]([^'"]+)['"]""").findAll(code)
            .associate { it.groupValues[1].toInt() to it.groupValues[2] }
        return (embedded + arrays + frames).distinctBy { it.src }.mapIndexed { index, server ->
            Video.Server(server.id, "Lecteur ${index + 1}" + labels[index]?.let { " · $it" }.orEmpty(), server.src)
        }
    }

    /** Follow the published player iframe so its own parent Referer survives host rotations. */
    suspend fun webPlayer(server: Video.Server, eventUrl: String): Pair<String, String> = withContext(Dispatchers.IO) {
        var address = server.src
        var referer = eventUrl
        repeat(3) {
            client.newCall(Request.Builder().url(address).header("User-Agent", TvSamaAnimeProvider.USER_AGENT)
                .header("Referer", referer).build()).execute().use { response ->
                check(response.isSuccessful) { "$NAME : lecteur HTTP ${response.code}" }
                val page = response.request.url.toString()
                val doc = Jsoup.parse(response.body?.string().orEmpty(), page)
                val next = TvSamaAnimeProvider.frameServers(doc, "body > iframe, iframe#thatframe").singleOrNull()
                    ?: return@withContext page to referer
                referer = page
                address = next.src
            }
        }
        address to referer
    }

    suspend fun video(server: Video.Server): Video = withContext(Dispatchers.IO) {
        // These published live players expose SRC and use transport-wrapped TS segments.
        // Resolve their own iframe chain without waiting for their advertising JavaScript.
        val inputHost = URI(server.src).host.orEmpty()
        if (inputHost !in setOf("dlive.sx", "dembed.top")) return@withContext Extractor.extract(server.src, server)
        var address = server.src
        var referer = "https://bzh.lat/"
        repeat(3) {
            client.newCall(Request.Builder().url(address).header("User-Agent", TvSamaAnimeProvider.USER_AGENT)
                .header("Referer", referer).build()).execute().use { response ->
                check(response.isSuccessful) { "$NAME : lecteur HTTP ${response.code}" }
                val page = response.request.url.toString()
                val doc = Jsoup.parse(response.body?.string().orEmpty(), page)
                val scripts = doc.select("script").joinToString("\n") { it.data() }
                val source = Regex("""(?:const|let|var)\s+SRC\s*=\s*["']([^"']+)["']""")
                    .find(scripts)?.groupValues?.get(1)?.let { URI(page).resolve(it).toString() }
                if (source != null && source.startsWith("https://") && URI(source).path.endsWith(".m3u8", true))
                    return@withContext Video(source, headers = mapOf("Referer" to page, "User-Agent" to TvSamaAnimeProvider.USER_AGENT), type = "application/x-mpegURL")
                val next = doc.selectFirst("iframe#thatframe[src]")?.absUrl("src")
                    ?: error("$NAME : manifeste natif absent")
                check(URI(next).scheme == "https" && URI(next).host in setOf("dlive.sx", "dembed.top")) { "$NAME : iframe native non prise en charge" }
                referer = page; address = next
            }
        }
        error("$NAME : chaîne de lecteurs circulaire")
    }
}
