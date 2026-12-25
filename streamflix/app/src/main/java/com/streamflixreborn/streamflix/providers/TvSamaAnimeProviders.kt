package com.streamflixreborn.streamflix.providers

import com.google.gson.JsonParser
import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.extractors.Extractor
import com.streamflixreborn.streamflix.models.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** Public HTML adapters. A challenge or login page must never count as a working catalogue. */
abstract class TvSamaAnimeProvider(
    final override val name: String,
    private val initialBaseUrl: String,
) : Provider {
    final override val baseUrl: String get() = if (initialBaseUrl.toHttpUrlOrNull()?.encodedPath == "/")
        com.streamflixreborn.streamflix.utils.SourceAddresses.root(name, initialBaseUrl)
    else com.streamflixreborn.streamflix.utils.SourceAddresses.current(name, initialBaseUrl)

    final override val language = "fr"
    open val animation = true
    override val logo get() = "${baseUrl}favicon.ico"
    private val client by lazy {
        OkHttpClient.Builder().dns(com.streamflixreborn.streamflix.utils.DnsResolver.doh).addInterceptor(com.streamflixreborn.streamflix.utils.SourceAddresses.interceptor)
            .cookieJar(com.streamflixreborn.streamflix.utils.NetworkClient.cookieJar).connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS).callTimeout(12, TimeUnit.SECONDS).build()
    }

    protected open suspend fun document(url: String, referer: String = baseUrl, accept: String = "text/html"): Document = withContext(Dispatchers.IO) {
        val routed = com.streamflixreborn.streamflix.utils.SourceAddresses.rewrite(url)
        com.streamflixreborn.streamflix.utils.SourceWebSession.validatedPage(routed)?.let { return@withContext Jsoup.parse(it, routed) }
        val (body, address, code) = client.newCall(Request.Builder().url(url).header("User-Agent", USER_AGENT)
            .header("Accept-Language", "fr-FR,fr;q=0.9").header("Accept", accept).header("Referer", referer).build()).execute().use { response ->
            Triple(response.body?.string().orEmpty(), response.request.url.toString(), response.code)
        }
        val protected = com.streamflixreborn.streamflix.utils.SourceWebSession.protectedPage(body)
        // Catalogue/search must not open hidden anti-bot WebViews for every provider.
        // The user validates the provider once through the visible Access screen; the
        // following retry then consumes SourceWebSession.validatedPage(address).
        if (protected) error("$name : validation de sécurité requise — ouvrez l’accès à la source")
        check(code in 200..299) { "$name : HTTP $code" }
        Jsoup.parse(body, address)
    }

    /**
     * Generic reading of a player page when this adapter no longer recognises it: the page's links to
     * video hosts read natively. Only a page of its own (no "#episode=" fragment) is read, so the
     * players of another episode can never be mixed in.
     */
    open suspend fun scanServers(pageUrl: String): List<Video.Server> {
        if (!pageUrl.startsWith("http") || '#' in pageUrl) return emptyList()
        return PlayerPageScan.servers(document(pageUrl))
    }

    protected fun query(value: String) = URLEncoder.encode(value, "UTF-8")
    protected fun absolute(value: String, from: String = baseUrl): String = URI(from).resolve(value).toString()
    override suspend fun getHome() = listOf(Category(name, getTvShows(1)))
    override suspend fun getMovies(page: Int): List<Movie> = emptyList()
    override suspend fun getMovie(id: String): Movie = error("Ce catalogue utilise des fiches avec épisodes")
    override suspend fun getGenre(id: String, page: Int): Genre = error("Navigation par genre non disponible")
    override suspend fun getPeople(id: String, page: Int): People = error("Navigation par personne non disponible")
    override suspend fun getVideo(server: Video.Server): Video =
        if (directMedia.containsMatchIn(server.src)) Video(server.src)
        else Extractor.extract(server.src, server)

    protected fun details(id: String, doc: Document, seasons: List<Season>) = TvShow(
        id = id, title = doc.selectFirst("h1")?.text().orEmpty(),
        poster = doc.selectFirst("meta[property=og:image]")?.absUrl("content"),
        overview = synopsis(doc), seasons = seasons,
    )

    companion object {
        val USER_AGENT get() = com.streamflixreborn.streamflix.utils.SourceWebSession.userAgent

        private val siteBlurb = Regex("""(?i)^(?:films?\s*(?:et|&)\s*s[ée]ries?\b.*streaming|(?:regarder|voir|d[ée]couvrez)\b.*(?:en streaming|streaming gratuit)|(?:coflix|wiflix|flemmix)\s*[-:|])""")
        private val directMedia = Regex("(?i)\\.(mp4|m3u8)(?:[?#]|$)")

        fun cleanSynopsis(value: String?): String {
            val raw = value.orEmpty()
            val text = if ('<' in raw || '&' in raw) Jsoup.parse(raw).text().trim() else raw.trim()
            if (siteBlurb.containsMatchIn(text)) return ""
            return text
        }

        internal fun synopsis(doc: Document, selector: String = "#synopsisText, .summary__content, .synopsis .content-txt"): String? =
            (doc.select(selector) + doc.select("meta[property=og:description], meta[name=description]"))
                .firstNotNullOfOrNull { element -> cleanSynopsis(element.text().ifBlank { element.attr("content") }).takeIf(String::isNotBlank) }

        internal fun poster(element: Element): String? = element.selectFirst("img")?.let { img ->
            listOf("data-src", "data-lazy-src", "data-original", "src").firstNotNullOfOrNull { attr -> img.absUrl(attr).takeIf { it.startsWith("http") } }
        }

        internal fun cards(doc: Document, selector: String, linkSelector: String): List<TvShow> =
            doc.select(selector).mapNotNull { card ->
                val link = card.selectFirst(linkSelector) ?: return@mapNotNull null
                val id = link.absUrl("href").takeIf { it.startsWith("http") } ?: return@mapNotNull null
                val title = card.selectFirst("h2, h3, .post-title, .short_title, .tt")?.text()
                    ?.takeIf { it.isNotBlank() } ?: link.attr("aria-label").ifBlank {
                    link.attr("title").ifBlank { card.selectFirst("img")?.attr("alt").orEmpty() }
                }
                title.takeIf { it.isNotBlank() }?.let { TvShow(id = id, title = it, poster = poster(card)) }
            }.distinctBy { it.id }

        internal fun frameServers(doc: Document, selector: String = "iframe"): List<Video.Server> =
            doc.select(selector).mapNotNull { frame ->
                val url = frame.absUrl("src").ifBlank { frame.absUrl("data-src") }
                url.takeIf { it.startsWith("https://") || it.startsWith("http://") }?.let {
                    Video.Server(it, URI(it).host.orEmpty(), it)
                }
            }.distinctBy { it.src }
    }
}

