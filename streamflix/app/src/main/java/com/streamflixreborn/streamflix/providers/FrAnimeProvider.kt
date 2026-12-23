package com.streamflixreborn.streamflix.providers

import com.google.gson.JsonParser
import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.models.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** FRAnime's public catalogue and player API; indices are zero-based. */
object FrAnimeProvider : TvSamaAnimeProvider("FRAnime", "https://franime.fr/"), MediaAliasesProvider, CatalogueCacheProvider {
    private val client by lazy { OkHttpClient.Builder().dns(com.streamflixreborn.streamflix.utils.DnsResolver.doh)
        .cookieJar(com.streamflixreborn.streamflix.utils.NetworkClient.cookieJar)
        .connectTimeout(6, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).callTimeout(12, TimeUnit.SECONDS).build() }
    private val lock = Mutex()
    private var cached: List<Entry> = emptyList()
    private var byId: Map<String, Entry> = emptyMap()
    private var cachedAt = 0L
    @Volatile private var blockedAddress: String? = null
    fun validationUrl(): String? {
        val address = blockedAddress ?: return null
        val uri = runCatching { java.net.URI(address) }.getOrNull() ?: return null
        val host = uri.host ?: return null
        // Redirect from api.franime.fr to www.franime.fr for user validation
        return if (host.startsWith("api.")) {
            baseUrl.replace("www.", "").replace(".fr/", ".fr") + uri.path + (if (uri.query != null) "?${uri.query}" else "")
        } else {
            address
        }
    }
    private val playerPages = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, String>>()
    override suspend fun clearCatalogueCache(beforeMillis: Long) = lock.withLock {
        if (cachedAt < beforeMillis) { cached = emptyList(); byId = emptyMap(); cachedAt = 0L; playerPages.clear() }
    }
    private fun savedPlayer(path: String): String? = playerPages[path]?.takeIf {
        System.currentTimeMillis() - it.first < 120_000 ||
            com.streamflixreborn.streamflix.utils.SourceWebSession.validatedPage(it.second) != null
    }?.second
    fun accessUrl(id: String): String? {
        val anime = id.substringBefore('#').trimEnd('/').substringAfterLast('/')
        val parameters = id.substringAfter('#', "").split('&').mapNotNull {
            it.split('=', limit = 2).takeIf { pair -> pair.size == 2 }?.let { pair -> pair[0] to pair[1] }
        }.toMap()
        val prefix = "anime/$anime/${parameters["season"] ?: 0}/${parameters["episode"] ?: 0}/${parameters["lang"] ?: "vf"}/"
        return playerPages.keys.sorted().firstNotNullOfOrNull { path -> if (path.startsWith(prefix)) savedPlayer(path) else null } ?: validationUrl()
    }
    override fun aliases(id: String): List<String> {
        val item = byId[id.substringBefore('#').trimEnd('/').substringAfterLast('/')] ?: return emptyList()
        return (listOf(item.title, item.titleO) + item.titles).filter { it.isNotBlank() }.distinct()
    }

    /**
     * One title of the catalogue, kept compact: the published JSON held as a Gson tree weighed
     * 60–90 MB of heap for 30 minutes. Seasons, episodes and players keep their positions, which
     * the player API addresses (`anime/<id>/<season>/<episode>/<lang>/<player>`).
     */
    internal class Entry(val id: String, val title: String, val titleO: String, val titles: List<String>, val format: String,
                         val poster: String, val banner: String, val description: String, val seasons: List<SeasonEntry>) {
        val searchText = (listOf(titleO, title) + titles).joinToString(" ").lowercase()
    }
    internal class SeasonEntry(val title: String, val episodes: List<EpisodeEntry>)
    /** Player labels per language ("vf", "vo"), in the published order. */
    internal class EpisodeEntry(val title: String, val vf: List<String>, val vo: List<String>)

