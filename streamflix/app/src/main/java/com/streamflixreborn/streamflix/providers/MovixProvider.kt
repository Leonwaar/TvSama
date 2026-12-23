package com.streamflixreborn.streamflix.providers

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.streamflixreborn.streamflix.extractors.Extractor
import com.streamflixreborn.streamflix.models.Category
import com.streamflixreborn.streamflix.models.Video
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Movix (movix.paris, now movix.ninja) publishes TMDb identifiers and several public JSON
 * APIs. Each API is queried in parallel with its own short budget so one slow backend
 * never delays the others:
 *  - PurStream: native HLS master playlists (French + original audio, French subtitles);
 *  - Wiflix / FStream: players explicitly labelled VF or VOSTFR;
 *  - Anime: Anime-Sama players with their published language;
 *  - Links: community links (language not published).
 * Gated backends (SwiftFlow/VoltaFlux require a Turnstile challenge) are not used.
 */
object MovixProvider : Provider by TmdbProvider("fr"), MediaAliasesProvider {
    override val name = "Movix"
    /** movix.paris no longer resolves (NXDOMAIN since 2026); it redirects users to movix.ninja. */
    internal val LEGACY_HOSTS = setOf("movix.paris", "movix.luxe", "movix.site")
    private const val CURRENT_SITE = "https://movix.ninja/"
    private const val CURRENT_API = "https://api.movix.ninja/"
    override val baseUrl get() = com.streamflixreborn.streamflix.utils.SourceAddresses.current(name, CURRENT_SITE)
        .takeUnless { it.toHttpUrlOrNull()?.host in LEGACY_HOSTS } ?: CURRENT_SITE
    override val logo = "${baseUrl}favicon.ico"
    private val client by lazy {
        OkHttpClient.Builder().dns(com.streamflixreborn.streamflix.utils.DnsResolver.doh)
            .addInterceptor(com.streamflixreborn.streamflix.utils.SourceAddresses.interceptor)
            .connectTimeout(6, TimeUnit.SECONDS).callTimeout(10, TimeUnit.SECONDS).build()
    }
    /** PurStream's CDN answers 403 to a Movix Referer: only a browser User-Agent is sent. */
    internal val STREAM_HEADERS = mapOf("User-Agent" to TvSamaAnimeProvider.USER_AGENT)
    private fun metadata(): Provider = if (com.streamflixreborn.streamflix.utils.UserPreferences.tmdbApiKey.isNotBlank() ||
            com.streamflixreborn.streamflix.BuildConfig.TMDB_API_KEY.let { it.isNotBlank() && it != "null" }) {
        TmdbProvider("fr")
    } else PublicTmdbCatalogue
    override fun aliases(id: String) = PublicTmdbCatalogue.aliases(id)
    override suspend fun search(query: String, page: Int): List<com.streamflixreborn.streamflix.adapters.AppAdapter.Item> {
        return metadata().search(query, page)
    }
    override suspend fun getMovies(page: Int): List<com.streamflixreborn.streamflix.models.Movie> {
        return metadata().getMovies(page)
    }
    override suspend fun getTvShows(page: Int): List<com.streamflixreborn.streamflix.models.TvShow> {
        return metadata().getTvShows(page)
    }
    override suspend fun getMovie(id: String) = metadata().getMovie(id)
    override suspend fun getTvShow(id: String) = metadata().getTvShow(id)
    override suspend fun getEpisodesBySeason(seasonId: String) = metadata().getEpisodesBySeason(seasonId)
    override suspend fun getHome() = listOf(Category("Films", getMovies(1)), Category("Séries", getTvShows(1)))

    private fun server(url: String, label: String, id: String = "$label|$url") = Video.Server(id = id, name = label, src = url)
    private fun host(url: String) = url.toHttpUrlOrNull()?.host?.removePrefix("www.") ?: "lecteur"