/**
 * Sites built on the WordPress "Madara" theme with video chapters: cards in `.page-item-detail`,
 * episodes in `.wp-manga-chapter`, players in `thisChapterSources`. [section] is the path of a title.
 */
open class MadaraVideoProvider(name: String, address: String, private val section: String) : TvSamaAnimeProvider(name, address), MediaAliasesProvider {
    private val alternativeTitles = java.util.concurrent.ConcurrentHashMap<String, List<String>>()
    override fun aliases(id: String) = alternativeTitles[id].orEmpty()

    /** Cards with the year and alternative titles the site shows: a homonym (remake) is never merged in. */
    internal fun catalogue(doc: Document): List<TvShow> {
        val extras = doc.select(".page-item-detail, .c-tabs-item__content").mapNotNull { card ->
            val id = card.selectFirst("a[href*=/$section/]")?.absUrl("href") ?: return@mapNotNull null
            val year = Regex("(?:19|20)\\d{2}").find(card.select(".release-year, .mg_release .summary-content").text())?.value
            val alternative = card.selectFirst(".mg_alternative .summary-content")?.text().orEmpty()
                .split(',', ';', '/').map(String::trim).filter { it.isNotBlank() && it.length <= 120 }
            if (alternative.isNotEmpty()) { if (alternativeTitles.size > 2_000) alternativeTitles.clear(); alternativeTitles[id] = alternative }
            year?.let { id to it }
        }.toMap()
        return cards(doc, ".page-item-detail, .c-tabs-item__content", "a[href*=/$section/]").map { show ->
            extras[show.id]?.let { TvShow(id = show.id, title = show.title, poster = show.poster, released = it) } ?: show
        }
    }
    override suspend fun getTvShows(page: Int) = catalogue(document("${baseUrl}page/$page/"))
    override suspend fun search(query: String, page: Int): List<AppAdapter.Item> =
        catalogue(document("$baseUrl?s=${query(query)}&post_type=wp-manga&m_orderby=views&paged=$page"))
    override suspend fun search(query: String, canonicalIds: List<String>, titles: List<String>, page: Int): List<AppAdapter.Item> {
        val terms = (listOf(query) + titles).filter { it.isNotBlank() }.distinct()
        return terms.flatMap { term ->
            catalogue(document("$baseUrl?s=${query(term)}&post_type=wp-manga&m_orderby=views&paged=$page"))
        }.distinctBy { it.id }
    }
    override suspend fun getTvShow(id: String) = details(id, document(id), listOf(Season(id, 1, "Épisodes")))
    override suspend fun getEpisodesBySeason(seasonId: String) = episodes(document(seasonId))

    internal fun episodes(doc: Document): List<Episode> = doc.select(".wp-manga-chapter a").mapNotNull { a ->
        val url = a.absUrl("href")
        val number = Regex("-(\\d+)(?:-vostfr|-vf)(?:/|$)", RegexOption.IGNORE_CASE)
            .find(url)?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
        Episode(id = url, number = number, title = a.text())
    }.distinctBy { it.id }.sortedBy { it.number }

