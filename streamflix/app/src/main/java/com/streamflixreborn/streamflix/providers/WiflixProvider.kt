package com.streamflixreborn.streamflix.providers

import com.tanasi.retrofit_jsoup.converter.JsoupConverterFactory
import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.extractors.Extractor
import com.streamflixreborn.streamflix.models.Category
import com.streamflixreborn.streamflix.models.Episode
import com.streamflixreborn.streamflix.models.Genre
import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.People
import com.streamflixreborn.streamflix.models.Season
import com.streamflixreborn.streamflix.models.TvShow
import com.streamflixreborn.streamflix.models.Video
import com.streamflixreborn.streamflix.utils.DnsResolver
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import com.streamflixreborn.streamflix.utils.UserPreferences
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path

object WiflixProvider : Provider, ProviderPortalUrl, ProviderConfigUrl {

    override val name = "Wiflix"

    override val defaultPortalUrl: String = "https://ww1.wiflix-adresses.fun/"
    override val portalUrl: String = defaultPortalUrl
        get() {
            val cachePortalURL = UserPreferences.getProviderCache(this, UserPreferences.PROVIDER_PORTAL_URL)
            return cachePortalURL.ifEmpty{ field }
        }

    override val defaultBaseUrl: String = "https://flemmix.land/"
    override val baseUrl: String = defaultBaseUrl
        get() {
            val cacheURL = UserPreferences.getProviderCache(this, UserPreferences.PROVIDER_URL)
            val addresses = com.streamflixreborn.streamflix.utils.SourceAddresses
            val current = addresses.current(name, cacheURL.ifEmpty { field })
            if (current.trimEnd('/') == "https://flemmix.rip") {
                addresses.update(name, current, defaultBaseUrl)
                return defaultBaseUrl
            }
            return current
        }

    override val logo: String
        get() {
            var cacheLogo = UserPreferences.getProviderCache(this,UserPreferences.PROVIDER_LOGO)
            return cacheLogo.ifEmpty { "" }
        }

    override val language = "fr"
    override val changeUrlMutex = Mutex()

    private lateinit var service: Service
    private var serviceInitialized = false
    private val initializationMutex = Mutex()

    // Flag to track if more search results are available. Set to false when API returns fewer items than requested.
    // This prevents querying non-existent pages that could return random/incorrect results.
    private var hasMore = true

    override suspend fun getHome(): List<Category> {
        initializeService()
        val document = service.getHome()

        val categories = mutableListOf<Category>()

        categories.add(
            Category(
                name = "TOP Séries",
                list = document.select("div.block-main").getOrNull(0)?.select("div.mov")?.map {
                    TvShow(
                        id = it.selectFirst("a.mov-t")
                            ?.attr("href")?.substringAfterLast("/")
                            ?: "",
                        title = listOfNotNull(
                            it.selectFirst("a.mov-t")?.text(),
                            it.selectFirst("span.block-sai")?.text(),
                        ).joinToString(" - "),
                        poster = it.selectFirst("img")
                            ?.attr("src")?.let { src -> java.net.URI(baseUrl).resolve(src).toString() },
                    )
                } ?: emptyList(),
            )
        )

        categories.add(
            Category(
                name = "TOP Films",
                list = document.select("div.block-main").getOrNull(1)?.select("div.mov")?.map {
                    Movie(
                        id = it.selectFirst("a.mov-t")
                            ?.attr("href")?.substringAfterLast("/")
                            ?: "",
                        title = it.selectFirst("a.mov-t")
                            ?.text()
                            ?: "",
                        poster = it.selectFirst("img")
                            ?.attr("src")?.let { src -> java.net.URI(baseUrl).resolve(src).toString() },
                    )
                } ?: emptyList(),
            )
        )
        categories.add(
            Category(
                name = "Films Anciens",
                list = document.select("div.block-main").getOrNull(2)?.select("div.mov")?.map {
                    Movie(
                        id = it.selectFirst("a.mov-t")
                            ?.attr("href")?.substringAfterLast("/")
                            ?: "",
                        title = it.selectFirst("a.mov-t")
                            ?.text()
                            ?: "",
                        poster = it.selectFirst("img")
                            ?.attr("src")?.let { src -> java.net.URI(baseUrl).resolve(src).toString() },
                    )
                } ?: emptyList(),
            )
        )

        return categories
    }

