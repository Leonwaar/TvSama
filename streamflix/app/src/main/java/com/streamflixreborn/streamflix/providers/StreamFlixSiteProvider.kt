package com.streamflixreborn.streamflix.providers

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.models.Episode
import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.TvShow
import com.streamflixreborn.streamflix.models.Video
import com.streamflixreborn.streamflix.utils.MediaAudioLanguage
import com.streamflixreborn.streamflix.utils.NetworkClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * stream-flix.buzz (listed by OùStreamer as "Streamflix"): a French single-page site whose
 * catalogue is keyed by TMDb id and whose films are plain MP4 files. Only films are read: the
 * site keeps series and anime for its paying members, and that is not worked around.
 */
object StreamFlixSiteProvider : TvSamaAnimeProvider("StreamFlix", "https://stream-flix.buzz/") {
    override val animation = false

    private val client by lazy { NetworkClient.default.newBuilder().callTimeout(12, TimeUnit.SECONDS).build() }
    // The media host refuses requests that announce a page navigation, like CineAndStream's.
    private val media by lazy { okhttp3.OkHttpClient.Builder().dns(com.streamflixreborn.streamflix.utils.DnsResolver.doh)
        .connectTimeout(5, TimeUnit.SECONDS).callTimeout(8, TimeUnit.SECONDS).build() }

    private fun JsonObject.text(name: String) = get(name)?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf(String::isNotBlank)
    private fun image(path: String?, size: String) = path?.takeIf { it.startsWith("/") }?.let { "https://image.tmdb.org/t/p/$size$it" }

    /** The site's film id is the TMDb id: `…/movie/27205`. */
    fun movieId(tmdb: Int) = "${baseUrl}movie/$tmdb"
    internal fun tmdbOf(id: String) = id.trimEnd('/').substringAfterLast('/').toIntOrNull()

    /** The language the site states in the file's path (`/VF/`, `/VOSTFR/`, `/VO/`), or null. */
    internal fun declaredLanguage(videoUrl: String): String? =
        Regex("/(VOSTFR|VF|VO|VFF|VFQ|TRUEFRENCH)/", RegexOption.IGNORE_CASE).find(videoUrl)?.groupValues?.get(1)?.uppercase()?.let {
            when (it) { "VFF", "VFQ", "TRUEFRENCH" -> "VF"; else -> it }
        }

    /** A film the site can play: active, with an https MP4/HLS file. */
    internal fun film(record: JsonObject): Pair<Movie, String>? {
        if (record.get("is_active")?.takeIf { it.isJsonPrimitive }?.asBoolean == false) return null
        val tmdb = record.text("tmdb_id")?.toIntOrNull()?.takeIf { it > 0 } ?: return null
        val title = record.text("title") ?: record.text("original_title") ?: return null
        val file = record.text("video_url")?.toHttpUrlOrNull()?.takeIf { it.isHttps }?.toString() ?: return null
        return Movie(movieId(tmdb), title, record.text("overview"), record.text("release_date")?.take(10),
            runtime = record.text("runtime")?.toIntOrNull()?.takeIf { it > 0 },
            poster = image(record.text("poster_path"), "w342"), banner = image(record.text("backdrop_path"), "w780")) to file
    }

    private suspend fun json(path: String) = withContext(Dispatchers.IO) {
        client.newCall(Request.Builder().url(baseUrl + path).header("Accept", "application/json")
            .header("Referer", baseUrl).build()).execute().use { response ->
            check(response.isSuccessful) { "$name : HTTP ${response.code}" }
            JsonParser.parseString(response.body?.string().orEmpty())
        }
    }

    private suspend fun record(id: String): Pair<Movie, String> {
        val tmdb = tmdbOf(id) ?: error("$name : identifiant de film invalide")
        val data = json("api/catalog/by-tmdb/movie/$tmdb")
        return data.takeIf { it.isJsonObject }?.asJsonObject?.let(::film) ?: error("$name : film absent ou sans fichier")
    }

    override suspend fun getHome() = emptyList<com.streamflixreborn.streamflix.models.Category>()
    override suspend fun getMovies(page: Int): List<Movie> = emptyList()
    override suspend fun getTvShows(page: Int): List<TvShow> = emptyList()
    override suspend fun search(query: String, page: Int): List<AppAdapter.Item> {
        if (page > 1 || query.trim().length < 2) return emptyList()
        val data = json("api/home/search?q=${URLEncoder.encode(query.trim(), "UTF-8")}&limit=24")
        val movies = data.takeIf { it.isJsonObject }?.asJsonObject?.get("movies")?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        return movies.mapNotNull { it.takeIf { e -> e.isJsonObject }?.asJsonObject?.let(::film)?.first }.distinctBy { it.id }
    }
    override suspend fun getMovie(id: String) = record(id).first
    override suspend fun getTvShow(id: String): TvShow = error("$name : films uniquement (les séries sont réservées aux membres du site)")
    override suspend fun getEpisodesBySeason(seasonId: String): List<Episode> = emptyList()

    internal fun servers(file: String) = listOf(Video.Server(file, listOfNotNull("StreamFlix", declaredLanguage(file)).joinToString(" "), file))
    override suspend fun getServers(id: String, videoType: Video.Type) = servers(record(id).second)

    /** French when the file's audio says so, or when the site says VF and the audio names no other language. */
    internal fun confirmedFrench(file: String, languages: List<String>) = languages.any(MediaAudioLanguage::isFrench) ||
        declaredLanguage(file) == "VF" && languages.all { it == "und" || it.isBlank() }

    override suspend fun getVideo(server: Video.Server): Video {
        val video = Video(server.src, headers = mapOf("Referer" to baseUrl))
        val languages = withContext(Dispatchers.IO) { runCatching { MediaAudioLanguage.read(video, media) }.getOrDefault(emptyList()) }
        check(confirmedFrench(server.src, languages) || declaredLanguage(server.src) == "VOSTFR") {
            "$name : audio français non confirmé (${languages.joinToString().ifBlank { "illisible" }})"
        }
        return video
    }
}
