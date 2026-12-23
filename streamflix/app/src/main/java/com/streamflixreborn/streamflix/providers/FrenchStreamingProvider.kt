package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.models.*
import org.jsoup.nodes.Document

object FrenchStreamingProvider : TvSamaAnimeProvider("FrenchStreaming", "https://www.french-streaming.tv/") {
    override val animation = false
    internal fun catalogue(doc: Document): List<AppAdapter.Item> = doc.select(".short").mapNotNull { card ->
        val link = card.selectFirst("a.short-poster[href]") ?: return@mapNotNull null
        val title = card.selectFirst(".short-title")?.text()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val url = link.absUrl("href")
        if (java.net.URI(url).path.contains("/serie/")) TvShow(url, title, poster = poster(card))
        else Movie(url, title, poster = poster(card))
    }.distinctBy { when (it) { is Movie -> it.id; is TvShow -> it.id; else -> "" } }
    override suspend fun getHome() = listOf(Category("Films", getMovies(1)), Category("Séries", getTvShows(1)))
    override suspend fun getMovies(page: Int) = catalogue(document(absolute("film/" + if (page > 1) "page/$page/" else ""))).filterIsInstance<Movie>()
    override suspend fun getTvShows(page: Int) = catalogue(document(absolute("serie/" + if (page > 1) "page/$page/" else ""))).filterIsInstance<TvShow>()
    override suspend fun search(query: String, page: Int) = catalogue(document(absolute("index.php?do=search&subaction=search&story=${query(query)}&search_start=$page")))
    override suspend fun getMovie(id: String): Movie {
        val doc = document(id)
        return Movie(id, contentTitle(doc), overview = doc.selectFirst(".full-text, .fdesc")?.text(),
            poster = doc.selectFirst(".full-poster img, .fposter img")?.absUrl("src"))
    }
    internal fun contentTitle(doc: Document) = doc.selectFirst("article.full .fmid h1, .fmain h1")?.text()
        ?: doc.selectFirst("meta[property=og:title]")?.attr("content").orEmpty()
    internal fun episodes(doc: Document, id: String): List<Episode> = doc.select(".fullsfeature[id^=episode]").mapNotNull { block ->
        val label = block.selectFirst(".selink span")?.text().orEmpty()
        // Block ids differ between VF/VOSTFR; the displayed episode is authoritative.
        val number = Regex("(?i)[ée]pisode\\s*(\\d+)").find(label)?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
        val language = if (label.contains("VOSTFR", true)) "VOSTFR" else if (Regex("(?i)\\bVF\\b").containsMatchIn(label)) "VF" else ""
        Episode("$id#block=${block.id()}", number, title = "Épisode $number $language")
    }.distinctBy { it.id }.sortedBy { it.number }
    override suspend fun getTvShow(id: String): TvShow {
        val doc = document(id)
        val title = contentTitle(doc)
        val season = Regex("(?i)saison\\s*(\\d+)").find(title)?.groupValues?.get(1)?.toIntOrNull() ?: 1
        return details(id, doc, listOf(Season(id, season, "Saison $season", episodes = episodes(doc, id)))).copy(title = title)
    }
    override suspend fun getEpisodesBySeason(seasonId: String) = episodes(document(seasonId), seasonId)
    internal fun servers(doc: Document, id: String): List<Video.Server> {
        val block = id.substringAfter("#block=", "")
        if (block.isNotBlank()) {
            val episode = doc.getElementById(block) ?: return emptyList()
            val language = if (episode.text().contains("VOSTFR", true)) "VOSTFR" else if (Regex("(?i)\\bVF\\b").containsMatchIn(episode.text())) "VF" else ""
            return episode.select("[data-href]").mapNotNull { a ->
                a.absUrl("data-href").takeIf { it.startsWith("http") }?.let { Video.Server(it, "${a.text()} $language", it) }
            }.distinctBy { it.src }
        }
        return doc.select(".player-option[data-url-default]").flatMap { a ->
            val versions = a.select(".version-option[data-url]").map { version ->
                val url = version.absUrl("data-url")
                Video.Server(url, "${a.ownText()} ${version.attr("data-version").ifBlank { version.text() }}", url)
            }
            listOf(Video.Server(a.absUrl("data-url-default"), a.ownText(), a.absUrl("data-url-default"))) + versions
        }.filter { it.src.startsWith("http") }.distinctBy { it.src }
    }
    override suspend fun getServers(id: String, videoType: Video.Type) = servers(document(id.substringBefore('#')), id)
    override suspend fun getVideo(server: Video.Server): Video {
        if (java.net.URI(server.src).path != "/jett_go.php") return super.getVideo(server)
        val doc = document(server.src)
        val redirected = doc.location()
        return if (doc.select("script").any { it.data().contains("api/stream") && it.data().contains("streaming_url") })
            com.streamflixreborn.streamflix.extractors.VidaraExtractor().extract(redirected)
        else super.getVideo(server.copy(src = redirected))
    }
}
