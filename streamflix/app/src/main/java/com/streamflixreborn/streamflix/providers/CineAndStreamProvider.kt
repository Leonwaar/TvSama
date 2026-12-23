package com.streamflixreborn.streamflix.providers

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.models.Category
import com.streamflixreborn.streamflix.models.Episode
import com.streamflixreborn.streamflix.models.Genre
import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.TvShow
import com.streamflixreborn.streamflix.models.Video
import com.streamflixreborn.streamflix.utils.MediaAudioLanguage
import com.streamflixreborn.streamflix.utils.NetworkClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.jsoup.Jsoup

/**
 * Small film catalogue published by a single-page site. The site's public, read-only access is read
 * from its own script on each run, so nothing is stored in the app and a rotation is followed.
 */
object CineAndStreamProvider : TvSamaAnimeProvider("CineAndStream", "https://cineandstream.netlify.app/"), CatalogueCacheProvider {
    internal class Access(val address: String, val key: String)
    internal class Film(val movie: Movie, val player: String)

    override val animation = false
    override val logo get() = "${baseUrl}favicon.png"
    private val lock = Mutex()
    @Volatile private var cache: Pair<Long, List<Film>>? = null
    private val client by lazy { NetworkClient.default.newBuilder().callTimeout(12, java.util.concurrent.TimeUnit.SECONDS).build() }