    suspend fun ignoreSource(source: String): Boolean {
        if (arrayOf("netu", "vudeo").any { it.equals(source, true)})
            return true
        return false
    }

    override suspend fun search(query: String, page: Int): List<AppAdapter.Item> {
        initializeService()

        if (page <= 1) {
            hasMore = true
        }

        if (query.isEmpty()) {
            val document = service.getHome()

            val genres = document.select("div.side-b").getOrNull(1)?.select("ul li")?.map {
                Genre(
                    id = it.selectFirst("a")
                        ?.attr("href")?.substringBeforeLast("/")?.substringAfterLast("/")
                        ?: "",
                    name = it.selectFirst("a")
                        ?.text()
                        ?: "",
                )
            } ?: emptyList()

            return genres
        }

        if (page > 1 && !hasMore) return emptyList()

        val document = service.search(
            story = query,
            searchStart = page,
        )

        // Exclude div.mov elements inside #no-results-rec (these are hidden recommendations,
        // shown via JS only when there are no real search results).
        val results = document.select("div.mov")
            .filter { el -> el.parents().none { parent -> parent.id() == "no-results-rec" } }
            .mapNotNull {
            val showId = it.selectFirst("a.mov-t")
                ?.attr("href")?.substringAfterLast("/")
                ?: ""
            val showPoster = it.selectFirst("img")
                ?.attr("src")?.let { src -> java.net.URI(baseUrl).resolve(src).toString() }

            val href = it.selectFirst("a.mov-t")
                ?.attr("href")
                ?: ""
            if (href.contains("film-en-streaming/") || href.contains("film-ancien/")) {
                Movie(
                    id = showId,
                    title = it.selectFirst("a.mov-t")
                        ?.text()
                        ?: "",
                    poster = showPoster,
                )
            } else if (href.contains("serie-en-streaming/") || href.contains("vf/")) {
                TvShow(
                    id = showId,
                    title = listOfNotNull(
                        it.selectFirst("a.mov-t")?.text(),
                        it.selectFirst("span.block-sai")?.text(),
                    ).joinToString(" - "),
                    poster = showPoster,
                )
            } else {
                null
            }
        }

        val navElement = document.selectFirst(".navigation")
        hasMore = if (navElement != null) {
            val pageNumbers = navElement.select("a, span")
                .mapNotNull { it.text().trim().toIntOrNull() }
            val maxPage = pageNumbers.maxOrNull() ?: 1
            maxPage > page
        } else {
            results.size >= 20
        }

        return results
    }

    override suspend fun getMovies(page: Int): List<Movie> {
        initializeService()
        val documents = coroutineScope {
            val recent = async { try { service.getMovies(page) } catch (e: HttpException) { if (e.code() == 404) null else throw e } }
            val archive = async { try { service.getOldMovies(page) } catch (e: HttpException) { if (e.code() == 404) null else throw e } }
            listOfNotNull(recent.await(), archive.await())
        }

        val movies = documents.flatMap { it.select("div.mov") }.map {
            Movie(
                id = it.selectFirst("a.mov-t")
                    ?.attr("href")?.substringAfterLast("/")
                    ?: "",
                title = it.selectFirst("a.mov-t")
                    ?.text()
                    ?: "",
                poster = it.selectFirst("img")
                    ?.attr("src")?.let { src -> java.net.URI(baseUrl).resolve(src).toString() },
            )
        }

        return movies.distinctBy { it.id }
    }

    override suspend fun getTvShows(page: Int): List<TvShow> {
        initializeService()
        val document = service.getTvShows(page)

        val tvShows = document.select("div.mov").map {
            TvShow(
                id = it.selectFirst("a.mov-t")
                    ?.attr("href")?.substringAfterLast("/")
                    ?: "",
                title = listOfNotNull(
                    it.selectFirst("a.mov-t")?.text(),
                    it.selectFirst("span.block-sai")?.text(),
                ).joinToString(" - "),
                poster = it.selectFirst("img")
                    ?.attr("src")?.let { src -> java.net.URI(baseUrl).resolve(src).toString() },
            )
        }

        return tvShows
    }