    internal fun servers(doc: Document): List<Video.Server> {
        val json = Regex("""thisChapterSources\s*=\s*(\{[^\n]+\})\s*;""")
            .find(doc.select("script").joinToString("\n") { it.data() })?.groupValues?.get(1)
        val alternatives = json?.let { JsonParser.parseString(it).asJsonObject.entrySet().flatMap { (label, html) ->
            frameServers(Jsoup.parse(html.asString, doc.baseUri())).map { server -> server.copy(name = label) }
        } }.orEmpty()
        return (alternatives + frameServers(doc, "#chapter-video-frame iframe")).distinctBy { it.src }
    }
    override suspend fun getServers(id: String, videoType: Video.Type) = servers(document(id))
}

object VoirAnimeProvider : MadaraVideoProvider("Voiranime", "https://voir-anime.to/", "anime")

/** Asian dramas in VOSTFR (and some VF), listed by OùStreamer; players are VidMoly/Voe-type hosts. */
object VoirDramaProvider : MadaraVideoProvider("VoirDrama", "https://voirdrama.to/", "drama") {
    override val animation = false
}

/**
 * VostAnime (voiranime.be on OùStreamer): WordPress "AnimeStream" theme, hardsubbed VOSTFR.
 * Cards in `article.bs`, episodes in `.eplister`, the player in `#pembed` (vkspeed and others).
 */
object VostAnimeProvider : TvSamaAnimeProvider("VostAnime", "https://voiranime.be/") {
    internal fun catalogue(doc: Document): List<TvShow> = doc.select("article.bs").mapNotNull { card ->
        val link = card.selectFirst("a[href*=/series/]") ?: return@mapNotNull null
        val id = link.absUrl("href").takeIf { it.startsWith("http") && !it.contains("?") && it.trimEnd('/').substringAfterLast('/') != "series" }
            ?: return@mapNotNull null
        // The `.tt` block repeats its own `h2`: the heading (or the link's title) is the name.
        val title = (card.selectFirst(".tt h2, h2")?.text() ?: link.attr("title")).trim().takeIf { it.isNotBlank() } ?: return@mapNotNull null
        TvShow(id = id, title = title, poster = poster(card))
    }.distinctBy { it.id }
    override suspend fun getHome() = listOf(com.streamflixreborn.streamflix.models.Category(name, getTvShows(1)))
    override suspend fun getTvShows(page: Int) = catalogue(document("${baseUrl}series/?order=update&page=$page"))
    override suspend fun search(query: String, page: Int): List<AppAdapter.Item> =
        catalogue(document("$baseUrl${if (page > 1) "page/$page/" else ""}?s=${query(query)}"))
    override suspend fun getTvShow(id: String) = details(id, document(id), listOf(Season(id, 1, "Épisodes")))
    override suspend fun getEpisodesBySeason(seasonId: String) = episodes(document(seasonId))

    internal fun episodes(doc: Document): List<Episode> = doc.select(".eplister li a[href]").mapNotNull { a ->
        val number = a.selectFirst(".epl-num")?.text()?.trim()?.toIntOrNull()
            ?: Regex("(?i)episode-(\\d+)").find(a.absUrl("href"))?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
        Episode(id = a.absUrl("href"), number = number, title = a.selectFirst(".epl-title")?.text() ?: a.text())
    }.distinctBy { it.id }.sortedBy { it.number }

    /** The page's player, plus the alternative players of the theme's mirror list (base64 iframes). */
    internal fun servers(doc: Document): List<Video.Server> {
        val mirrors = doc.select("select.mirror option[value]").mapNotNull { option ->
            val html = runCatching { String(java.util.Base64.getDecoder().decode(option.attr("value").trim())) }.getOrNull() ?: return@mapNotNull null
            frameServers(Jsoup.parse(html, doc.baseUri())).firstOrNull()?.let { it.copy(name = option.text().trim().ifBlank { it.name }) }
        }
        return (frameServers(doc, "#pembed iframe, .player-embed iframe") + mirrors).distinctBy { it.src }
    }
    override suspend fun getServers(id: String, videoType: Video.Type) = servers(document(id))
}

/**
 * Animoflix (animoflix.to on OùStreamer): server-rendered pages. A title lists its seasons, a season
 * lists its VF and VOSTFR episodes in separate panels, and an episode lists its players (VidMoly,
 * Voe, Uqload…) in `#epLecteurSelect`. Only the VF and VOSTFR panels are read.
 */
