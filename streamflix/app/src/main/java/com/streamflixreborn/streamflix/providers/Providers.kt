package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.models.Category
import com.streamflixreborn.streamflix.models.Episode
import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.Season
import com.streamflixreborn.streamflix.models.TvShow
import com.streamflixreborn.streamflix.models.Video
import com.streamflixreborn.streamflix.utils.NetworkClient
import com.streamflixreborn.streamflix.utils.SourceAddresses
import com.streamflixreborn.streamflix.utils.SourceWebSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

data class DirectEvent(
    val id: String,
    val title: String,
    val competition: String,
    val startsAt: Long,
    val isLive: Boolean,
    val url: String,
)

interface Provider {
    val name: String
    val baseUrl: String
    val language: String

    suspend fun getHome(): List<Category> = emptyList()
    suspend fun search(query: String, page: Int = 1): List<AppAdapter.Item> = emptyList()
    suspend fun getMovies(page: Int = 1): List<Movie> = emptyList()
    suspend fun getTvShows(page: Int = 1): List<TvShow> = emptyList()
    suspend fun getMovie(id: String): Movie = throw UnsupportedOperationException("Non disponible")
    suspend fun getTvShow(id: String): TvShow = throw UnsupportedOperationException("Non disponible")
    suspend fun getEpisodesBySeason(seasonId: String): List<Episode> = emptyList()
    suspend fun getServers(id: String, videoType: Video.Type): List<Video.Server> = emptyList()
    suspend fun getVideo(server: Video.Server): Video = throw UnsupportedOperationException("Non disponible")

    companion object {
        val providers: Map<Provider, Boolean> = linkedMapOf(
            WiflixProvider to true,
            PapaduStreamProvider to true,
            FrAnimeProvider to true,
            AnimeSamaProvider to true,
            AnimesSamaProvider to true,
            VoirAnimeProvider to true,
            VostfreeProvider to true,
            AnimeKoProvider to true,
            MyFluneoProvider to true,
            FrenchAnimeProvider to true,
            FrenchMangaProvider to true,
            AnimeSiteProvider to true,
            AnimeUltimeProvider to true,
            CoflixProvider to true,
            MovixProvider to true,
            FrembedProvider to true,
            KidrazProvider to true,
            WarFlixProvider to true,
        )

        fun supportsMovies(provider: Provider): Boolean = provider !is IptvProvider
        fun supportsTvShows(provider: Provider): Boolean = provider !is IptvProvider
    }
}

interface ProviderConfigUrl {
    val defaultBaseUrl: String
}

interface IptvProvider : Provider

interface MediaAliasesProvider {
    suspend fun aliases(id: String): List<String>
}

interface CatalogueCacheProvider {
    fun clearCatalogueCache(beforeMillis: Long = Long.MAX_VALUE)
}

interface TvSamaAnimeProvider : Provider {
    companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        fun cleanSynopsis(value: String?): String {
            if (value.isNullOrBlank()) return ""
            val plain = Jsoup.parse(value).text().replace(Regex("\\s+"), " ").trim()
            val lower = plain.lowercase()
            val boilerplate = listOf(
                "regarder en streaming",
                "voir en streaming gratuit",
                "streaming vf et vostfr",
            )
            return if (boilerplate.any { lower.startsWith(it) && plain.length < 140 }) "" else plain
        }
    }
}

open class WordPressStreamingProvider(
    override val name: String,
    override val defaultBaseUrl: String,
    override val language: String = "fr",
) : Provider, ProviderConfigUrl {
    override val baseUrl: String get() = SourceAddresses.current(name, defaultBaseUrl)
}

internal object AnimeSamaScraper {
    private val client by lazy {
        NetworkClient.default.newBuilder().build()
    }