    override suspend fun getMovie(id: String): Movie {
        initializeService()
        val document = service.getMovie(id)

        val movie = Movie(
            id = id,
            title = document.selectFirst("header.full-title h1")
                ?.text()
                ?: "",
            overview = document.selectFirst("div.screenshots-full")
                ?.ownText()
                ?.substringAfter("en Streaming Complet:")
                ?.trim(),
            released = document.select("ul.mov-list li")
                .find {
                    it.selectFirst("div.mov-label")?.text()?.contains("Date de sortie") == true
                }
                ?.selectFirst("div.mov-desc")
                ?.text()?.trim(),
            runtime = document.select("ul.mov-list li")
                .find { it.selectFirst("div.mov-label")?.text()?.contains("Durée") == true }
                ?.selectFirst("div.mov-desc")
                ?.text()?.let {
                    val hours = it.substringBefore("h").toIntOrNull() ?: 0
                    val minutes =
                        it.substringBeforeLast("min").substringAfterLast("h").trim().toIntOrNull() ?: 0
                    hours * 60 + minutes
                }?.takeIf { it != 0 },
            quality = document.select("ul.mov-list li")
                .find { it.selectFirst("div.mov-label")?.text()?.contains("Qualité") == true }
                ?.selectFirst("div.mov-desc")
                ?.text(),
            poster = document.selectFirst("img#posterimg")
                ?.attr("src")?.let { java.net.URI(baseUrl).resolve(it).toString() },

            genres = document.select("ul.mov-list li")
                .find { it.selectFirst("div.mov-label")?.text()?.contains("GENRE") == true }
                ?.select("div.mov-desc a")?.mapNotNull {
                    if (it.text() == "Film") return@mapNotNull null

                    Genre(
                        id = it.attr("href").substringBeforeLast("/").substringAfterLast("/"),
                        name = it.text(),
                    )
                }
                ?: emptyList(),
            directors = document.select("ul.mov-list li")
                .find { it.selectFirst("div.mov-label")?.text()?.contains("ALISATEUR") == true }
                ?.selectFirst("div.mov-desc span")
                ?.let { element ->
                    element.text()
                        .split(", ")
                        .mapIndexed { index, name ->
                            People(
                                id = "director$index",
                                name = name,
                            )
                        }
                }
                ?: emptyList(),
            cast = document.select("ul.mov-list li")
                .find { it.selectFirst("div.mov-label")?.text()?.contains("ACTEURS") == true }
                ?.select("div.mov-desc a")?.map {
                    People(
                        id = it.attr("href").substringBeforeLast("/").substringAfterLast("/"),
                        name = it.text(),
                    )
                }
                ?: emptyList(),
            recommendations = document.select("div.related div.item").mapNotNull {
                if (it.hasClass("cloned")) return@mapNotNull null

                val showId = it.selectFirst("a")
                    ?.attr("href")?.substringAfterLast("/")
                    ?: ""
                val showTitle = it.selectFirst("span.title1")
                    ?.text()
                    ?: ""
                val showPoster = it.selectFirst("img")
                    ?.attr("src")?.let { src -> java.net.URI(baseUrl).resolve(src).toString() }

                val href = it.selectFirst("a")
                    ?.attr("href")
                    ?: ""
                if (href.contains("film-en-streaming/") || href.contains("film-ancien/")) {
                    Movie(
                        id = showId,
                        title = showTitle,
                        poster = showPoster,
                    )
                } else if (href.contains("serie-en-streaming/") || href.contains("vf/")) {
                    TvShow(
                        id = showId,
                        title = showTitle,
                        poster = showPoster,
                    )
                } else {
                    null
                }
            }
        )

        return movie
    }