object AnimoflixProvider : TvSamaAnimeProvider("Animoflix", "https://animoflix.to/") {
    internal fun catalogue(doc: Document): List<TvShow> = doc.select(".cat-card a.cat-card-link[href*=/anime/]").mapNotNull { link ->
        val id = link.absUrl("href").takeIf { Regex("/anime/[a-z0-9-]+/?$").containsMatchIn(it) } ?: return@mapNotNull null
        val title = (link.selectFirst(".cat-title")?.text() ?: link.selectFirst("img")?.attr("alt")).orEmpty().trim()
        title.takeIf { it.isNotBlank() }?.let { TvShow(id = id.trimEnd('/') + "/", title = it, poster = poster(link)) }
    }.distinctBy { it.id }
    override suspend fun getHome() = listOf(com.streamflixreborn.streamflix.models.Category(name, getTvShows(1)))
    override suspend fun getTvShows(page: Int) = catalogue(document("${baseUrl}catalogue/${if (page > 1) "?page=$page" else ""}"))
    override suspend fun search(query: String, page: Int): List<AppAdapter.Item> =
        if (page > 1) emptyList() else catalogue(document("${baseUrl}catalogue/?search=${query(query)}"))

    /** Numbered seasons; when the site offers a cut without fillers too, the full cut keeps TMDb's numbering. */
    internal fun seasons(doc: Document): List<Season> {
        val cards = doc.select("a.season-card[href]").mapNotNull { a ->
            val url = a.absUrl("href").trimEnd('/') + "/"
            val number = Regex("/saison-(\\d+)").find(url)?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
            Triple(number, url, a.attr("title").removePrefix("Voir ").trim().ifBlank { "Saison $number" })
        }
        return cards.groupBy { it.first }.map { (number, cuts) ->
            val chosen = cuts.firstOrNull { !it.second.contains("sans-filler") } ?: cuts.first()
            Season(chosen.second, number, chosen.third)
        }.sortedBy { it.number }
    }
    override suspend fun getTvShow(id: String): TvShow {
        val doc = document(id)
        return details(id, doc, seasons(doc)).let { show ->
            show.copy(title = doc.selectFirst("h1.hero-title, h1")?.text()?.trim()?.ifBlank { null } ?: show.title)
        }
    }

    internal fun episodes(doc: Document): List<Episode> = listOf("vf", "vostfr").flatMap { language ->
        doc.select("#panel-$language a.sw-ep-card[href], a.sw-ep-card[href*=/$language/episode-]").mapNotNull { a ->
            val url = a.absUrl("href")
            if (!url.contains("/$language/episode-")) return@mapNotNull null
            val number = Regex("/episode-(\\d+)").find(url)?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
            Episode(id = url, number = number, title = "Épisode $number ${language.uppercase()}")
        }
    }.distinctBy { it.id }.sortedWith(compareBy({ it.number }, { it.title }))
    override suspend fun getEpisodesBySeason(seasonId: String) = episodes(document(seasonId))

    internal fun servers(doc: Document): List<Video.Server> {
        val language = Regex("/(vf|vostfr)/episode-").find(doc.baseUri())?.groupValues?.get(1)?.uppercase() ?: return emptyList()
        return doc.select("select#epLecteurSelect option[value]").mapNotNull { option ->
            val url = option.absUrl("value").takeIf { it.startsWith("https://") } ?: return@mapNotNull null
            val host = runCatching { java.net.URI(url).host }.getOrNull()?.removePrefix("www.") ?: return@mapNotNull null
            Video.Server(url, "$host $language", url)
        }.distinctBy { it.src }
    }
    override suspend fun getServers(id: String, videoType: Video.Type) = servers(document(id))
}

object AnimeKoProvider : TvSamaAnimeProvider("AnimeKO", "https://v4.animeko.ws/") {
    internal fun catalogue(doc: Document): List<TvShow> = doc.select("a[href*=/anime/]").mapNotNull { link ->
        val card = link.parents().firstOrNull { it.selectFirst("img") != null && it.selectFirst("h3") != null }
            ?: return@mapNotNull null
        cards(Jsoup.parse(card.outerHtml(), doc.baseUri()), "body > *", "a[href*=/anime/]").firstOrNull()
    }.distinctBy { it.id }
    override suspend fun getTvShows(page: Int) = catalogue(document("${baseUrl}animes?page=$page"))
    override suspend fun search(query: String, page: Int): List<AppAdapter.Item> =
        catalogue(document("${baseUrl}animes?q=${query(query)}&page=$page"))
    override suspend fun getTvShow(id: String) = details(id, document(id), listOf(Season(id, 1, "Épisodes")))
    override suspend fun getEpisodesBySeason(seasonId: String) = episodes(document(seasonId))
    internal fun episodes(doc: Document) = doc.select("tr[data-watch-url]").mapNotNull { row ->
        val number = row.selectFirst(".episode-num-badge")?.text()?.toIntOrNull() ?: return@mapNotNull null
        Episode(id = row.absUrl("data-watch-url"), number = number,
            title = "Épisode $number VOSTFR", poster = poster(row))
    }.distinctBy { it.id }.sortedBy { it.number }
    override suspend fun getServers(id: String, videoType: Video.Type): List<Video.Server> {
        val doc = document(id)
        val frames = frameServers(doc, ".watch-player-wrapper iframe")
        if (frames.isEmpty() && doc.selectFirst("#player-captcha-overlay") != null) {
            throw com.streamflixreborn.streamflix.providers.SourceValidationRequired(id)
        }
        return frames
    }
}