    /** Reads the catalogue as a stream: the whole JSON tree is never built. */
    internal fun parseCatalogue(source: java.io.Reader): List<Entry> {
        val reader = com.google.gson.stream.JsonReader(source)
        val shared = HashMap<String, String>()
        fun share(value: String) = shared.getOrPut(value) { value }
        fun value(): String = when (reader.peek()) {
            com.google.gson.stream.JsonToken.STRING, com.google.gson.stream.JsonToken.NUMBER -> reader.nextString()
            com.google.gson.stream.JsonToken.BOOLEAN -> reader.nextBoolean().toString()
            com.google.gson.stream.JsonToken.NULL -> { reader.nextNull(); "" }
            else -> { reader.skipValue(); "" }
        }
        fun <T> objectOf(read: (String) -> Unit, done: () -> T, empty: T): T {
            if (reader.peek() != com.google.gson.stream.JsonToken.BEGIN_OBJECT) { reader.skipValue(); return empty }
            reader.beginObject(); while (reader.hasNext()) read(reader.nextName()); reader.endObject()
            return done()
        }
        fun <T> arrayOf(item: () -> T): List<T> {
            if (reader.peek() != com.google.gson.stream.JsonToken.BEGIN_ARRAY) { reader.skipValue(); return emptyList() }
            val out = ArrayList<T>(); reader.beginArray(); while (reader.hasNext()) out += item(); reader.endArray()
            out.trimToSize(); return out
        }
        fun players(): List<String> {
            var labels = emptyList<String>()
            return objectOf({ name -> if (name == "lecteurs") labels = arrayOf { share(value()) } else reader.skipValue() }, { labels }, emptyList())
        }
        fun episode(): EpisodeEntry {
            var title = ""; var vf = emptyList<String>(); var vo = emptyList<String>()
            return objectOf({ name -> when (name) {
                "title" -> title = value()
                "lang" -> objectOf({ language -> when (language) { "vf" -> vf = players(); "vo" -> vo = players(); else -> reader.skipValue() } }, { }, Unit)
                else -> reader.skipValue()
            } }, { EpisodeEntry(title, vf, vo) }, EpisodeEntry("", emptyList(), emptyList()))
        }
        fun season(): SeasonEntry {
            var title = ""; var episodes = emptyList<EpisodeEntry>()
            return objectOf({ name -> when (name) { "title" -> title = value(); "episodes" -> episodes = arrayOf(::episode); else -> reader.skipValue() } },
                { SeasonEntry(title, episodes) }, SeasonEntry("", emptyList()))
        }
        fun entry(): Entry? {
            val fields = HashMap<String, String>(); var titles = emptyList<String>(); var seasons = emptyList<SeasonEntry>()
            return objectOf({ name -> when (name) {
                "id", "title", "titleO", "format", "affiche", "banner", "description" -> fields[name] = value()
                "titles" -> { val found = ArrayList<String>()
                    objectOf({ _ -> value().takeIf { it.isNotBlank() }?.let(found::add) }, { }, Unit); titles = found }
                "saisons" -> seasons = arrayOf(::season)
                else -> reader.skipValue()
            } }, { Entry(fields["id"].orEmpty(), fields["title"].orEmpty(), fields["titleO"].orEmpty(), titles, fields["format"].orEmpty(),
                fields["affiche"].orEmpty(), fields["banner"].orEmpty(), fields["description"].orEmpty(), seasons) }, null)
        }
        return arrayOf(::entry).filterNotNull()
    }
    private suspend fun api(path: String): String = withContext(Dispatchers.IO) {
        val host = java.net.URI(baseUrl).host.removePrefix("www.")
        val address = "https://api.$host/api/$path"
        com.streamflixreborn.streamflix.utils.SourceWebSession.validatedPage(address)?.let { html ->
            val json = org.jsoup.Jsoup.parse(html).selectFirst("pre")?.text()
            if (!json.isNullOrBlank() && runCatching { JsonParser.parseString(json) }.isSuccess) return@withContext json
        }
        val (code, original) = client.newCall(Request.Builder().url(address)
            .header("User-Agent", USER_AGENT).header("Content-Type", "application/json")
            .header("Referer", baseUrl).header("Origin", baseUrl.trimEnd('/')).build()).execute().use {
            it.code to it.body?.string().orEmpty()
        }
        val protected = com.streamflixreborn.streamflix.utils.SourceWebSession.protectedPage(original)
        if (protected || code in listOf(401, 403, 429)) blockedAddress = address
        // No hidden anti-bot WebView here: the challenge is solved once by the user on the
        // visible Access screen, which stores the page, and the retry reads validatedPage().
        if (protected) error("FRAnime : validation de sécurité requise — ouvrez l’accès à la source")
        check(code in 200..299) { "FRAnime : accès au lecteur à valider sur le site (HTTP $code)" }
        check(original.isNotBlank() && !original.trimStart().startsWith("<")) { "FRAnime : validation de sécurité requise" }
        if (blockedAddress == address) blockedAddress = null
        original
    }
    private suspend fun catalogue(): List<Entry> = lock.withLock {
        if (cached.isNotEmpty() && System.currentTimeMillis() - cachedAt < 30 * 60_000L) return@withLock cached
        val text = api("animes")
        withContext(Dispatchers.Default) { parseCatalogue(java.io.StringReader(text)) }.also {
            check(it.isNotEmpty()) { "FRAnime : catalogue vide" }
            cached = it; byId = it.associateBy(Entry::id); cachedAt = System.currentTimeMillis()
        }
    }
    private fun title(item: Entry) = item.titleO.ifBlank { item.title }
    private fun id(item: Entry) = absolute("anime/${item.id}")
    private fun isMovie(item: Entry) = item.format.equals("Film", true) || item.format.equals("Movie", true)
    private fun show(item: Entry) = TvShow(id(item), title(item), poster = item.poster, banner = item.banner, overview = item.description)
    private fun movie(item: Entry) = Movie(id(item), title(item), poster = item.poster, banner = item.banner, overview = item.description)
    private suspend fun item(id: String) = catalogue().let { byId[id.substringBefore('#').trimEnd('/').substringAfterLast('/')] }
        ?: error("FRAnime : fiche absente du catalogue")
    override suspend fun getHome() = listOf(Category("Animes", getTvShows(1)), Category("Films", getMovies(1)))
    override suspend fun getTvShows(page: Int) = catalogue().filterNot(::isMovie).drop((page - 1).coerceAtLeast(0) * 48).take(48).map(::show)
    override suspend fun getMovies(page: Int) = catalogue().filter(::isMovie).drop((page - 1).coerceAtLeast(0) * 48).take(48).map(::movie)
    override suspend fun search(query: String, page: Int): List<AppAdapter.Item> {
        val words = query.lowercase().replace('-', ' ').split(' ').filter { it.isNotBlank() }
        return catalogue().filter { item -> words.all { word -> item.searchText.contains(word) } }
            .drop((page - 1).coerceAtLeast(0) * 48).take(48).map { if (isMovie(it)) movie(it) else show(it) }
    }
    private val seasonNumber = Regex("(?i)(?:saison|season)\\s*(\\d+)")
    private val firstNumber = Regex("(\\d+)")
    internal fun seasons(item: Entry, id: String): List<Season> = item.seasons.mapIndexed { seasonIndex, season ->
        val number = seasonNumber.find(season.title)?.groupValues?.get(1)?.toIntOrNull() ?: seasonIndex + 1
        val episodes = season.episodes.flatMapIndexed { index, ep ->
            val epNumber = firstNumber.find(ep.title)?.value?.toIntOrNull() ?: index + 1
            listOf("vf" to ep.vf, "vo" to ep.vo).mapNotNull { (language, players) ->
                if (players.isEmpty()) null else Episode("$id#season=$seasonIndex&episode=$index&lang=$language", epNumber,
                    title = "${ep.title} ${if (language == "vf") "VF" else "VOSTFR"}")
            }
        }
        Season("$id#season=$seasonIndex", number, season.title, episodes = episodes)
    }
    override suspend fun getTvShow(id: String): TvShow = item(id).let { show(it).copy(seasons = seasons(it, id.substringBefore('#'))) }
    override suspend fun getMovie(id: String) = movie(item(id))
    override suspend fun getEpisodesBySeason(seasonId: String) = getTvShow(seasonId.substringBefore('#')).seasons.first { it.id == seasonId }.episodes
    override suspend fun getServers(id: String, videoType: Video.Type): List<Video.Server> {
        val item = item(id)
        val parameters = id.substringAfter('#', "").split('&').mapNotNull { part -> part.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
        val seasonIndex = parameters["season"]?.toIntOrNull() ?: 0
        val episodeIndex = parameters["episode"]?.toIntOrNull() ?: 0
        val episode = item.seasons[seasonIndex].episodes[episodeIndex]
        return (parameters["lang"]?.let(::listOf) ?: listOf("vf", "vo")).flatMap { language ->
            (if (language == "vf") episode.vf else if (language == "vo") episode.vo else emptyList()).mapIndexedNotNull { index, label ->
                if (label.contains("telechargement", true)) null else {
                    val path = "anime/${item.id}/$seasonIndex/$episodeIndex/$language/$index"
                    Video.Server(path, "$label ${if (language == "vf") "VF" else "VOSTFR"}", path)
                }
            }
        }
    }
    internal fun playerUrl(value: String): String? = runCatching {
        val url = value.trim().trim('"').replace("\\/", "/")
        val parsed = java.net.URI(url)
        url.takeIf { parsed.scheme == "https" && !parsed.host.isNullOrBlank() &&
            (parsed.host != java.net.URI(baseUrl).host || parsed.path.trimEnd('/') == "/watch2") }
    }.getOrNull()
    override suspend fun getVideo(server: Video.Server): Video {
        val url = savedPlayer(server.src) ?: (playerUrl(api(server.src)) ?: error("FRAnime : lecteur indisponible ou accès à valider")).also {
            if (playerPages.size >= 32) playerPages.clear()
            playerPages[server.src] = System.currentTimeMillis() to it
        }
        val target = if (java.net.URI(url).host == java.net.URI(baseUrl).host)
            frameServers(document(url)).firstOrNull()?.src ?: error("FRAnime : validation du lecteur requise sur le site")
        else url
        return super.getVideo(server.copy(src = target))
    }
}