    override suspend fun getTvShow(id: String): TvShow {
        initializeService()
        val document = service.getTvShow(id)
        val title = document.selectFirst("header.full-title h1")
            ?.text()
            ?: ""
        val seasonNumber = title.substringAfter("Saison ").trim().toIntOrNull() ?: 0
        val tvShow = TvShow(
            id = id,
            title = title,
            overview = document.select("ul.mov-list li")
                .find { it.selectFirst("div.mov-label")?.text()?.contains("Synopsis") == true }
                ?.selectFirst("div.mov-desc")
                ?.text()
                ?.substringAfter("en Streaming Complet:")
                ?.trim(),
            released = document.select("ul.mov-list li")
                .find {
                    it.selectFirst("div.mov-label")?.text()?.contains("Date de sortie") == true
                }
                ?.selectFirst("div.mov-desc")
                ?.text()?.trim(),
            runtime = document.select("ul.mov-list li")
                .find { it.selectFirst("div.mov-label")?.text()?.contains("Durée") == true }
                ?.selectFirst("div.mov-desc")
                ?.text()?.let {
                    val hours = it.substringBefore("h").toIntOrNull() ?: 0
                    val minutes =
                        it.substringBeforeLast(" mn").substringAfterLast(" ").toIntOrNull() ?: 0
                    hours * 60 + minutes
                }?.takeIf { it != 0 },
            poster = document.selectFirst("img#posterimg")
                ?.attr("src")?.let { java.net.URI(baseUrl).resolve(it).toString() },

            seasons = listOfNotNull(
                Season(
                    id = "$id/blocvostfr",
                    title = "Épisodes - VOSTFR",
                    number = seasonNumber
                ).takeIf { document.select("div.blocvostfr ul.eplist li").size > 0 },
                Season(
                    id = "$id/blocfr",
                    title = "Épisodes - VF",
                    number = seasonNumber
                ).takeIf { document.select("div.blocfr ul.eplist li").size > 0 },
            ),
            directors = document.select("ul.mov-list li")
                .find { it.selectFirst("div.mov-label")?.text()?.contains("ALISATEUR") == true }
                ?.selectFirst("div.mov-desc span")
                ?.let { element ->
                    element.text()
                        .split(", ")
                        .mapIndexed { index, name ->
                            People(
                                id = "director$index",
                                name = name,
                            )
                        }
                }
                ?: emptyList(),
            cast = document.select("ul.mov-list li")
                .find { it.selectFirst("div.mov-label")?.text()?.contains("ACTEURS") == true }
                ?.select("div.mov-desc a")?.map {
                    People(
                        id = it.attr("href").substringBeforeLast("/").substringAfterLast("/"),
                        name = it.text(),
                    )
                }
                ?: emptyList(),
            recommendations = document.select("div.related div.item").mapNotNull {
                if (it.hasClass("cloned")) return@mapNotNull null

                val showId = it.selectFirst("a")
                    ?.attr("href")?.substringAfterLast("/")
                    ?: ""
                val showTitle = it.selectFirst("span.title1")
                    ?.text()
                    ?: ""
                val showPoster = it.selectFirst("img")
                    ?.attr("src")?.let { src -> java.net.URI(baseUrl).resolve(src).toString() }

                val href = it.selectFirst("a")
                    ?.attr("href")
                    ?: ""
                if (href.contains("film-en-streaming/") || href.contains("film-ancien/")) {
                    Movie(
                        id = showId,
                        title = showTitle,
                        poster = showPoster,
                    )
                } else if (href.contains("serie-en-streaming/") || href.contains("vf/")) {
                    TvShow(
                        id = showId,
                        title = showTitle,
                        poster = showPoster,
                    )
                } else {
                    null
                }
            }
        )

        return tvShow
    }

    override suspend fun getEpisodesBySeason(seasonId: String): List<Episode> {
        initializeService()
        val (tvShowId, className) = seasonId.split("/")

        val document = service.getTvShow(tvShowId)

        val episodes = document.select("div.$className ul.eplist li").map {
            Episode(
                id = "$tvShowId/${it.attr("rel")}",
                number = it.text().substringAfter("Episode ").toIntOrNull() ?: 0,
                title = it.text(),
            )
        }

        return episodes
    }