    suspend fun fetchHtml(url: String, postQuery: String? = null): Document? = withContext(Dispatchers.IO) {
        runCatching {
            val builder = Request.Builder()
                .url(url)
                .header("User-Agent", TvSamaAnimeProvider.USER_AGENT)
            if (postQuery != null) {
                builder.post(FormBody.Builder().add("query", postQuery).build())
            }
            client.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) null else Jsoup.parse(body, resp.request.url.toString())
            }
        }.getOrNull()
    }

    suspend fun search(baseUrl: String, query: String): List<TvShow> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return@withContext emptyList()
        val normalizedBase = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"
        // Try Anime-Sama template search endpoint first, then catalogue HTML search
        val endpoints = listOf(
            "${normalizedBase}template-php/defaut/fetch.php" to trimmed,
            "${normalizedBase}catalogue/?search=${java.net.URLEncoder.encode(trimmed, "UTF-8")}" to null,
            "${normalizedBase}?s=${java.net.URLEncoder.encode(trimmed, "UTF-8")}" to null,
        )
        for ((endpoint, postQuery) in endpoints) {
            val doc = fetchHtml(endpoint, postQuery) ?: continue
            val cards = doc.select("a[href*='/catalogue/'], a[href*='/anime/'], .cardListAnime a, article a")
                .mapNotNull { el ->
                    val href = el.absUrl("href").trim()
                    if (href.isBlank() || href.endsWith("/catalogue/")) return@mapNotNull null
                    val title = el.selectFirst("h1, h2, h3, .card-title, .title, p")?.text()?.trim()
                        ?: el.attr("title").trim().ifBlank { el.text().trim() }
                    if (title.isBlank() || title.length > 140) return@mapNotNull null
                    val img = el.selectFirst("img")?.let {
                        it.absUrl("data-src").ifBlank { it.absUrl("src") }
                    }
                    TvShow(
                        id = href,
                        title = title,
                        poster = img,
                    )
                }.distinctBy { it.id }
            if (cards.isNotEmpty()) return@withContext cards
        }
        emptyList()
    }

    suspend fun catalogue(baseUrl: String, page: Int): List<TvShow> = withContext(Dispatchers.IO) {
        val normalizedBase = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"
        val url = if (page <= 1) "${normalizedBase}catalogue/" else "${normalizedBase}catalogue/?page=$page"
        val doc = fetchHtml(url) ?: return@withContext emptyList()
        doc.select("a[href*='/catalogue/'], a[href*='/anime/'], .cardListAnime a").mapNotNull { el ->
            val href = el.absUrl("href").trim()
            if (href.isBlank() || href.endsWith("/catalogue/")) return@mapNotNull null
            val title = el.selectFirst("h1, h2, h3, .card-title, .title, p")?.text()?.trim()
                ?: el.attr("title").trim()
            if (title.isBlank()) return@mapNotNull null
            val img = el.selectFirst("img")?.let { it.absUrl("data-src").ifBlank { it.absUrl("src") } }
            TvShow(id = href, title = title, poster = img)
        }.distinctBy { it.id }
    }
}

object AnimeSamaProvider : TvSamaAnimeProvider, ProviderConfigUrl {
    override val name: String = "Anime-Sama"
    override val defaultBaseUrl: String = "https://anime-sama.fr/"
    override val baseUrl: String get() = SourceAddresses.current(name, defaultBaseUrl)
    override val language: String = "fr"

    override suspend fun getHome(): List<Category> {
        val shows = getTvShows(1)
        return if (shows.isEmpty()) emptyList() else listOf(Category("Anime-Sama", shows))
    }

    override suspend fun getTvShows(page: Int): List<TvShow> = AnimeSamaScraper.catalogue(baseUrl, page)

    override suspend fun search(query: String, page: Int): List<AppAdapter.Item> =
        if (page > 1) emptyList() else AnimeSamaScraper.search(baseUrl, query)
}

object AnimesSamaProvider : TvSamaAnimeProvider, ProviderConfigUrl {
    override val name: String = "Animes-Sama"
    override val defaultBaseUrl: String = "https://animes-sama.su/"
    override val baseUrl: String get() = SourceAddresses.current(name, defaultBaseUrl)
    override val language: String = "fr"