    /** Community links: the language is not published, the manager decides from the media. */
    internal fun links(json: String): List<Video.Server> {
        val root = JsonParser.parseString(json).asJsonObject
        if (root.get("success")?.asBoolean != true) return emptyList()
        val data = root.get("data") ?: return emptyList()
        val rows = if (data.isJsonArray) data.asJsonArray.toList() else listOf(data)
        return rows.flatMap { row -> row.asJsonObject.getAsJsonArray("links")?.toList().orEmpty() }
            .mapNotNull { entry: JsonElement ->
                val url = if (entry.isJsonPrimitive) entry.asString else entry.asJsonObject.get("url")?.asString
                url?.toHttpUrlOrNull()?.let { parsed ->
                    val canonicalUrl = parsed.toString()
                    Video.Server(id = canonicalUrl, name = parsed.host, src = canonicalUrl)
                }
            }.distinctBy { it.src }
    }

    /**
     * PurStream masters carry French and original audio renditions plus French subtitles:
     * one playlist is offered once per version, the player then selects the matching audio.
     */
    internal fun purStream(json: String): List<Video.Server> {
        val root = JsonParser.parseString(json).asJsonObject
        return root.getAsJsonArray("sources")?.toList().orEmpty().mapNotNull { it as? JsonObject }.flatMap { source ->
            val url = source.get("url")?.asString?.takeIf { it.startsWith("https://") } ?: return@flatMap emptyList()
            val label = source.get("name")?.asString.orEmpty()
            val quality = Regex("(?i)\\b(2160p|1080p|720p|480p|4k)\\b").find(label)?.value.orEmpty()
            val multi = label.contains("multi", true)
            val versions = when {
                multi -> listOf("VF", "VOSTFR")
                Regex("(?i)vostfr").containsMatchIn(label) -> listOf("VOSTFR")
                Regex("(?i)\\bvf\\b|french").containsMatchIn(label) -> listOf("VF")
                else -> emptyList()
            }
            versions.map { version -> server(url, "PurStream $quality $version".replace("  ", " "), "purstream|$version|$url") }
        }
    }

    /** Wiflix: `players.vf/vostfr` (movie) or `episodes.N.vf/vostfr` (season). */
    internal fun wiflix(json: String, episode: Int?): List<Video.Server> {
        val root = JsonParser.parseString(json).asJsonObject
        if (root.get("success")?.asBoolean != true) return emptyList()
        val players = if (episode == null) root.getAsJsonObject("players")
            else root.getAsJsonObject("episodes")?.getAsJsonObject(episode.toString())
        return labelled(players, "Wiflix")
    }

    /** FStream: `episodes.N.languages.VF/VOSTFR` (season) or `players.VF/VOSTFR` (movie). */
    internal fun fStream(json: String, episode: Int?): List<Video.Server> {
        val root = JsonParser.parseString(json).asJsonObject
        if (root.get("success")?.asBoolean != true) return emptyList()
        val languages = if (episode == null) root.getAsJsonObject("players")
            else root.getAsJsonObject("episodes")?.getAsJsonObject(episode.toString())?.getAsJsonObject("languages")
        return labelled(languages, "FStream")
    }

    private fun labelled(byLanguage: JsonObject?, source: String): List<Video.Server> =
        byLanguage?.entrySet().orEmpty().flatMap { (key, value) ->
            val version = when (key.lowercase()) { "vf", "vff", "vfq" -> "VF"; "vostfr" -> "VOSTFR"; else -> return@flatMap emptyList() }
            value.takeIf { it.isJsonArray }?.asJsonArray?.toList().orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { player ->
                val url = player.get("url")?.asString?.takeIf { it.startsWith("https://") } ?: return@mapNotNull null
                // Movix's own "Mov" redirector is an API page, not a player.
                if (url.contains("/serie/") && url.contains("lang=") || url.contains("moviez.")) return@mapNotNull null
                server(url, "$source ${host(url)} $version")
            }
        }.distinctBy { it.id }