    override suspend fun getGenre(id: String, page: Int): Genre {
        initializeService()
        val document = service.getGenre(id, page)

        val genre = Genre(
            id = id,
            name = "",

            shows = document.select("div.mov").map {
                Movie(
                    id = it.selectFirst("a.mov-t")
                        ?.attr("href")?.substringAfterLast("/")
                        ?: "",
                    title = it.selectFirst("a.mov-t")
                        ?.text()
                        ?: "",
                    poster = it.selectFirst("img")
                        ?.attr("src")?.let { src -> java.net.URI(baseUrl).resolve(src).toString() },
                )
            },
        )

        return genre
    }

    override suspend fun getPeople(id: String, page: Int): People {
        initializeService()
        val document = try {
            service.getPeople(id, page)
        } catch (e: HttpException) {
            when (e.code()) {
                404 -> return People(id, "")
                else -> throw e
            }
        }


        val people = People(
            id = id,
            name = "",

            filmography = document.select("div.mov").mapNotNull {
                val showId = it.selectFirst("a.mov-t")
                    ?.attr("href")?.substringAfterLast("/")
                    ?: ""
                val showPoster = it.selectFirst("img")
                    ?.attr("src")?.let { src -> java.net.URI(baseUrl).resolve(src).toString() }

                val href = it.selectFirst("a.mov-t")
                    ?.attr("href")
                    ?: ""
                if (href.contains("film-en-streaming/") || href.contains("film-ancien/")) {
                    Movie(
                        id = showId,
                        title = it.selectFirst("a.mov-t")
                            ?.text()
                            ?: "",
                        poster = showPoster,
                    )
                } else if (href.contains("serie-en-streaming/") || href.contains("vf/")) {
                    TvShow(
                        id = showId,
                        title = listOfNotNull(
                            it.selectFirst("a.mov-t")?.text(),
                            it.selectFirst("span.block-sai")?.text(),
                        ).joinToString(" - "),
                        poster = showPoster,
                    )
                } else {
                    null
                }
            },
        )

        return people
    }

    internal fun serverUrl(button: Element): String? {
        val raw = button.attr("data-v").ifBlank {
            Regex("loadVideo\\(\\s*['\"]([^'\"]+)['\"]").find(button.attr("onclick"))?.groupValues?.get(1).orEmpty()
        }.trim()
        if (raw.isBlank()) return null
        // The published player accepts either a URL or Base64 containing a ROT13 URL.
        val decoded = if (raw.startsWith("http://") || raw.startsWith("https://") || raw.startsWith("//")) raw
        else runCatching {
            String(java.util.Base64.getDecoder().decode(raw), Charsets.UTF_8).map { char ->
                when (char) {
                    in 'a'..'z' -> 'a' + (char - 'a' + 13) % 26
                    in 'A'..'Z' -> 'A' + (char - 'A' + 13) % 26
                    else -> char
                }
            }.joinToString("")
        }.getOrNull() ?: return null
        return (if (decoded.startsWith("//")) "https:$decoded" else decoded).toHttpUrlOrNull()?.toString()
    }

    internal data class PlayerAccess(val key: String, val salt: String = "", val seed: Long = 0, val multiplier: Long = 0) {
        fun signature(token: String): String {
            if (multiplier == 0L) return ""
            var hash = seed
            for (char in "$token|$key|$salt") hash = (hash * multiplier + char.code) and 0x7fffffffL
            return hash.toString(16).padStart(8, '0')
        }
    }
    internal fun playerAccess(document: Document): PlayerAccess? {
        val html = document.html()
        val parameters = Regex("""var\s+_a=\[([\d,\s]+)],_m=(\d+),_in=(\d+),_mu=(\d+)""").find(html)
        if (parameters != null) return runCatching {
            val (array, mask, seed, multiplier) = parameters.destructured
            val values = array.split(',').map { (it.trim().toInt() xor mask.toInt()).toChar() }.joinToString("").split('|', limit = 2)
            PlayerAccess(values[0].also { check(it.isNotBlank()) }, values.getOrElse(1) { "" }, seed.toLong(), multiplier.toLong())
        }.getOrNull()
        return Regex("""window\._fx_k\s*=\s*["']([^"']+)["']""").find(html)?.groupValues?.get(1)?.let { PlayerAccess(it) }
    }
    internal fun playerKey(document: Document): String = playerAccess(document)?.key.orEmpty()
    internal fun sessionCookie(existing: String?): String = existing?.takeIf { cookies ->
        cookies.split(';').any { it.trim().startsWith("h_check=") }
    } ?: ((existing?.takeIf { it.isNotBlank() }?.let { "$it; " } ?: "") + "h_check=25")