/** A provider whose season can load only partly (e.g. VOSTFR without its VF page): not cacheable. */
interface PartialSeasonProvider { fun isIncomplete(seasonId: String): Boolean }

object AnimeSamaProvider : TvSamaAnimeProvider("Anime-Sama", com.streamflixreborn.streamflix.utils.SourceAddresses.current("Anime-Sama", "https://anime-sama.tv/")), MediaAliasesProvider, CatalogueCacheProvider, PartialSeasonProvider {
    private val episodeLists = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<List<String>>>>()
    private val linkTokens = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** Resolves a `lien:<n>` placeholder through the site's own /api/lien.php endpoint. */
    private suspend fun resolveLink(season: String, value: String): String? {
        if (!value.startsWith("lien:")) return value
        val token = linkTokens[season] ?: run { episodeLists.remove(season); episodePlayers(season); linkTokens[season] } ?: return null
        val body = document("${baseUrl}api/lien.php?j=${java.net.URLEncoder.encode(token, "UTF-8")}&l=${value.removePrefix("lien:")}",
            referer = season, accept = "application/json").text()
        return runCatching { JsonParser.parseString(body).asJsonObject.get("u")?.asString }.getOrNull()
            ?.takeIf { it.startsWith("http") }
    }
    override suspend fun clearCatalogueCache(beforeMillis: Long) { episodeLists.entries.removeIf { it.value.first < beforeMillis }; titles.clear() }
    private val titles = java.util.concurrent.ConcurrentHashMap<String, List<String>>()
    override fun aliases(id: String) = titles[id].orEmpty()
    internal fun catalogue(doc: Document): List<TvShow> {
        doc.select(".catalog-card, .as-carte-oeuvre").forEach { card ->
            card.selectFirst("a[href*=/catalogue/]")?.absUrl("href")?.let { id ->
                titles[id] = card.selectFirst(".alternate-titles")?.text()?.split(',')?.map(String::trim).orEmpty()
            }
        }
        return cards(doc, ".catalog-card, .as-carte-oeuvre", "a[href*=/catalogue/]")
    }
    override suspend fun getTvShows(page: Int) = catalogue(document("${baseUrl}catalogue/?type%5B%5D=Anime&page=$page"))
    override suspend fun search(query: String, page: Int): List<AppAdapter.Item> {
        return search(query, emptyList(), emptyList(), page)
    }

    override suspend fun search(query: String, canonicalIds: List<String>, titles: List<String>, page: Int): List<AppAdapter.Item> {
        val terms = (listOf(query) + titles).filter { it.isNotBlank() }.flatMap { 
            listOf(it) + it.split(Regex("[\\s-]+")).filter { it.length > 2 } 
        }.distinct()
        val results = terms.flatMap { term ->
            catalogue(document("${baseUrl}catalogue/?search=${query(term)}&type%5B%5D=Anime&page=$page"))
        }.distinctBy { it.id }
        val words = terms.flatMap { term ->
            term.lowercase().replace('-', ' ').split(Regex("\\s+"))
        }.filter { it.length > 2 }.distinct()
        val filtered = results.filter { item ->
            val searchableTitles = (listOf(item.title) + aliases(item.id)).map { it.lowercase() }
            words.any { word -> searchableTitles.any { it.contains(word) } }
        }
        if (filtered.isNotEmpty() || page != 1) return filtered

        // Anime-Sama's catalogue search is intermittently incomplete. Recover the
        // canonical slug directly, but only publish it after the page title matches
        // the requested terms. This keeps search native and avoids broad popular-card
        // fallbacks that can attach the wrong sequel or homonym.
        val directCandidates = terms.map { term ->
            term.lowercase()
                .replace(Regex("[^\\p{L}\\p{N}]+"), "-")
                .trim('-')
        }.filter { it.isNotBlank() }.distinct().take(6)
        return directCandidates.mapNotNull { slug ->
            val id = "${baseUrl}catalogue/$slug/"
            runCatching {
                val doc = document(id)
                val title = doc.selectFirst("h1, .titre-anime, meta[property=og:title]")?.let { element ->
                    element.text().ifBlank { element.attr("content") }
                }.orEmpty().trim()
                val normalized = title.lowercase()
                if (title.isBlank() || !words.any { word -> normalized.contains(word) }) null
                else details(id, doc, emptyList())
            }.getOrNull()
        }.distinctBy { it.id }
    }
    internal fun seasons(doc: Document): List<Season> {
        val script = doc.select("script").joinToString("\n") { it.data() }
            .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
        val paths = Regex("""panneauAnime\(\s*["']([^"']+)["']\s*,\s*["']([^"']+)["']\s*\)""")
            .findAll(script).map { it.groupValues[1] to it.groupValues[2] }
            .filter { (title, path) -> Regex("/(vf|vostfr)/?$").containsMatchIn(path) &&
                !Regex("(?i)live[- ]?action").containsMatchIn(title) &&
                !Regex("(?i)^(films?|live-action|kai)/|^saison[0-9]+hs/").containsMatchIn(path) }.toList()
        val groups = paths.map { it.second.substringBeforeLast('/') }.distinct()
        return paths.map { (title, path) ->
            val url = absolute(path.trimEnd('/') + "/", doc.baseUri().substringBefore('?').trimEnd('/') + "/")
            Season(url, Regex("saison(\\d+)").find(path)?.groupValues?.get(1)?.toIntOrNull() ?: (groups.indexOf(path.substringBeforeLast('/')) + 1), "$title ${path.substringAfterLast('/').uppercase()}")
        }.distinctBy { it.id }
    }
    override suspend fun getTvShow(id: String): TvShow {
        val doc = document(id.trimEnd('/') + "/")
        return details(id, doc, seasons(doc))
    }
    internal fun players(script: String): List<List<String>> = Regex("""(?:var|let|const)\s+eps\d+\s*=\s*\[([\s\S]*?)]""")
        .findAll(script).map { match ->
            Regex("""["']([^"']*)["']""").findAll(match.groupValues[1]).map { it.groupValues[1].replace("\\/", "/") }.toList()
        }.toList()