    /** Anime-Sama data relayed by Movix: `[ { seasons: [ { path: "saisonN", episodes: [...] } ] } ]`. */
    internal fun anime(json: String, season: Int, episode: Int): List<Video.Server> {
        val rows = JsonParser.parseString(json).takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        return rows.mapNotNull { it as? JsonObject }.flatMap { anime ->
            anime.getAsJsonArray("seasons")?.toList().orEmpty().mapNotNull { it as? JsonObject }
                .filter { it.get("path")?.asString == "saison$season" }
                .flatMap { it.getAsJsonArray("episodes")?.toList().orEmpty() }
                .mapNotNull { it as? JsonObject }
                .filter { it.get("index")?.asInt == episode }
                .flatMap { it.getAsJsonArray("streaming_links")?.toList().orEmpty() }
                .mapNotNull { it as? JsonObject }
                .flatMap { link ->
                    val version = when (link.get("language")?.asString?.lowercase()) {
                        "vf", "vf1", "vf2" -> "VF"; "vostfr" -> "VOSTFR"; else -> null
                    } ?: return@flatMap emptyList()
                    link.getAsJsonArray("players")?.toList().orEmpty().mapNotNull { it.takeIf { p -> p.isJsonPrimitive }?.asString }
                        .filter { it.startsWith("https://") }
                        .map { url -> server(url, "Anime ${host(url)} $version") }
                }
        }.distinctBy { it.id }
    }

    private val animeCache = ConcurrentHashMap<String, Pair<Long, String>>()

    private fun get(path: String): String? = runCatching {
        client.newCall(Request.Builder().url("${CURRENT_API}$path")
            .header("User-Agent", TvSamaAnimeProvider.USER_AGENT).header("Referer", baseUrl).build()).execute().use {
            if (it.isSuccessful) it.body?.string() else null
        }
    }.getOrNull()

    override suspend fun getServers(id: String, videoType: Video.Type): List<Video.Server> = withContext(Dispatchers.IO) {
        val movie = videoType as? Video.Type.Movie
        val ep = videoType as? Video.Type.Episode
        val tmdb = movie?.id ?: ep!!.tvShow.id
        val season = ep?.season?.number
        val number = ep?.number
        coroutineScope {
            fun query(block: () -> List<Video.Server>) = async {
                withTimeoutOrNull(11_000) { runCatching(block).getOrDefault(emptyList()) }.orEmpty()
            }
            listOf(
                query { get(if (movie != null) "api/purstream/movie/$tmdb/stream" else "api/purstream/tv/$tmdb/stream?season=$season&episode=$number")?.let(::purStream).orEmpty() },
                query { get(if (movie != null) "api/wiflix/movie/$tmdb" else "api/wiflix/tv/$tmdb/$season")?.let { wiflix(it, number) }.orEmpty() },
                query { get(if (movie != null) "api/fstream/movie/$tmdb" else "api/fstream/tv/$tmdb/season/$season")?.let { fStream(it, number) }.orEmpty() },
                query {
                    if (movie != null) emptyList() else {
                        val cached = animeCache[tmdb]?.takeIf { System.currentTimeMillis() - it.first < 30 * 60_000 }?.second
                        val body = cached ?: get("anime/tmdb/tv/$tmdb")?.also { animeCache[tmdb] = System.currentTimeMillis() to it }
                        body?.let { anime(it, season ?: 1, number ?: 1) }.orEmpty()
                    }
                },
                query { get(if (movie != null) "api/links/movie/$tmdb" else "api/links/tv/$tmdb?season=$season&episode=$number")?.let(::links).orEmpty() },
            ).awaitAll().flatten().distinctBy { it.id }
        }
    }

    override suspend fun getVideo(server: Video.Server): Video =
        if (Regex("(?i)\\.(mp4|m3u8)(?:[?#]|$)").containsMatchIn(server.src)) Video(server.src, headers = STREAM_HEADERS,
            type = if (server.src.substringBefore('?').endsWith(".m3u8", true)) "application/x-mpegURL" else "video/mp4")
        else Extractor.extract(server.src, server)
}
