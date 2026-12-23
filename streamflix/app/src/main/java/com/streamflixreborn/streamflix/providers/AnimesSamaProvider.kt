package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.models.*
import com.streamflixreborn.streamflix.extractors.Extractor
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.net.URI
import java.util.Base64

/** The catalogue embedded by flixnet.cfd/animefr. Server labels, not page badges, identify the audio. */
object AnimesSamaProvider : TvSamaAnimeProvider("Animes-Sama", com.streamflixreborn.streamflix.utils.SourceAddresses.current("Animes-Sama", "https://animes-sama.su/")) {
    private val numberedGroup = Regex("(?i)(saison|saga)[- ](\\d+)")
    internal fun seriesTitle(value: String) = value.replace(Regex("(?i)\\s*[-–:]?\\s*saison\\s+\\d+\\s*$"), "").trim()
    internal fun catalogue(doc: Document) = cards(doc, "article.bs", "a[href*=/anime/]")
        .map { it.copy(title = seriesTitle(it.title)) }
    override suspend fun getHome() = listOf(Category(name, catalogue(document(baseUrl))))
    override suspend fun getTvShows(page: Int): List<TvShow> {
        val listed = catalogue(document("${baseUrl}anime/?page=$page"))
        // The site's category query can be empty while its homepage still publishes series.
        // Only real series links count; episode URLs and the catalogue index are excluded.
        return if (listed.isEmpty() && page == 1) catalogue(document(baseUrl)) else listed
    }
    override suspend fun search(query: String, page: Int): List<AppAdapter.Item> {
        return search(query, emptyList(), emptyList(), page)
    }

    override suspend fun search(query: String, canonicalIds: List<String>, titles: List<String>, page: Int): List<AppAdapter.Item> {
        val listed = try {
            catalogue(document("${baseUrl}catalogue/?search=${query(query)}&page=$page"))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
        if (listed.isNotEmpty()) return listed

        // Slug recovery
        val terms = (listOf(query) + titles).filter { it.isNotBlank() }.flatMap { 
            listOf(it) + it.split(Regex("\\s+")).filter { it.length > 2 } 
        }.distinct()
        
        val slugs = terms.mapNotNull { term ->
            term.lowercase()
                .replace(Regex("[^\\p{L}\\p{N}]+"), "-")
                .replace(Regex("^-|-$"), "")
                .takeIf { it.isNotBlank() }
        }.distinct().take(6)

        return slugs.mapNotNull { slug ->
            val id = "${baseUrl}anime/$slug/"
            try {
                val doc = document(id)
                val title = doc.selectFirst("h1, .titre-anime, meta[property=og:title]")?.let { element ->
                    element.text().ifBlank { element.attr("content") }
                }.orEmpty().trim()
                val normalized = title.lowercase()
                // Only publish if the title contains at least one word from the original query or titles
                val queryWords = terms.flatMap { it.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").split(Regex("\\s+")) }.filter { it.length > 2 }
                if (title.isBlank() || !queryWords.any { normalized.contains(it) }) null
                else details(id, doc, emptyList())
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }.distinctBy { it.id }
    }

    internal fun seasons(doc: Document, id: String): List<Season> {
        val links = doc.select("a.season-card[href]").mapNotNull { a ->
            val url = a.absUrl("href")
            val group = numberedGroup.find(url) ?: return@mapNotNull null
            val number = group.groupValues[2].toIntOrNull()
                ?: return@mapNotNull null
            Season(url, number, a.text().trim().ifBlank { "${if (group.groupValues[1].equals("saga", true)) "Saga" else "Saison"} $number" })
        }.toMutableList()
        if (doc.select(".eplister a[href]").isNotEmpty()) {
            val group = numberedGroup.find(id)
            val number = group?.groupValues?.get(2)?.toIntOrNull() ?: 1
            links += Season(id, number, "${if (group?.groupValues?.get(1).equals("saga", true)) "Saga" else "Saison"} $number")
        }
        return links.distinctBy { it.number }.sortedBy { it.number }
    }
    override suspend fun getTvShow(id: String): TvShow {
        val doc = document(id)
        return details(id, doc, seasons(doc, id)).copy(
            title = seriesTitle(doc.selectFirst("h1")?.text().orEmpty()),
            poster = doc.selectFirst(".thumb img")?.absUrl("src") ?: doc.selectFirst("meta[property=og:image]")?.absUrl("content"),
            overview = doc.selectFirst(".info-content .desc")?.text())
    }
    internal fun episodes(doc: Document): List<Episode> = doc.select(".eplister a[href]").mapNotNull { a ->
        val number = a.selectFirst(".epl-num")?.text()?.toIntOrNull() ?: return@mapNotNull null
        Episode(a.absUrl("href"), number, title = "Épisode $number")
    }.distinctBy { it.id }.sortedBy { it.number }
    override suspend fun getEpisodesBySeason(seasonId: String) = episodes(document(seasonId))

    internal fun servers(doc: Document): List<Video.Server> = doc.select("button.server-button[onclick]").mapNotNull { button ->
        val encoded = Regex("value\\s*:\\s*['\"]([^'\"]+)['\"]").find(button.attr("onclick"))?.groupValues?.get(1) ?: return@mapNotNull null
        val html = runCatching { String(Base64.getDecoder().decode(encoded), Charsets.UTF_8) }.getOrNull() ?: return@mapNotNull null
        val url = Jsoup.parse(html, doc.baseUri()).selectFirst("iframe[src]")?.absUrl("src") ?: return@mapNotNull null
        val label = button.text().trim()
        val language = when {
            Regex("(?i)^VF(?:\\W|$)").containsMatchIn(label) -> "VF"
            Regex("(?i)^(VO|VOSTFR)(?:\\W|$)").containsMatchIn(label) -> "VOSTFR"
            else -> return@mapNotNull null
        }
        Video.Server(url, "$language · $label", url)
    }.distinctBy { it.src to it.name }
    override suspend fun getServers(id: String, videoType: Video.Type) = servers(document(id))
    override suspend fun getVideo(server: Video.Server): Video {
        var url = server.src
        repeat(3) {
            if (URI(url).host == URI(baseUrl).host) {
                val doc = document(url)
                url = doc.selectFirst("iframe.player-iframe[src], iframe[src]")?.absUrl("src")
                    ?: error("Animes-Sama : lecteur absent")
            }
        }
        check(URI(url).host != URI(baseUrl).host) { "Animes-Sama : redirection circulaire" }
        if (URI(url).host == "video.sibnet.ru") url = url.replaceFirst("http://", "https://")
        return Extractor.extract(url, server.copy(src = url))
    }
}