    override suspend fun getHome(): List<Category> {
        val shows = getTvShows(1)
        return if (shows.isEmpty()) emptyList() else listOf(Category("Animes-Sama", shows))
    }

    override suspend fun getTvShows(page: Int): List<TvShow> = AnimeSamaScraper.catalogue(baseUrl, page)

    override suspend fun search(query: String, page: Int): List<AppAdapter.Item> =
        if (page > 1) emptyList() else AnimeSamaScraper.search(baseUrl, query)
}

object FrAnimeProvider : TvSamaAnimeProvider, ProviderConfigUrl, CatalogueCacheProvider {
    override val name: String = "FRAnime"
    override val defaultBaseUrl: String = "https://franime.fr/"
    override val baseUrl: String get() = SourceAddresses.current(name, defaultBaseUrl)
    override val language: String = "fr"

    @Suppress("unused")
    private val playerPages = ConcurrentHashMap<String, Pair<Long, String>>()
    @Suppress("unused")
    private var cachedAt: Long = 0L

    fun validationUrl(): String? = baseUrl

    fun accessUrl(id: String): String? {
        if (!id.startsWith("http")) return baseUrl
        val uri = runCatching { URI(id) }.getOrNull() ?: return id
        val path = uri.rawPath.orEmpty().trimStart('/')
        val fragment = uri.rawFragment.orEmpty()
        if (fragment.isNotBlank()) {
            val params = fragment.split('&').mapNotNull { part ->
                val idx = part.indexOf('=')
                if (idx > 0) part.substring(0, idx) to part.substring(idx + 1) else null
            }.toMap()
            val season = params["season"]
            val episode = params["episode"]
            val lang = params["lang"]
            if (season != null && episode != null && lang != null) {
                val key = "$path/$season/$episode/$lang/0"
                val entry = playerPages[key] ?: return null
                val now = System.currentTimeMillis()
                return if ((entry.first > 0L && now - entry.first < 30 * 60_000L) ||
                    SourceWebSession.validatedPage(entry.second) != null
                ) entry.second else null
            }
        }
        return id
    }

    override fun clearCatalogueCache(beforeMillis: Long) {
        if (cachedAt <= beforeMillis || beforeMillis == Long.MAX_VALUE) {
            cachedAt = 0L
            playerPages.clear()
        }
    }
}

object WiflixProvider : Provider, ProviderConfigUrl {
    override val name: String = "Wiflix"
    override val defaultBaseUrl: String = "https://flemmix.land/"
    override val baseUrl: String get() = SourceAddresses.current(name, defaultBaseUrl)
    override val language: String = "fr"

    suspend fun onChangeUrl(forceRefresh: Boolean = false): String = baseUrl
}

object PapaduStreamProvider : Provider, ProviderConfigUrl {
    override val name: String = "Papadustream"
    override val defaultBaseUrl: String = "https://papadustream.com/"
    override val baseUrl: String get() = SourceAddresses.current(name, defaultBaseUrl)
    override val language: String = "fr"
}

object VoirAnimeProvider : TvSamaAnimeProvider, ProviderConfigUrl {
    override val name: String = "Voiranime"
    override val defaultBaseUrl: String = "https://voir-anime.to/"
    override val baseUrl: String get() = SourceAddresses.current(name, defaultBaseUrl)
    override val language: String = "fr"
}

object VostfreeProvider : TvSamaAnimeProvider, ProviderConfigUrl {
    override val name: String = "Vostfree"
    override val defaultBaseUrl: String = "https://vostfree.ws/"
    override val baseUrl: String get() = SourceAddresses.current(name, defaultBaseUrl)
    override val language: String = "fr"
}

object AnimeKoProvider : TvSamaAnimeProvider, ProviderConfigUrl {
    override val name: String = "AnimeKO"
    override val defaultBaseUrl: String = "https://animeko.ws/"
    override val baseUrl: String get() = SourceAddresses.current(name, defaultBaseUrl)
    override val language: String = "fr"
}