    internal fun episodeScript(page: Document): String = page.select("script[src]")
        .firstOrNull { URI(it.absUrl("src")).path.substringAfterLast('/') == "episodes.js" }
        ?.absUrl("src") ?: absolute("episodes.js", page.baseUri())

    internal fun languagePages(page: Document): List<String> =
        (listOf(page.baseUri()) + page.select("a#switchVF[href], a#switchVOSTFR[href]").map { it.absUrl("href") })
            .filter { URI(it).host == URI(page.baseUri()).host && Regex("/(vf|vostfr)/?$").containsMatchIn(it) }
            .map { it.trimEnd('/') + "/" }.distinct()

    internal fun episodeNumbers(page: Document, count: Int): List<Int?> {
        val script = page.select("script").joinToString("\n") { it.data() }
            .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
            .substringAfterLast("resetListe()")
        val numbers = mutableListOf<Int?>()
        val commands = Regex("""creerListe\(\s*(\d+)\s*,\s*(\d+)\s*\)|newSP\(\s*["'][^"']*["']\s*\)|finirListe\(\s*(\d+)\s*\)""")
        for (command in commands.findAll(script)) {
            if (numbers.size >= count) break
            when {
                command.value.startsWith("newSP") -> numbers.add(null)
                command.value.startsWith("creerListe") -> {
                    val start = command.groupValues[1].toIntOrNull() ?: continue
                    val end = command.groupValues[2].toIntOrNull() ?: continue
                    numbers += (start..end).take((count - numbers.size).coerceAtLeast(0))
                }
                else -> {
                    val start = command.groupValues[3].toIntOrNull() ?: continue
                    numbers += List(count - numbers.size) { start + it }
                }
            }
        }
        // Specials consume a host slot but cannot share a regular episode's identity across sites.
        return numbers.ifEmpty { (1..count).toList() }
    }

    private suspend fun episodePlayers(season: String, page: Document? = null): List<List<String>> {
        episodeLists[season]?.takeIf { System.currentTimeMillis() - it.first < 120_000 }?.let { return it.second }
        val doc = page ?: document(season)
        // Since 12/11/2026 the season page itself publishes `var epsN = ["lien:<n>", ...]` and a
        // page token (`epsJeton`); episodes.js is gone. Keep episodes.js as the legacy fallback.
        val inline = doc.select("script").joinToString("\n") { it.data() }
        Regex("""epsJeton\s*=\s*["']([^"']+)["']""").find(inline)?.groupValues?.get(1)?.let { linkTokens[season] = it }
        val parsed = players(inline).filter { it.isNotEmpty() }.ifEmpty {
            players(document(episodeScript(doc), referer = doc.baseUri()).text())
        }
        if (parsed.isNotEmpty()) {
            if (episodeLists.size >= 24) episodeLists.entries.minByOrNull { it.value.first }?.let { episodeLists.remove(it.key) }
            episodeLists[season] = System.currentTimeMillis() to parsed
        }
        return parsed
    }
    private val incomplete = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    override fun isIncomplete(seasonId: String) = seasonId in incomplete