    override suspend fun getServers(id: String, videoType: Video.Type): List<Video.Server> {
        initializeService()
        val pageUrl = java.net.URI(baseUrl).resolve(when (videoType) {
            is Video.Type.Movie -> "film-en-streaming/$id"
            is Video.Type.Episode -> "serie-en-streaming/${id.substringBefore('/')}"
        }).toString()
        val validated = com.streamflixreborn.streamflix.utils.SourceWebSession.validatedPage(pageUrl)?.let { org.jsoup.Jsoup.parse(it, pageUrl) }
        val (document, selector) = when (videoType) {
            is Video.Type.Episode -> {
                val (tvShowId, rel) = id.split("/")
                (validated ?: service.getTvShow(tvShowId)) to "div.$rel a"
            }
            is Video.Type.Movie -> (validated ?: service.getMovie(id)) to "div.tabs-sel a"
        }
        val access = playerAccess(document)
        val referer = document.selectFirst("link[rel=canonical]")?.absUrl("href")?.takeIf { it.isNotBlank() }
            ?: java.net.URI(baseUrl).resolve(when (videoType) {
            is Video.Type.Movie -> "film-en-streaming/$id"
            is Video.Type.Episode -> "serie-en-streaming/${id.substringBefore('/')}"
        }).toString()
        check(access != null || document.select("a[data-v^=fx1_]").isEmpty()) { "Wiflix : validation du lecteur requise sur le site" }
        val slots = Semaphore(3)
        return coroutineScope { document.select(selector).filter { !ignoreSource(it.text().trim()) }.mapIndexed { index, button -> async { slots.withPermit {
            val token = button.attr("data-v")
            val url = if (token.startsWith("fx1_")) try {
                service.resolvePlayer(token, referer, access!!.key, access.signature(token)).get("u")?.asString?.toHttpUrlOrNull()?.toString()
            } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
            else serverUrl(button)
            if (url == null) null else {
                val host = button.selectFirst("span[data-n]")?.attr("data-n")?.let { encoded ->
                    runCatching { String(java.util.Base64.getDecoder().decode(encoded), Charsets.UTF_8) }.getOrNull()
                } ?: button.selectFirst("span")?.text().orEmpty()
                val title = when (videoType) { is Video.Type.Movie -> videoType.title; is Video.Type.Episode -> videoType.tvShow.title }
                val language = if (button.closest(".vostfr-links") != null || "$title ${button.text()}".contains("vostfr", true)) "VOSTFR" else "VF"
                Video.Server(id = "$index", name = "$host $language", src = url)
            }
        } } }.awaitAll().filterNotNull() }
    }

    override suspend fun getVideo(server: Video.Server): Video {
        val video = Extractor.extract(server.src, server)

        return video
    }