object MyFluneoProvider : TvSamaAnimeProvider, ProviderConfigUrl {
    override val name: String = "MyFluneo"
    override val defaultBaseUrl: String = "https://myfluneo.eu/"
    override val baseUrl: String get() = SourceAddresses.current(name, defaultBaseUrl)
    override val language: String = "fr"
}

object FrenchAnimeProvider : TvSamaAnimeProvider, ProviderConfigUrl {
    override val name: String = "FrenchAnime"
    override val defaultBaseUrl: String = "https://french-anime.com/"
    override val baseUrl: String get() = SourceAddresses.current(name, defaultBaseUrl)
    override val language: String = "fr"
}

object FrenchMangaProvider : TvSamaAnimeProvider, ProviderConfigUrl {
    override val name: String = "FrenchManga"
    override val defaultBaseUrl: String = "https://french-manga.net/"
    override val baseUrl: String get() = SourceAddresses.current(name, defaultBaseUrl)
    override val language: String = "fr"
}

object AnimeSiteProvider : TvSamaAnimeProvider, ProviderConfigUrl {
    override val name: String = "AnimeSite"
    override val defaultBaseUrl: String = "https://animesite.fr/"
    override val baseUrl: String get() = SourceAddresses.current(name, defaultBaseUrl)
    override val language: String = "fr"
}

object AnimeUltimeProvider : TvSamaAnimeProvider, ProviderConfigUrl {
    override val name: String = "Anime-Ultime"
    override val defaultBaseUrl: String = "https://v5.anime-ultime.net/"
    override val baseUrl: String get() = SourceAddresses.current(name, defaultBaseUrl)
    override val language: String = "fr"
}

object CoflixProvider : Provider, ProviderConfigUrl {
    override val name: String = "Coflix"
    override val defaultBaseUrl: String = "https://coflix.ac/"
    override val baseUrl: String get() = SourceAddresses.current(name, defaultBaseUrl)
    override val language: String = "fr"
}

object MovixProvider : Provider, ProviderConfigUrl {
    override val name: String = "Movix"
    override val defaultBaseUrl: String = "https://movix.site/"
    override val baseUrl: String get() = SourceAddresses.current(name, defaultBaseUrl)
    override val language: String = "fr"
}

object FrembedProvider : Provider, ProviderConfigUrl {
    override val name: String = "Frembed"
    override val defaultBaseUrl: String = "https://frembed.live/"
    override val baseUrl: String get() = SourceAddresses.current(name, defaultBaseUrl)
    override val language: String = "fr"
}

object KidrazProvider : Provider, ProviderConfigUrl {
    override val name: String = "Kidraz"
    override val defaultBaseUrl: String = "https://kidraz.com/"
    override val baseUrl: String get() = SourceAddresses.current(name, defaultBaseUrl)
    override val language: String = "fr"
}

object WarFlixProvider : Provider, ProviderConfigUrl {
    data class Signals(val popularity: Double, val votes: Int)

    override val name: String = "WarFlix"
    override val defaultBaseUrl: String = "https://warflix.im/"
    override val baseUrl: String get() = SourceAddresses.current(name, defaultBaseUrl)
    override val language: String = "fr"

    suspend fun cinemaMovies(): List<Movie> = emptyList()
    fun originalLanguage(id: String): String? = null
    fun signals(id: String): Signals? = null
}

object VolkaMaxProvider {
    suspend fun events(): List<DirectEvent> = emptyList()
    suspend fun servers(url: String): List<Video.Server> = emptyList()
}

class SourceValidationRequired(val address: String, message: String = "Validation du site requise") : Exception(message)

object SourceAddressValidation {
    suspend fun resolve(name: String, candidate: String): String? = candidate.takeIf { it.startsWith("https://") }

    fun compatible(name: String, doc: Document): Boolean = when {
        name.equals("Kidraz", true) -> doc.select(".film-card, a[href*='/film/'], a[href*='/movie/']").isNotEmpty()
        else -> doc.body().text().isNotBlank()
    }
}