    // The shared client announces a page navigation, which the MP4 host refuses for a media file.
    private val media by lazy { okhttp3.OkHttpClient.Builder().dns(com.streamflixreborn.streamflix.utils.DnsResolver.doh)
        .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS).callTimeout(8, java.util.concurrent.TimeUnit.SECONDS).build() }

    internal fun script(page: String): String? = Regex("""src="(/assets/index-[\w-]+\.js)"""").find(page)?.groupValues?.get(1)

    /** Only the visitor ("anon") role is accepted. */
    internal fun access(script: String): Access? {
        val address = Regex("""https://[a-z0-9]+\.supabase\.co""").find(script)?.value ?: return null
        val key = Regex("""eyJ[\w-]+\.(eyJ[\w-]+)\.[\w-]+""").findAll(script).firstOrNull { match ->
            runCatching { JsonParser.parseString(String(java.util.Base64.getUrlDecoder().decode(match.groupValues[1])))
                .asJsonObject["role"].asString == "anon" }.getOrDefault(false)
        }?.value ?: return null
        return Access(address, key)
    }

    /** The site stores either an address or the host's complete iframe code. */
    internal fun player(value: String?): String? {
        val raw = value.orEmpty().trim()
        val address = if (raw.contains("<iframe", true)) Jsoup.parse(raw).selectFirst("iframe[src]")?.attr("src").orEmpty() else raw
        return address.trim().toHttpUrlOrNull()?.takeIf { it.isHttps }?.toString()
    }

    private fun JsonObject.text(name: String) = get(name)?.takeIf { it.isJsonPrimitive }?.asString?.takeIf(String::isNotBlank)

    internal fun films(records: JsonArray, site: String): List<Film> = records.mapNotNull { element ->
        val record = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
        val id = record.text("id") ?: return@mapNotNull null
        val title = record.text("title")?.replace('\u00a0', ' ')?.trim() ?: return@mapNotNull null
        val player = player(record.text("video_url")) ?: return@mapNotNull null
        Film(Movie("${site}movie/$id", title, record.text("description"), record.text("release_date"),
            runtime = record.text("runtime")?.toIntOrNull(), poster = record.text("poster_url"), banner = record.text("backdrop_url"),
            genres = record["genres"]?.takeIf { it.isJsonArray }?.asJsonArray.orEmpty().filter { it.isJsonPrimitive }
                .map { Genre(it.asString, it.asString) }), player)
    }.distinctBy { it.movie.id }

    private fun JsonArray?.orEmpty(): JsonArray = this ?: JsonArray()

    private val marks = Regex("\\p{M}+")
    private val separators = Regex("[^\\p{L}\\p{N}]+")
    private fun words(value: String) = java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFD)
        .replace(marks, "").lowercase().split(separators).filter(String::isNotBlank)

    internal fun matches(title: String, query: String): Boolean {
        val wanted = words(query)
        val known = words(title)
        return wanted.isNotEmpty() && wanted.all { word -> known.any { it.startsWith(word) } }
    }

    private fun fetch(url: String, access: Access? = null): String = client.newCall(Request.Builder().url(url)
        .apply { access?.let { header("apikey", it.key).header("Authorization", "Bearer ${it.key}") } }.build()).execute().use { response ->
        check(response.isSuccessful) { "$name : HTTP ${response.code}" }
        response.body?.string().orEmpty()
    }

    private suspend fun catalogue(): List<Film> = lock.withLock {
        cache?.takeIf { System.currentTimeMillis() - it.first < 30 * 60_000L }?.let { return@withLock it.second }
        withContext(Dispatchers.IO) {
            val path = script(fetch(baseUrl)) ?: error("$name : page du site modifiée")
            val access = access(fetch(absolute(path))) ?: error("$name : catalogue public introuvable")
            val records = JsonParser.parseString(fetch("${access.address}/rest/v1/movies?select=id,title,description,poster_url," +
                "backdrop_url,release_date,runtime,genres,video_url&order=tmdb_popularity.desc.nullslast,id&limit=1000", access)).asJsonArray
            films(records, baseUrl).also { cache = System.currentTimeMillis() to it }
        }
    }

    override suspend fun clearCatalogueCache(beforeMillis: Long) = lock.withLock {
        if ((cache?.first ?: Long.MAX_VALUE) < beforeMillis) cache = null
    }

    private suspend fun film(id: String) = id.trimEnd('/').substringAfterLast('/').let { key ->
        catalogue().firstOrNull { it.movie.id.endsWith("/$key") } ?: error("$name : film retiré du catalogue")
    }

    override suspend fun getHome() = listOf(Category("Films", getMovies(1)))
    override suspend fun getMovies(page: Int) = catalogue().drop((page - 1) * 40).take(40).map { it.movie }
    override suspend fun getTvShows(page: Int): List<TvShow> = emptyList()
    override suspend fun search(query: String, page: Int): List<AppAdapter.Item> =
        if (page > 1) emptyList() else catalogue().map { it.movie }.filter { matches(it.title, query) }
    override suspend fun getMovie(id: String) = film(id).movie
    override suspend fun getTvShow(id: String): TvShow = error("$name : films uniquement")
    override suspend fun getEpisodesBySeason(seasonId: String): List<Episode> = emptyList()

    // The label stays neutral: the language comes from the file, checked in getVideo.
    internal fun servers(player: String) = listOf(Video.Server(player, when {
        Regex("(?i)\\.(mp4|m3u8)(?:[?#]|$)").containsMatchIn(player) -> "Direct"
        else -> player.toHttpUrlOrNull()?.host.orEmpty().removePrefix("www.").substringBefore('.').replaceFirstChar(Char::uppercase)
    }, player))
    override suspend fun getServers(id: String, videoType: Video.Type) = servers(film(id).player)

    /** Films whose file declares no language, confirmed French by listening to several excerpts. */
    private val heardInFrench = setOf(
        "103D76H7D2", "2TCCz.aaa.mp4", "3ejwJKRXyU", "4KKognvUOd", "4R4zedBbfc", "4mAIz.aaa.mp4",
        "8C3Wz.aaa.mp4", "9zAfky4GNf", "KptnxWYWbq", "OkJmDMYtAu", "PiYNXZmZ77", "SFYzKkrrLL",
        "WCwLcfG4WJ", "YVbZz.aaa.mp4", "a4sDKOIQUF", "i1efUhaXnR", "lQM0gGLM2D", "mMeoWWqjLx",
        "oVbZz.aaa.mp4", "pdvnXxWE9a", "tb1lzwhBqI", "uV6z7trOyW",
    )

    internal fun confirmedFrench(player: String, languages: List<String>) = languages.any(MediaAudioLanguage::isFrench) ||
        languages.isNotEmpty() && languages.all { it == "und" } && player.substringBefore('?').substringAfterLast('/') in heardInFrench

    override suspend fun getVideo(server: Video.Server): Video {
        val video = super.getVideo(server)
        val languages = withContext(Dispatchers.IO) { MediaAudioLanguage.read(video, media) }
        check(confirmedFrench(server.src, languages)) { "$name : audio français non confirmé (${languages.joinToString().ifBlank { "illisible" }})" }
        return video
    }
}
