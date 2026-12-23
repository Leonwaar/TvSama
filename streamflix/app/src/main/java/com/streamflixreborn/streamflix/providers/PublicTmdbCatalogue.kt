package com.streamflixreborn.streamflix.providers

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.models.*
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.jsoup.nodes.Document
import java.util.concurrent.ConcurrentHashMap

/** Anonymous metadata pages used when no personal TMDB API key is configured. */
internal object PublicTmdbCatalogue : TvSamaAnimeProvider("TMDB public", "https://www.themoviedb.org/"), MediaAliasesProvider {
    private val aliases = ConcurrentHashMap<String, List<String>>()
    override fun aliases(id: String) = aliases[id].orEmpty()
    private val mediaPath = Regex("/(movie|tv)/(\\d+)(?:[-/?]|$)")

    internal fun catalogue(doc: Document): List<AppAdapter.Item> = doc.select(".media-card-list [data-object-id]").mapNotNull { card ->
        val link = card.selectFirst("h2")?.closest("a[href]") ?: return@mapNotNull null
        val match = mediaPath.find(link.attr("href")) ?: return@mapNotNull null
        val id = match.groupValues[2]
        val h2 = link.selectFirst("h2") ?: return@mapNotNull null
        val title = h2.selectFirst("span")?.text()?.ifBlank { null } ?: h2.text()
        if (title.isBlank()) return@mapNotNull null
        aliases[id] = h2.select("span.font-light").map { it.text().trim().removeSurrounding("(", ")") }.filter { it.isNotBlank() }
        val year = Regex("\\b(?:19|20)\\d{2}\\b").find(card.selectFirst(".release_date")?.text().orEmpty())?.value?.plus("-01-01")
        val description = card.selectFirst("p")?.text()
        if (match.groupValues[1] == "movie") Movie(id, title, description, released = year, poster = poster(card))
        else TvShow(id, title, description, released = year, poster = poster(card))
    }.distinctBy { when (it) { is Movie -> "movie:${it.id}"; is TvShow -> "tv:${it.id}"; else -> "" } }

    override suspend fun getMovies(page: Int) = catalogue(document(absolute("movie?page=$page&language=fr-FR"))).filterIsInstance<Movie>()
    override suspend fun getTvShows(page: Int) = catalogue(document(absolute("tv?page=$page&language=fr-FR"))).filterIsInstance<TvShow>()
    override suspend fun search(query: String, page: Int): List<AppAdapter.Item> {
        // The shared alias map is intentionally updated by catalogue(). Keep the two
        // page reads ordered; parallel DOM parsing intermittently raised a
        // ConcurrentModificationException during refresh/search races.
        val movies = catalogue(document(absolute("search/movie?query=${query(query)}&page=$page&language=fr-FR")))
        val shows = catalogue(document(absolute("search/tv?query=${query(query)}&page=$page&language=fr-FR")))
        return movies + shows
    }
    private fun identifier(id: String) = id.takeIf { it.all(Char::isDigit) && it.isNotEmpty() }
        ?: mediaPath.find(id)?.groupValues?.get(2) ?: error("Identifiant TMDB invalide")
    private fun schema(doc: Document, type: String): JsonObject = doc.select("script[type=application/ld+json]").firstNotNullOfOrNull { script ->
        runCatching { JsonParser.parseString(script.data().trim().removePrefix("/* <![CDATA[ */").removeSuffix("/* ]]> */").trim()) }
            .getOrNull()?.takeIf { it.isJsonObject }?.asJsonObject?.takeIf { it.get("@type")?.asString == type }
    } ?: error("Fiche TMDB publique absente")
    private fun released(data: JsonObject) = data.getAsJsonArray("releasedEvent")?.firstOrNull()?.asJsonObject?.get("startDate")?.asString
    private fun imdb(doc: Document) = doc.select("a[href*=imdb.com/title/]").firstNotNullOfOrNull {
        Regex("tt\\d+").find(it.attr("href"))?.value
    }
    private fun retainAliases(id: String, doc: Document, title: String) {
        val original = doc.select("section.facts p, .facts p").filter {
            it.selectFirst("strong")?.text()?.lowercase()?.let { label ->
                label.contains("titre original") || label.contains("titre d’origine") || label.contains("original name") || label.contains("original title")
            } == true
        }.map { it.ownText().trim() }.filter { it.isNotBlank() && it != title }
        aliases[id] = (aliases[id].orEmpty() + original).distinct()
    }
    override suspend fun getMovie(id: String): Movie {
        val numeric = identifier(id)
        val doc = document(absolute("movie/$numeric?language=fr-FR"))
        val data = schema(doc, "Movie")
        val title = data.get("name").asString
        retainAliases(numeric, doc, title)
        return Movie(numeric, title, overview = data.get("description")?.asString, released = released(data),
            runtime = data.get("duration")?.asString?.let { runCatching { java.time.Duration.parse(it).toMinutes().toInt() }.getOrNull() },
            poster = data.get("image")?.asString, imdbId = imdb(doc))
    }
    internal fun seasons(doc: Document, id: String): List<Season> = doc.select("div.season").mapNotNull { block ->
        val link = block.selectFirst("a[href*=/season/]") ?: return@mapNotNull null
        val number = Regex("/season/(\\d+)").find(link.attr("href"))?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
        Season("$id/season/$number", number, block.selectFirst("h2,h3")?.text() ?: "Saison $number")
    }.distinctBy { it.number }.sortedBy { it.number }
    override suspend fun getTvShow(id: String): TvShow = coroutineScope {
        val numeric = identifier(id)
        val seasonDoc = async { document(absolute("tv/$numeric/seasons?language=fr-FR")) }
        val doc = document(absolute("tv/$numeric?language=fr-FR"))
        val data = schema(doc, "TVSeries")
        val title = data.get("name").asString
        retainAliases(numeric, doc, title)
        TvShow(numeric, title, overview = data.get("description")?.asString, released = released(data),
            poster = data.get("image")?.asString, imdbId = imdb(doc), seasons = seasons(seasonDoc.await(), numeric))
    }
    internal fun episodes(doc: Document, seasonId: String): List<Episode> = doc.select("div.episode").mapNotNull { block ->
        val link = block.selectFirst("h3 a[data-episode-number]") ?: return@mapNotNull null
        val number = link.attr("data-episode-number").toIntOrNull() ?: return@mapNotNull null
        Episode("$seasonId/episode/$number", number, title = link.text(), overview = block.selectFirst(".overview")?.text(), poster = poster(block))
    }.distinctBy { it.number }.sortedBy { it.number }
    override suspend fun getEpisodesBySeason(seasonId: String): List<Episode> {
        check(Regex("\\d+/season/\\d+").matches(seasonId)) { "Saison TMDB invalide" }
        return episodes(document(absolute("tv/$seasonId?language=fr-FR")), seasonId)
    }
    override suspend fun getServers(id: String, videoType: Video.Type): List<Video.Server> = emptyList()
}
