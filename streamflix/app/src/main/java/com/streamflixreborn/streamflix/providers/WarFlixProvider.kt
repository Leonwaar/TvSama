package com.streamflixreborn.streamflix.providers

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.models.*
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** Uses Warflix's published server proxy; no private TMDB key is needed. */
object WarFlixProvider : TvSamaAnimeProvider("WarFlix", "https://warflix.im/"), MediaAliasesProvider {
    override val animation = false
    private val titles = java.util.concurrent.ConcurrentHashMap<String, List<String>>()
    private val originalLanguages = java.util.concurrent.ConcurrentHashMap<String, String>()
    fun originalLanguage(id: String): String? = originalLanguages[id]
    override fun aliases(id: String) = titles[id].orEmpty()
    data class Signals(val popularity: Double, val votes: Int)
    private val rankings = java.util.concurrent.ConcurrentHashMap<String, Signals>()
    fun signals(id: String): Signals? = rankings[id]
    private fun remember(id: String, data: JsonObject, title: String, original: String) {
        titles[id] = listOf(data.string(title), data.string(original)).filter(String::isNotBlank).distinct()
        data.string("original_language").takeIf { it.matches(Regex("[a-z]{2}")) }?.let { originalLanguages[id] = it }
        rankings[id] = Signals(data.get("popularity")?.asDouble?.takeIf { it.isFinite() && it >= 0 } ?: 0.0,
            data.get("vote_count")?.asInt?.coerceAtLeast(0) ?: 0)
    }
    private val genreNames = mapOf(28 to "Action", 12 to "Adventure", 16 to "Animation", 35 to "Comedy", 80 to "Crime", 99 to "Documentary",
        18 to "Drama", 10751 to "Family", 14 to "Fantasy", 36 to "History", 27 to "Horror", 10402 to "Music", 9648 to "Mystery",
        10749 to "Romance", 878 to "Science Fiction", 10770 to "TV Movie", 53 to "Thriller", 10752 to "War", 37 to "Western",
        10759 to "Action & Adventure", 10762 to "Kids", 10763 to "News", 10764 to "Reality", 10765 to "Sci-Fi & Fantasy", 10766 to "Soap",
        10767 to "Talk", 10768 to "War & Politics")
    private suspend fun api(path: String, page: Int = 1, query: String = ""): JsonObject =
        JsonParser.parseString(document(absolute("${if (path.startsWith("/search/")) "search" else "home"}?action=api_dispatch&endpoint=${query(path)}&page=$page&query=${query(query)}")).text()).asJsonObject
    private fun JsonObject.string(key: String) = get(key)?.takeUnless { it.isJsonNull }?.asString.orEmpty()
    private fun image(path: String) = path.takeIf { it.isNotBlank() }?.let { "https://image.tmdb.org/t/p/w500$it" }
    private fun genres(data: JsonObject) = data.getAsJsonArray("genres")?.map { value ->
        val genre = value.asJsonObject
        Genre(genre.string("id"), genre.string("name"))
    } ?: data.getAsJsonArray("genre_ids")?.mapNotNull { value -> genreNames[value.asInt]?.let { Genre(value.asString, it) } }.orEmpty()
    private fun movie(data: JsonObject) = Movie(absolute("film/${data.string("id")}"), data.string("title"), overview = data.string("overview"), released = data.string("release_date"),
        poster = image(data.string("poster_path")), banner = image(data.string("backdrop_path")), imdbId = data.string("imdb_id").ifBlank { null }, genres = genres(data), rating = data.get("vote_average")?.asDouble)
        .also { remember(it.id, data, "title", "original_title") }
    private fun show(data: JsonObject) = TvShow(absolute("series/${data.string("id")}"), data.string("name"), overview = data.string("overview"), released = data.string("first_air_date"),
        poster = image(data.string("poster_path")), banner = image(data.string("backdrop_path")), genres = genres(data), rating = data.get("vote_average")?.asDouble)
        .also { remember(it.id, data, "name", "original_name") }
    override suspend fun getHome() = listOf(Category("Films", getMovies(1)), Category("Séries", getTvShows(1)))
    override suspend fun getMovies(page: Int) = api("/movie/popular", page).getAsJsonArray("results").map { movie(it.asJsonObject) }
    suspend fun cinemaMovies(): List<Movie> {
        val today = java.time.LocalDate.now()
        return api("/movie/now_playing").getAsJsonArray("results").map { it.asJsonObject }.filter { item ->
            val date = runCatching { java.time.LocalDate.parse(item.string("release_date")) }.getOrNull()
            date != null && !date.isAfter(today) && !date.isBefore(today.minusMonths(6))
        }.sortedByDescending { it.get("popularity")?.asDouble ?: 0.0 }.map(::movie)
    }
    override suspend fun getTvShows(page: Int) = api("/tv/popular", page).getAsJsonArray("results").map { show(it.asJsonObject) }
    override suspend fun search(query: String, page: Int): List<AppAdapter.Item> = coroutineScope {
        val movies = async { api("/search/movie", page, query).getAsJsonArray("results").map { movie(it.asJsonObject) } }
        val shows = async { api("/search/tv", page, query).getAsJsonArray("results").map { show(it.asJsonObject) } }
        movies.await() + shows.await()
    }
    override suspend fun getMovie(id: String) = movie(api("/movie/${id.trimEnd('/').substringAfterLast('/')}"))
    override suspend fun getTvShow(id: String): TvShow {
        val number = id.substringBefore('#').trimEnd('/').substringAfterLast('/')
        val data = api("/tv/$number")
        val seasons = data.getAsJsonArray("seasons").mapNotNull { entry ->
            val season = entry.asJsonObject
            val n = season.get("season_number").asInt
            if (season.get("episode_count")?.asInt == 0) null else Season("${absolute("series/$number")}#season=$n", n, season.string("name"))
        }
        return show(data).copy(seasons = seasons)
    }
    override suspend fun getEpisodesBySeason(seasonId: String): List<Episode> {
        val id = seasonId.substringBefore('#').trimEnd('/').substringAfterLast('/')
        val season = seasonId.substringAfter("#season=").toInt()
        return api("/tv/$id/season/$season").getAsJsonArray("episodes").map { entry ->
            val ep = entry.asJsonObject
            val number = ep.get("episode_number").asInt
            Episode("${absolute("series/$id")}#season=$season&episode=$number", number, title = ep.string("name"), overview = ep.string("overview"))
        }
    }
    internal fun servers(script: String, type: Video.Type): List<Video.Server> {
        val section = script.substringAfter(if (type is Video.Type.Movie) "window.MOVIE_SERVERS = [" else "window.TV_SERVERS = [").substringBefore("];", "")
        if (section.isEmpty()) return emptyList()
        return Regex("""S\("([^"]+)",\s*(tmdb|imdb),[^`]+`([^`]+)`\)""").findAll(section).mapNotNull { match ->
            val id = if (match.groupValues[2] == "imdb") when (type) { is Video.Type.Movie -> type.imdbId; is Video.Type.Episode -> type.tvShow.imdbId }
                else when (type) { is Video.Type.Movie -> type.id.substringAfterLast('/'); is Video.Type.Episode -> type.tvShow.id.substringAfterLast('/') }
            if (id.isNullOrBlank()) return@mapNotNull null
            val url = match.groupValues[3].replace("\${t}", id)
                .replace("\${s}", (type as? Video.Type.Episode)?.season?.number?.toString().orEmpty())
                .replace("\${e}", (type as? Video.Type.Episode)?.number?.toString().orEmpty())
            if (url.contains("\${") || !url.startsWith("https://")) null else Video.Server(url, match.groupValues[1], url)
        }.toList()
    }
    override suspend fun getServers(id: String, videoType: Video.Type): List<Video.Server> {
        val published = servers(document(absolute("embed/embed.php")).text(), videoType)
        val french = if (published.any { it.name.startsWith("French", true) })
            kotlinx.coroutines.withTimeoutOrNull(8_000) {
                com.streamflixreborn.streamflix.extractors.FrembedExtractor(FrembedProvider.baseUrl).servers(videoType)
            }.orEmpty() else emptyList()
        return (french + published).distinctBy { it.src }
    }
}