    override suspend fun getEpisodesBySeason(seasonId: String): List<Episode> {
        val first = document(seasonId)
        val episodes = mutableListOf<Episode>()
        val pages = languagePages(first)
        var failure: Exception? = null
        var failed = false
        for (season in pages) {
            // The VF page is a second request right after the VOSTFR one and is the one the site
            // drops under load: retry it instead of silently publishing a VOSTFR-only season.
            for (attempt in 0..2) {
                try {
                    val page = if (season == first.baseUri().trimEnd('/') + "/") first else document(season)
                    val count = episodePlayers(season, page).maxOfOrNull { it.size } ?: 0
                    val language = season.trimEnd('/').substringAfterLast('/').uppercase()
                    episodes += episodeNumbers(page, count).mapIndexedNotNull { index, number ->
                        number?.let { Episode(id = "$season#episode=$index", number = it, title = "Épisode $it $language") }
                    }
                    break
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) {
                    if (attempt == 2) { failed = true; failure = e }
                    else kotlinx.coroutines.delay(1_200L * (attempt + 1))
                }
            }
        }
        if (failed) incomplete += seasonId else incomplete -= seasonId
        if (episodes.isEmpty()) failure?.let { throw it }
        return episodes
    }
    override suspend fun getServers(id: String, videoType: Video.Type): List<Video.Server> {
        val season = id.substringBefore('#')
        val index = id.substringAfter("#episode=").toInt()
        val language = season.trimEnd('/').substringAfterLast('/').uppercase()
        return episodePlayers(season).mapIndexedNotNull { player, urls ->
            val raw = urls.getOrNull(index) ?: return@mapIndexedNotNull null
            val url = runCatching { resolveLink(season, raw) }.getOrNull() ?: return@mapIndexedNotNull null
            url.takeIf { it.startsWith("https://") || it.startsWith("http://") }?.let {
                Video.Server("$id|$player", "${URI(it).host} $language", it)
            }
        }.distinctBy { it.src }
    }

}

object MyFluneoProvider : TvSamaAnimeProvider("MyFluneo", "https://myfluneo.eu/") {
    internal fun catalogue(doc: Document) = cards(doc, "a[href*=/anime/]", "a[href*=/anime/]")
        .filter { !it.id.contains("/saison-") }
    internal fun apiCatalogue(data: com.google.gson.JsonObject): List<AppAdapter.Item> = data.getAsJsonArray("items")?.mapNotNull { entry ->
        val item = entry.asJsonObject
        fun text(key: String) = item.get(key)?.takeUnless { it.isJsonNull }?.asString.orEmpty()
        val slug = text("slug").takeIf { Regex("[a-zA-Z0-9-]+").matches(it) } ?: return@mapNotNull null
        val title = text("title").takeIf(String::isNotBlank) ?: return@mapNotNull null
        val id = absolute("anime/$slug")
        val poster = text("thumbnail").takeIf(String::isNotBlank)?.let(::absolute)
        if (text("type").equals("movie", true)) Movie(id, title, overview = text("description"), poster = poster)
        else TvShow(id, title, overview = text("description"), poster = poster)
    }.orEmpty()
    private suspend fun cataloguePage(page: Int, search: String = ""): List<AppAdapter.Item> = apiCatalogue(
        JsonParser.parseString(document("${baseUrl}api/animes?page=$page&pageSize=36&q=${query(search)}",
            referer = "${baseUrl}catalog", accept = "application/json").text()).asJsonObject)
    override suspend fun getHome() = listOf(Category(name, cataloguePage(1)))
    override suspend fun getTvShows(page: Int) = cataloguePage(page).filterIsInstance<TvShow>()
    override suspend fun getMovies(page: Int) = cataloguePage(page).filterIsInstance<Movie>()
    override suspend fun search(query: String, page: Int) = cataloguePage(page, query)
    override suspend fun getMovie(id: String): Movie {
        val doc = document(id)
        return Movie(id, doc.selectFirst("h1")?.text().orEmpty(), poster = doc.selectFirst("meta[property=og:image]")?.absUrl("content"))
    }
    internal fun episodes(doc: Document): List<Episode> = doc.select("a[href*=/saison-][href*=/episode-]").mapNotNull { a ->
        val url = a.absUrl("href")
        val number = Regex("/episode-(\\d+)").find(url)?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
        Episode(id = url, number = number, title = a.selectFirst("h3")?.text() ?: "Épisode $number")
    }.groupBy { it.id }.values.map { duplicates -> duplicates.last() }.sortedBy { it.number }
    override suspend fun getTvShow(id: String): TvShow {
        val doc = document(id)
        val seasons = episodes(doc).groupBy { it.id.substringBefore("/episode-") }.map { (url, eps) ->
            val number = url.substringAfterLast("/saison-").toIntOrNull() ?: 1
            Season(url, number, "Saison $number", episodes = eps)
        }
        return details(id, doc, seasons)
    }
    override suspend fun getEpisodesBySeason(seasonId: String) = episodes(document(seasonId.substringBefore("/saison-")))
        .filter { it.id.substringBefore("/episode-") == seasonId }