    /**
     * Initializes the service with the current domain URL.
     * This function is necessary because the provider's domain frequently changes.
     * We fetch the latest URL from a dedicated website that tracks these changes.
     */
    override suspend fun onChangeUrl(forceRefresh: Boolean): String {
        changeUrlMutex.withLock {
            if (forceRefresh || UserPreferences.getProviderCache(this,UserPreferences.PROVIDER_AUTOUPDATE) != "false") {
                for (candidate in listOf(baseUrl, portalUrl).distinct()) {
                    try {
                        val resolved = SourceAddressValidation.resolve(name, candidate) ?: continue
                        com.streamflixreborn.streamflix.utils.SourceAddresses.update(name, baseUrl, resolved)
                        UserPreferences.setProviderCache(this, UserPreferences.PROVIDER_URL, resolved)
                        UserPreferences.setProviderCache(this, UserPreferences.PROVIDER_LOGO,
                            resolved + "templates/flemmixnew/images/favicon.png")
                        break
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { /* Keep the last validated address until a catalogue responds. */ }
                }
            }
            service = Service.build(baseUrl)
            serviceInitialized = true
        }

        return baseUrl
    }

    private suspend fun initializeService() {
        initializationMutex.withLock {
            if (serviceInitialized) return

            onChangeUrl(forceRefresh = false)
        }
    }

    private interface Service {

        companion object {
            private val client = OkHttpClient.Builder().addInterceptor(com.streamflixreborn.streamflix.utils.SourceAddresses.interceptor)
                .readTimeout(30, TimeUnit.SECONDS)
                .connectTimeout(30, TimeUnit.SECONDS)
                .dns(DnsResolver.doh)
                .cookieJar(com.streamflixreborn.streamflix.utils.NetworkClient.cookieJar)
                .addNetworkInterceptor { chain ->
                    val request = chain.request()
                    val newRequest = request.newBuilder()
                        .header("Cookie", sessionCookie(request.header("Cookie")))
                        .header("User-Agent", TvSamaAnimeProvider.USER_AGENT)
                        .header("Accept-Language", "fr-FR,fr;q=0.9")
                        .header("Referer", request.header("Referer") ?: baseUrl)
                        .header("Origin", request.header("Origin") ?: baseUrl.trimEnd('/'))
                        .build()
                    chain.proceed(newRequest)
                }
                .build()

            fun buildAddressFetcher(): Service {
                val addressRetrofit = Retrofit.Builder()
                    .baseUrl(portalUrl)
                    .addConverterFactory(JsoupConverterFactory.create())
                    .client(client)
                    .build()

                return addressRetrofit.create(Service::class.java)
            }

            fun build(baseUrl: String): Service {
                val retrofit = Retrofit.Builder()
                    .baseUrl(baseUrl)
                    .addConverterFactory(JsoupConverterFactory.create())
                    .addConverterFactory(GsonConverterFactory.create())
                    .client(client)
                    .build()

                return retrofit.create(Service::class.java)
            }
        }


        @GET(".")
        suspend fun getHome(): Document

        @POST("index.php?do=search")
        @FormUrlEncoded
        suspend fun search(
            @Field("story") story: String,
            @Field("do") doo: String = "search",
            @Field("subaction") subaction: String = "search",
            @Field("search_start") searchStart: Int = 0,
            @Field("full_search") fullSearch: Int = 1,
        ): Document

        @GET("film-en-streaming/page/{page}")
        suspend fun getMovies(@Path("page") page: Int): Document

        @GET("film-ancien/page/{page}")
        suspend fun getOldMovies(@Path("page") page: Int): Document

        @GET("serie-en-streaming/page/{page}")
        suspend fun getTvShows(@Path("page") page: Int): Document

        @GET("film-en-streaming/{id}")
        suspend fun getMovie(@Path("id") id: String): Document

        @POST("ajax_player.php")
        @FormUrlEncoded
        suspend fun resolvePlayer(@Field("v") token: String, @Header("Referer") referer: String,
            @Field("k") key: String, @Field("s") signature: String, @Field("b") browser: String = "1", @Field("t") interaction: String = "1",
            @Header("Origin") origin: String = baseUrl.trimEnd('/')): com.google.gson.JsonObject

        @GET("serie-en-streaming/{id}")
        suspend fun getTvShow(@Path("id") id: String): Document

        @GET("film-en-streaming/{genre}/page/{page}")
        suspend fun getGenre(
            @Path("genre") genre: String,
            @Path("page") page: Int,
        ): Document

        @GET("xfsearch/acteurs/{id}/page/{page}")
        suspend fun getPeople(
            @Path("id") id: String,
            @Path("page") page: Int,
        ): Document
    }
}
