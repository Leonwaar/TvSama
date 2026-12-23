package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.models.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Document

/** The site's public episode selector maps each episode to its own published host IDs. */
object VostfreeProvider : TvSamaAnimeProvider("Vostfree", "https://vostfree.ws/") {
    private fun title(value: String) = value.replace(Regex("(?i)\\s+(FRENCH|VF|VOSTFR)$"), "").trim()
    private fun language(doc: Document) = if (doc.selectFirst("h1")?.text()?.let {
        Regex("(?i)\\b(VF|FRENCH)\\s*$").containsMatchIn(it) } == true) "VF" else "VOSTFR"
    internal fun catalogue(doc: Document): List<AppAdapter.Item> =
        doc.select(".search-result, .movie-poster, .slider-block").mapNotNull { card ->
            val link = card.selectFirst(".title a[href], h2 a[href], .play a[href$=.html], a[title][href$=.html]") ?: return@mapNotNull null
            val url = link.absUrl("href").toHttpUrlOrNull()?.takeIf { it.isHttps && Regex("/[0-9]+-[^/]+\\.html$").matches(it.encodedPath) }
                ?: return@mapNotNull null
            val name = title(link.attr("title").ifBlank { link.text() }).takeIf(String::isNotBlank) ?: return@mapNotNull null
            val film = card.select("a[href*=/films-vf-vostfr/]").isNotEmpty() || card.select(".year, .quality").any { it.text().contains("FILM", true) }
            if (film) Movie(url.toString(), name, poster = poster(card)) else TvShow(url.toString(), name, poster = poster(card))
        }.distinctBy { when (it) { is Movie -> it.id; is TvShow -> it.id; else -> "" } }

    override suspend fun getHome() = listOf(Category(name, catalogue(document(baseUrl))))
    override suspend fun getTvShows(page: Int) = catalogue(document("${baseUrl}page/$page/")).filterIsInstance<TvShow>()
    override suspend fun getMovies(page: Int) = catalogue(document("${baseUrl}films-vf-vostfr/page/$page/")).filterIsInstance<Movie>()
    override suspend fun search(query: String, page: Int) = catalogue(document(
        "${baseUrl}index.php?do=search&subaction=search&story=${query(query)}&full_search=0&search_start=$page"))

    internal fun episodes(doc: Document): List<Episode> = doc.select("select.new_player_selector option[value]").mapNotNull { option ->
        val group = option.attr("value").takeIf { Regex("buttons_[0-9]+").matches(it) } ?: return@mapNotNull null
        if (doc.getElementById(group) == null) return@mapNotNull null
        val number = Regex("[0-9]+").find(option.text())?.value?.toIntOrNull() ?: return@mapNotNull null
        Episode("${doc.baseUri().substringBefore('#')}#episode=$group", number, "Épisode $number ${language(doc)}")
    }.distinctBy { it.id }

    override suspend fun getTvShow(id: String): TvShow {
        val doc = document(id)
        val season = doc.select(".slide-top li").firstOrNull { it.text().contains("Saison", true) }
            ?.let { Regex("[0-9]+").find(it.text())?.value?.toIntOrNull() }?.coerceAtLeast(1) ?: 1
        return details(id, doc, listOf(Season(id, season, "Saison $season", episodes = episodes(doc))))
            .copy(title = title(doc.selectFirst("h1")?.text().orEmpty()), overview = doc.selectFirst(".slide-desc")?.text(),
                poster = doc.selectFirst(".slide-poster")?.let(::poster))
    }
    override suspend fun getMovie(id: String): Movie {
        val show = getTvShow(id)
        return Movie(id, show.title, poster = show.poster, overview = show.overview)
    }
    override suspend fun getEpisodesBySeason(seasonId: String) = episodes(document(seasonId))

    internal fun servers(doc: Document, group: String): List<Video.Server> {
        if (!Regex("buttons_[0-9]+").matches(group)) return emptyList()
        return doc.getElementById(group)?.select("div[id^=player_]")?.mapNotNull { button ->
            val value = doc.getElementById("content_${button.id()}")?.text()?.trim() ?: return@mapNotNull null
            val code = value.takeIf { Regex("[A-Za-z0-9_-]{1,128}").matches(it) }
            val url = when {
                button.hasClass("new_player_sibnet") && code?.all(Char::isDigit) == true -> "https://video.sibnet.ru/shell.php?videoid=$code"
                button.hasClass("new_player_uqload") && code != null -> "https://uqload.io/embed-$code.html"
                button.hasClass("new_player_mp4") && code != null -> "https://www.mp4upload.com/embed-$code.html"
                button.hasClass("new_player_mytv") && code != null -> "https://www.myvi.top/embed/$code"
                else -> value.toHttpUrlOrNull()?.takeIf { it.isHttps && it.username.isEmpty() && it.password.isEmpty() }?.toString()
            } ?: return@mapNotNull null
            Video.Server("${doc.baseUri()}#$group|${button.id()}", "${button.text()} ${language(doc)}", url)
        }.orEmpty().distinctBy { it.src }
    }
    override suspend fun getServers(id: String, videoType: Video.Type): List<Video.Server> {
        val doc = document(id.substringBefore('#'))
        val group = if (videoType is Video.Type.Movie) doc.selectFirst("select.new_player_selector option")?.attr("value").orEmpty()
            else id.substringAfter("#episode=", "")
        return servers(doc, group)
    }
}