    /** Decode Next's JSON string first; only the selected episode may contribute servers. */
    internal fun servers(doc: Document): List<Video.Server> {
        val flight = doc.select("script").mapNotNull { script ->
            val data = script.data().trim()
            if (!data.startsWith("self.__next_f.push(")) return@mapNotNull null
            val payload = JsonParser.parseString(data.removePrefix("self.__next_f.push(").removeSuffix(";").removeSuffix(")"))
            payload.asJsonArray.takeIf { it.size() == 2 && it[0].asInt == 1 }?.get(1)?.asString
        }.joinToString("")
        val escapedMarker = "\\\"episode\\\":{"
        val plainMarker = "\"episode\":{"
        val escaped = flight.indexOf(escapedMarker)
        val marker = if (escaped >= 0) escapedMarker else plainMarker
        val markerIndex = if (escaped >= 0) escaped else flight.indexOf(plainMarker)
        if (markerIndex < 0) error("MyFluneo : données du lecteur introuvables")
        val start = markerIndex + marker.length
        val endMarker = if (escaped >= 0) "},\\\"anime\\\":{" else "},\"anime\":{" 
        val end = flight.indexOf(endMarker, start).takeIf { it >= 0 }
            ?: error("MyFluneo : fiche épisode incomplète")
        val chunk = flight.substring(start, end)
        val json = if (escaped >= 0) JsonParser.parseString("\"{$chunk}\"").asString else "{$chunk}"
        val episode = JsonParser.parseString(json).asJsonObject
        val language = Regex("(?i)\\b(VOSTFR|VF)\\b").find(episode.get("title")?.asString.orEmpty())?.value?.uppercase().orEmpty()
        val embeds = episode.get("embeds_json")?.takeUnless { it.isJsonNull }?.asString?.let { value ->
            runCatching { JsonParser.parseString(value).asJsonObject.entrySet().map { (name, url) -> name to url.asString } }
                .getOrElse { listOf("Lecteur" to value) }
        }.orEmpty()
        return (embeds + listOfNotNull(episode.get("url")?.takeUnless { it.isJsonNull }?.asString?.let { "Lecteur" to it }))
            .mapNotNull { (label, url) ->
                runCatching { URI(url) }.getOrNull()?.takeIf { it.scheme in setOf("http", "https") && it.host != null }
                    ?.let { Video.Server(url, "$label $language".trim(), url) }
            }.distinctBy { it.src }
    }
    override suspend fun getServers(id: String, videoType: Video.Type): List<Video.Server> {
        val doc = document(id)
        return if (videoType is Video.Type.Movie) servers(document(episodes(doc).firstOrNull()?.id ?: id)) else servers(doc)
    }
}

object PapaduStreamProvider : TvSamaAnimeProvider("Papadustream", "https://papadustreami.pics/") {
    override val animation = false
    internal fun catalogue(doc: Document) = cards(doc, "#dle-content .short", "a[href$=.html]")
    override suspend fun getTvShows(page: Int) = catalogue(document("${baseUrl}page/$page/"))
    override suspend fun search(query: String, page: Int): List<AppAdapter.Item> = catalogue(document(
        "${baseUrl}index.php?do=search&subaction=search&story=${query(query)}&search_start=$page&full_search=0"
    ))
    override suspend fun getTvShow(id: String): TvShow {
        val doc = document(id)
        val seasons = doc.select(".seasontab a[href]").mapNotNull { a ->
            val href = a.absUrl("href")
            val number = Regex("/(\\d+)-saison(?:\\.html)?(?:/|$)").find(href)?.groupValues?.get(1)?.toIntOrNull()
                ?: return@mapNotNull null
            Season(if (href.endsWith(".html")) href else href.trimEnd('/') + ".html", number, "Saison $number")
        }.distinctBy { it.id }
        return details(id, doc, seasons).copy(
            title = doc.selectFirst(".full_content-poster img")?.attr("alt") ?: doc.selectFirst("h1")?.text().orEmpty(),
            poster = doc.selectFirst(".full_content-poster")?.let { poster(it) },
            overview = doc.selectFirst(".full_content-desc")?.text(),
        )
    }
    internal fun episodes(doc: Document, seasonId: String): List<Episode> = doc.select("a[href*=-episode.html]").mapNotNull { a ->
        val url = a.absUrl("href")
        val seriesPath = seasonId.substringBeforeLast('/')
        if (!url.startsWith("$seriesPath/")) return@mapNotNull null
        val seasonNumber = Regex("/(\\d+)-saison/").find(url)?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
        if (seasonNumber != seasonId.substringAfterLast('/').removeSuffix("-saison.html").toIntOrNull()) return@mapNotNull null
        val number = Regex("/(\\d+)-episode\\.html").find(url)?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
        Episode(id = url, number = number, title = "Épisode $number")
    }.distinctBy { it.id }.sortedBy { it.number }
    override suspend fun getEpisodesBySeason(seasonId: String): List<Episode> = episodes(document(seasonId), seasonId)
    override suspend fun getServers(id: String, videoType: Video.Type): List<Video.Server> {
        val doc = document(id)
        val frames = frameServers(doc, "#videoIframe iframe, .fplayer iframe, .video iframe")
        check(frames.isNotEmpty() || doc.select("[onclick*=getxfield]").isEmpty()) {
            "Papadustream : validation captcha requise sur le site"
        }
        return frames
    }
}
