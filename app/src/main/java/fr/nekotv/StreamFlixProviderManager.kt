package fr.nekotv

import android.content.Context
import android.util.Log
import com.streamflixreborn.streamflix.StreamFlixApp
import com.streamflixreborn.streamflix.providers.Provider
import com.streamflixreborn.streamflix.providers.ProviderConfigUrl
import com.streamflixreborn.streamflix.providers.IptvProvider
import com.streamflixreborn.streamflix.providers.TvSamaAnimeProvider
import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.TvShow
import com.streamflixreborn.streamflix.models.Video
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.streamflixreborn.streamflix.utils.UserPreferences
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.text.Normalizer
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap
import java.net.HttpURLConnection
import java.net.URL

internal fun needsSearchVariants(query: String, cards: List<Anime>): Boolean {
    if (TitleAliases.exactVariants(query).isNotEmpty()) return true
    val key = CatalogIdentity.title(query)
    return cards.none { CatalogIdentity.title(it.title) == key } &&
        cards.count { CatalogIdentity.title(it.title).contains(key) } < 2
}

internal fun catalogueProviderPriority(name: String, category: String): Int {
    val anime = category.contains("anime", true) || category.contains("animé", true) || category.contains("animation", true)
    val order = if (anime) listOf("Anime-Sama", "Animes-Sama", "AnimeSite", "WarFlix", "Vostfree")
        else listOf("WarFlix", "Movix", "Anime-Sama", "Wiflix", "FrenchStream", "Frembed")
    return order.indexOf(name).takeIf { it >= 0 } ?: order.size
}

internal const val BROWSE_BATCH_SIZE = 6
internal const val FAILURE_COOLDOWN_MS = 10 * 60_000L

/** Providers that just failed hard (certificate, 403, timeout) move behind the working ones. */
internal fun browseOrder(names: List<String>, recentlyFailed: (String) -> Boolean): List<String> =
    names.filterNot(recentlyFailed) + names.filter(recentlyFailed)

internal fun browseProviderPage(providerCount: Int, page: Int): Pair<Int, Int> {
    val groups = (providerCount + BROWSE_BATCH_SIZE - 1) / BROWSE_BATCH_SIZE
    if (groups == 0) return 0 to page
    val index = (page - 1).coerceAtLeast(0)
    return index % groups * BROWSE_BATCH_SIZE to index / groups + 1
}

internal fun cinemaCatalogueMatches(release: Anime, cards: List<Anime>, enabled: (String) -> Boolean): List<Anime> {
    val names = (listOf(release.title) + release.aliases).map(CatalogIdentity::title).toSet()
    return cards.filter { card ->
        // Same format as the release: a film for a film, a series (or anime series) for a series.
        (card.tag == "Film") == (release.tag == "Film") &&
            (card.provider !in setOf("TMDB", "AlloCiné") && enabled(card.provider) ||
                card.references.any { it.provider !in setOf("TMDB", "AlloCiné") && enabled(it.provider) }) &&
            !CatalogIdentity.haveConflictingExternalIds(release, card) &&
            (CatalogIdentity.shareExternalId(release, card) ||
                ((card.year == null || release.year == null || kotlin.math.abs(card.year - release.year) <= 1) &&
                    (listOf(card.title) + card.aliases).any { CatalogIdentity.title(it) in names }))
    }
}

/** TvSama owns its catalogue; only extraction adapters are shared with StreamFlix. */
class StreamFlixProviderManager private constructor() {
    private val defaultExternalSources = listOf(
        ExternalSource("Vidrift", "https://vidrift.net/", "Lecteur officiel intégré · VF et VOSTFR selon les pistes confirmées"),
        ExternalSource("FRAnime", "https://franime.fr/"),
        ExternalSource("AnimeOVF", "https://animeovf.fr/", "Accès par compte · catalogue intégré indisponible"),
        ExternalSource("Coflix", "https://coflix.ac/", "Protection antibot · catalogue intégré indisponible"),
        ExternalSource("AnimeKO", "https://animeko.ws/"),
        ExternalSource("VoirAnime", "https://voir-anime.to/"),
        ExternalSource("DessinAnime", "https://dessinanime.cc/"),
        ExternalSource("FrenchStreaming", "https://www.french-streaming.tv/"),
        ExternalSource("WarFlix", "https://warflix.im/film/1423191")
    )
    private val externalSources get() = defaultExternalSources.filterNot { external -> providers.any { it.name.equals(external.name, true) } }
        .map { it.copy(url = com.streamflixreborn.streamflix.utils.SourceAddresses.current(it.name, it.url)) }
    /** Every registered adapter is eligible for catalogue search and native playback.
     * Language is decided from the returned title/track, not from the site's default UI language. */
    private val providers by lazy { Provider.providers.keys.filter { CoherentSources.keep(it.name, it.language) } }
    private val preferences by lazy { StreamFlixApp.instance.getSharedPreferences("tvsama_settings", Context.MODE_PRIVATE) }
    private val statuses = ConcurrentHashMap<String, String>()
    private val health = ConcurrentHashMap<String, String>()
    private val addressWarnings = ConcurrentHashMap<String, String>()
    private val addressChecks = Semaphore(6)
    private val directoryLock = Mutex()
    private val refreshLock = Mutex()
    private var directoryEntries = emptyList<DirectorySource>()
    private var directoryCheckedAt = 0L
    private val directoryResults = ConcurrentHashMap<String, String>()
    fun directoryReport(): Map<String, String> = directoryResults.toSortedMap()
    private val details = ConcurrentHashMap<String, Anime>()
    private val cinemaMatches = ConcurrentHashMap<String, Pair<Long, Anime>>()
    private val streamCache = ConcurrentHashMap<String, Pair<Long, List<VideoSource>>>()
    private fun <K, V> evict(map: ConcurrentHashMap<K, V>, limit: Int) {
        if (map.size >= limit) {
            val keys = map.keys().toList()
            keys.take(limit / 4).forEach { map.remove(it) }
        }
    }
    private val rejectedShortMedia: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val serverCache = ConcurrentHashMap<String, Pair<Long, List<Video.Server>>>()
    private val titleAliases = ConcurrentHashMap<String, List<String>>()
    private val relatedLookups = ConcurrentHashMap<String, Pair<Long, List<Anime>>>()
    private val relatedLookupLock = Mutex()
    private val requests = Semaphore(if (LowResourceDevice.isLowResource(StreamFlixApp.instance)) 3 else 12)
    private val extractors = Semaphore(if (LowResourceDevice.isLowResource(StreamFlixApp.instance)) 2 else 4)
    private val detailRequests = Semaphore(if (LowResourceDevice.isLowResource(StreamFlixApp.instance)) 1 else 3)
    private var currentName: String? = null

    private fun protectedAccess(message: String?): Boolean = message.orEmpty().matches(
        Regex("(?i).*(captcha|cloudflare|validation|à valider|accès protégé|protection antibot|http\\s*(401|403|429)).*")
    )

    companion object {
        private val singleton by lazy { StreamFlixProviderManager() }
        fun getInstance() = singleton
        const val SEARCH_MIN_CHARS = 2
        /** Pause after the last keystroke before searching: fewer searches started while typing. */
        const val SEARCH_DEBOUNCE_MS = 450L
        /** Weak projectors: each search costs more, wait a little longer. */
        const val SEARCH_DEBOUNCE_LOW_RESOURCE_MS = 600L
        const val MAX_RESULTS = SearchService.MAX_RESULTS
        private const val FOREIGN_DEFAULTS_KEY = "foreign_provider_defaults_v1"
        /** Languages whose sites never offer VF audio nor French subtitles. English sites stay
         *  enabled: some carry French subtitle tracks, which VOSTFR accepts. */
        internal fun defaultDisabledLanguage(language: String) = language.lowercase() in setOf("es", "it", "de", "pl")
    }
    suspend fun getProviders() = providers.toList()
    suspend fun getProviderNames() = providers.map { it.name } + externalSources.map { it.name }
    fun externalSource(name: String) = externalSources.firstOrNull { it.name == name }
    fun sourceUrl(name: String) = providers.firstOrNull { it.name == name }?.baseUrl ?: externalSource(name)?.url
    fun accessUrl(name: String) = com.streamflixreborn.streamflix.utils.SourceAddresses.pending(name)
        ?: (if (name == "FRAnime") com.streamflixreborn.streamflix.providers.FrAnimeProvider.validationUrl() else null) ?: sourceUrl(name)
    /** Page source utilisée uniquement pour la validation intégrée (« Accès ») ; jamais comme
     *  repli de lecture : toute vidéo est lue par TvSamaPlayer. */
    fun browserUrl(anime: Anime, episode: Episode?): String? {
        com.streamflixreborn.streamflix.utils.SourceAddresses.pending(anime.provider)?.let { return it }
        if (anime.provider == "FRAnime") com.streamflixreborn.streamflix.providers.FrAnimeProvider.accessUrl(episode?.id ?: anime.id)?.let { return it }
        val id = episode?.id?.substringBefore('#')?.takeIf { it.startsWith("http") } ?: anime.id.substringBefore('#')
        val address = if (id.startsWith("http")) id else sourceUrl(anime.provider)?.let { base ->
            val path = when (anime.provider) {
                "Wiflix" -> (if (anime.tag == "Film") "film-en-streaming/" else "serie-en-streaming/") + anime.id
                "FrenchAnime" -> if (anime.tag == "Film") "films-vf-vostfr/${anime.id}.html"
                    else (episode?.id?.substringBeforeLast('_') ?: anime.id).removeSuffix(".html") + ".html"
                else -> anime.id
            }
            java.net.URI(base).resolve(path).toString()
        }
        return address?.let(com.streamflixreborn.streamflix.utils.SourceAddresses::rewrite)?.takeIf {
            runCatching { java.net.URI(it).scheme in listOf("https", "http") }.getOrDefault(false)
        }
    }
    /** In-memory copy of `disabled_providers`: this check runs for every card of every
     *  catalogue row, so it must not copy or re-read the preference set each time. */
    @Volatile private var disabledProviders: Set<String>? = null
    private fun disabledProviders(): Set<String> = disabledProviders ?: synchronized(this) {
        disabledProviders ?: run {
            val stored = preferences.getStringSet("disabled_providers", emptySet()).orEmpty().toSet()
            val migrated = if (preferences.getBoolean(FOREIGN_DEFAULTS_KEY, false)) stored else {
                // One-time default: catalogue sites in a language that never carries VF audio or
                // French subtitles cost a request each on every home/search load and can never
                // pass the VF/VOSTFR gate. They stay registered and can be re-enabled in Sources.
                val foreign = Provider.providers.keys.filter { it !is IptvProvider && defaultDisabledLanguage(it.language) }
                    .map { it.name }
                (stored + foreign).also {
                    preferences.edit().putStringSet("disabled_providers", it).putBoolean(FOREIGN_DEFAULTS_KEY, true).apply()
                }
            }
            migrated.also { disabledProviders = it }
        }
    }
    fun isProviderEnabled(name: String) = name !in disabledProviders()
    @Synchronized
    fun setProviderEnabled(name: String, enabled: Boolean) {
        val disabled = disabledProviders().toMutableSet()
        if (enabled) disabled.remove(name) else disabled.add(name)
        disabledProviders = disabled.toSet()
        preferences.edit().putStringSet("disabled_providers", disabled).apply()
        streamCache.clear()
        serverCache.clear()
        details.clear(); relatedLookups.clear(); cinemaMatches.clear()
        if (!enabled) { health.remove(name); statuses.remove(name) }
    }
    fun providerStatuses(): Map<String, String> = statuses.toMap()
    fun sourceHealth(): Map<String, String> = (health.keys + addressWarnings.keys).filter(::isProviderEnabled).associateWith { name ->
        listOfNotNull(addressWarnings[name]?.let { "⚠ $it" }, health[name]).joinToString(" • ")
    }
    fun rejectShortStream(source: VideoSource) {
        rejectedShortMedia.add(source.url)
        streamCache.replaceAll { _, cached -> cached.first to cached.second.filterNot { it.url == source.url } }
        health[source.provider] = "⚠ Lecteur écarté : extrait court ou durée inconnue · essayez un autre lecteur"
    }
    fun confirmProgramPlayback(source: VideoSource, durationMs: Long) {
        if (durationMs >= 90_000 && source.url !in rejectedShortMedia)
            health[source.provider] = "✓ Lecture confirmée sur un programme pendant 90 s · autres titres non testés"
    }
    suspend fun setCurrentProviderByName(name: String): Boolean {
        if (providers.none { it.name == name }) return false
        currentName = name
        return true
    }
    suspend fun getCurrentProvider() = providers.firstOrNull { it.name == currentName } ?: providers.first()
    private fun owner(name: String) = providers.firstOrNull { it.name == name }
        ?: error("Source introuvable : $name")
    fun canonicalCacheKey(a: Anime): String {
        val yearPart = CatalogIdentity.effectiveYear(a)?.toString() ?: "ny"
        val external = a.tmdbId?.takeIf { it > 0 }?.let { "tmdb:$it" }
            ?: CatalogIdentity.imdbId(a.imdbId)?.let { "imdb:$it" }
            ?: "prov:${a.provider}|${a.id}"
        return "${a.tag}|$external|$yearPart|${a.provider}|${a.id}"
    }
    private fun identity(a: Anime) = canonicalCacheKey(a)
    // Provider-local episode IDs can change when a detail page finishes loading.
    // Season and episode numbers identify the selection shown by EpisodePicker.
    internal fun sourceCacheKey(anime: Anime, episode: Episode, language: String) =
        "${identity(anime)}|${episode.seasonNumber}|${episode.number}|$language"
    private fun normalized(value: String) = Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}"), "").replace(languageMarker, " ")
        .replace(Regex("[^a-z0-9]"), "")

    private val languageMarker = Regex(
        "(?i)(?<![a-z])(truefrench|french|vfq|vff|vostfr|vost|vf|vo|fr)(?![a-z])"
    )

    private fun displayTitle(value: String) = value
        .replace(languageMarker, " ")
        .replace(Regex("\\(\\s*\\)|\\[\\s*\\]"), " ")
        .replace(Regex("\\s{2,}"), " ")
        .trim(' ', '-', '·', '|')

    private fun languageHint(value: String): String? {
        val marker = languageMarker.find(value)?.value?.lowercase() ?: return null
        return when (marker) { "vostfr", "vost" -> "VOSTFR"; "vo" -> "VO"; else -> "VF" }
    }

    private fun editionMatches(expected: Anime, loaded: Anime): Boolean {
        if (CatalogIdentity.haveConflictingExternalIds(expected, loaded)) return false
        if (CatalogIdentity.shareExternalId(expected, loaded)) return true
        val isMovie = expected.tag == "Film" || loaded.tag == "Film"
        val expectedYear = CatalogIdentity.effectiveYear(expected)
        val loadedYear = editionYear(expected, loaded)
        if (isMovie) {
            if (expected.tag.isNotBlank() && loaded.tag.isNotBlank() && expected.tag != loaded.tag &&
                !CatalogIdentity.isMovieTitle(expected.title) && !CatalogIdentity.isMovieTitle(loaded.title)) {
                return false
            }
            if (expectedYear != null && loadedYear != null && kotlin.math.abs(expectedYear - loadedYear) > 1) return false
            val loadedTitleYear = CatalogIdentity.titleYear(loaded.title)
            if (expectedYear != null && loadedTitleYear != null && kotlin.math.abs(expectedYear - loadedTitleYear) > 1) return false
            val expectedTitleYear = CatalogIdentity.titleYear(expected.title)
            if (expectedTitleYear != null && loadedYear != null && kotlin.math.abs(expectedTitleYear - loadedYear) > 1) return false
        } else {
            // For series (e.g. Saiki Kusuo), seasons air over multiple years
            if (expectedYear != null && loadedYear != null && (loadedYear < expectedYear - 1 || loadedYear > expectedYear + 15)) {
                return false
            }
        }
        val candidate = AdapterMatching.Candidate(
            title = loaded.title,
            year = loadedYear,
            tag = loaded.tag,
            imdbId = loaded.imdbId,
            tmdbId = loaded.tmdbId
        )
        val decision = AdapterMatching.decide(expected, candidate)
        if (!decision.accepted && decision.reason in listOf("external-id-mismatch", "type-mismatch", "year-mismatch")) {
            return false
        }
        return true
    }

    private fun searchQueries(query: String): List<String> {
        val trimmed = query.trim()
        val folded = Normalizer.normalize(trimmed.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}"), "")
            .replace(Regex("[^a-z0-9]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        val words = folded.split(' ').filter { it.isNotBlank() }
        val aliasVariants = TitleAliases.variants(trimmed) + TitleAliases.variants(folded)
        return (listOf(trimmed) + aliasVariants + titleAliases[CatalogIdentity.title(trimmed)].orEmpty() + listOf(folded, folded.replace(" ", ""), words.joinToString("-")))
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
    }

    /** Last hard failure per provider: such a provider is browsed last for a while. */
    private val recentFailures = ConcurrentHashMap<String, Long>()
    internal fun recentlyFailed(name: String, now: Long = System.currentTimeMillis()) =
        recentFailures[name]?.let { now - it < FAILURE_COOLDOWN_MS } == true
    /** Browse order frozen at page 1, so a provider moved by the cool-down is never skipped by paging. */
    private val browseOrders = ConcurrentHashMap<String, List<String>>()

    private suspend fun <T> attempt(name: String, fallback: T, timeoutMillis: Long = 25_000, block: suspend () -> T): T = try {
        withTimeout(timeoutMillis) { block() }.also {
            statuses[name] = "Disponible"; recentFailures.remove(name)
            ProviderReliability.record(preferences, name, ok = true)
        }
    } catch (e: TimeoutCancellationException) {
        currentCoroutineContext().ensureActive()
        Log.d("TvSama", "Provider $name: délai ${timeoutMillis} ms dépassé")
        recentFailures[name] = System.currentTimeMillis()
        ProviderReliability.record(preferences, name, ok = false)
        statuses[name] = "Délai dépassé"; fallback
    } catch (e: CancellationException) { throw e
    } catch (e: LinkageError) {
        crashLog("Provider:$name", e.message ?: "dépendance native indisponible", e)
        statuses[name] = "Indisponible • dépendance native"
        fallback
    } catch (e: Exception) {
        crashLog("Provider:$name", e.message ?: "erreur inconnue", e)
        Log.d("TvSama", "Provider $name: ${e.javaClass.simpleName} ${e.message?.take(120)}")
        val protected = protectedAccess(e.message)
        if (protected && health[name]?.startsWith("✓") != true) health[name] = "⚠ Validation du site requise · ouvrez « Ouvrir le site »"
        // A 404 usually means "this title is not on the site", not a broken site.
        if (!Regex("\\b404\\b").containsMatchIn(e.message.orEmpty())) {
            recentFailures[name] = System.currentTimeMillis()
            ProviderReliability.record(preferences, name, ok = false)
        }
        statuses[name] = "${if (protected) "Validation requise" else "Indisponible"} • ${e.message?.take(70) ?: "erreur réseau"}"
        fallback
    }

    /** Exécute un bloc avec protection crash : toute exception est capturée et retournée
     *  sous forme de valeur par défaut pour éviter qu'un fournisseur ne fasse planter
     *  toute la recherche des sources. */
    private suspend fun <T> safeAttempt(fallback: T, block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) { throw e
    } catch (_: Exception) { fallback }

    suspend fun atomicSearch(query: String, category: String = "Séries", page: Int = 1) = searchAllProviders(query, category, page)

    /** Anime sites; a French drama or film site built like one (animation = false) is not. */
    private fun animeCatalogue(it: Provider) = (it as? TvSamaAnimeProvider)?.animation == true ||
        it.name.contains("anime", true) || it.name.contains("manga", true)
    private fun catalogueProviders(query: String, category: String): List<Provider> {
        val cat = category.lowercase()
        val isAnimationCategory = cat.contains("anime") || cat.contains("animé") || cat.contains("animation")
        return providers.filter { isProviderEnabled(it.name) }.filter {
            when {
                cat == "tv" || cat.contains("direct") || cat.contains("tv en") -> it is IptvProvider
                query.isNotBlank() && isAnimationCategory -> it !is IptvProvider && animeCatalogue(it)
                query.isNotBlank() -> it !is IptvProvider && (!cat.contains("film") || Provider.supportsMovies(it))
                isAnimationCategory -> animeCatalogue(it)
                else -> it !is IptvProvider
            }
        }.sortedBy { catalogueProviderPriority(it.name, category) }
            // What each site really did (kept across launches) reorders the fixed preference.
            .let { ProviderReliability.arrange(it, { p -> p.name }, { name -> ProviderReliability.get(preferences, name) }) }
    }

    fun browseFirstRoundPages(category: String): Int =
        (catalogueProviders("", category).size + BROWSE_BATCH_SIZE - 1) / BROWSE_BATCH_SIZE

    suspend fun searchAllProviders(query: String, category: String, page: Int = 1, includePopularity: Boolean = true,
        onPartial: (suspend (List<Anime>) -> Unit)? = null): List<Anime> = withContext(Dispatchers.IO) {
        val partialMutex = Mutex()
        val partialCallbackMutex = Mutex()
        val partialItems = mutableListOf<Anime>()
        var lastPartialAt = 0L
        val cat = category.lowercase()
        val eligible = catalogueProviders(query, category).let { providers ->
            if (query.isNotBlank()) providers
            else {
                val key = category.lowercase()
                val order = if (page <= 1) browseOrder(providers.map { it.name }, ::recentlyFailed).also { browseOrders[key] = it }
                    else browseOrders[key] ?: providers.map { it.name }
                providers.sortedBy { order.indexOf(it.name).let { index -> if (index < 0) Int.MAX_VALUE else index } }
            }
        }
        val (offset, providerPage) = if (query.isBlank()) browseProviderPage(eligible.size, page) else 0 to page
        val selected = if (query.isBlank()) eligible.drop(offset).take(BROWSE_BATCH_SIZE) else eligible
        val queryVariants = if (query.isNotBlank()) searchQueries(query).take(5) else emptyList()
        fun mapItems(provider: Provider, items: List<com.streamflixreborn.streamflix.adapters.AppAdapter.Item>): List<Anime> =
            items.mapNotNull { item -> when (item) {
                is Movie -> movie(item, provider.name)
                is TvShow -> show(item, provider.name)
                is com.streamflixreborn.streamflix.models.Episode -> item.tvShow?.let { show(it, provider.name) }
                else -> null
            } }.map { card ->
                val aliases = (provider as? com.streamflixreborn.streamflix.providers.MediaAliasesProvider)?.aliases(card.id).orEmpty()
                if (aliases.isNotEmpty()) (aliases + card.title).forEach { titleAliases[CatalogIdentity.title(it)] = aliases }
                card.copy(aliases = aliases)
            }.filter { a -> a.id !in setOf("creador-info", "apoyo-nando") }.filter { a ->
                when { cat.contains("film") -> a.tag == "Film"
                    cat.contains("série") || cat.contains("serie") -> a.tag != "Film"
                    else -> true }
            }.distinctBy { identity(it) }
        suspend fun publishPartial(cards: List<Anime>) {
            if (onPartial == null || cards.isEmpty()) return
            val shouldPublish = partialMutex.withLock {
                partialItems.addAll(cards)
                val now = System.nanoTime()
                if (now - lastPartialAt >= 200_000_000L) {
                    lastPartialAt = now
                    true
                } else false
            }
            if (shouldPublish) partialCallbackMutex.withLock {
                val snapshot = partialMutex.withLock { partialItems.toList() }
                onPartial(rankCatalogue(CatalogIdentity.merge(snapshot.map { it.copy(title = displayTitle(it.title)) }), query))
            }
        }
        val popularity = if (includePopularity) async { cataloguePopularity(query) } else null
        val found = selected.map { provider -> async {
            val published = mutableListOf<com.streamflixreborn.streamflix.adapters.AppAdapter.Item>()
            val initialPublishedIds = mutableSetOf<String>()
            val result = requests.withAbandonablePermit { attempt(
                provider.name,
                published,
                timeoutMillis = if (query.isNotBlank()) 20_000L else 12_000L
            ) {
                val items = when {
                    query.isNotBlank() -> {
                        // Exact title and the first canonical alias cover the normal
                        // path. The folded variants remain available as the third
                        // fallback without multiplying the latency on every source.
                        val firstPage = provider.search(queryVariants.first(), page)
                        published += firstPage
                        val firstCards = mapItems(provider, firstPage)
                        initialPublishedIds += firstCards.map { it.id }
                        publishPartial(firstCards)
                        // Keep alias/folded queries available for providers with fragile
                        // search indexes. Cap only the accumulated catalogue, never the
                        // decision to try another query variant.
                        if (needsSearchVariants(query, firstCards)) {
                            for (variant in queryVariants.drop(1)) {
                                if (published.size >= 24) break
                                published += provider.search(variant, page)
                            }
                        }
                        published
                    }
                    cat.contains("film") -> if (Provider.supportsMovies(provider)) provider.getMovies(providerPage) else emptyList()
                    cat.contains("série") || cat.contains("serie") -> if (Provider.supportsTvShows(provider)) provider.getTvShows(providerPage) else emptyList()
                    providerPage > 1 -> (if (Provider.supportsMovies(provider)) provider.getMovies(providerPage) else emptyList()) +
                        (if (Provider.supportsTvShows(provider)) provider.getTvShows(providerPage) else emptyList())
                    else -> provider.getHome().flatMap { it.list }
                }
                items.toMutableList()
            } }.let { items -> attempt(provider.name, emptyList<Anime>(), 12_000) { mapItems(provider, items) } }
            publishPartial(result.filterNot { it.id in initialPublishedIds })
            result
                } }.awaitAll().let { buckets ->
                    (0 until (buckets.maxOfOrNull { it.size } ?: 0)).flatMap { index -> buckets.mapNotNull { it.getOrNull(index) } }
                }
        val requestedLanguage = when {
            cat.contains("vost") || cat.contains("vo sous") -> "VOSTFR"
            cat == "vf" || cat.contains("version française") -> "VF"
            else -> null
        }
        val languageFiltered = found.filter { item ->
            requestedLanguage == null || languageHint(item.title) == null || languageHint(item.title) == requestedLanguage
        }
        rankCatalogue(CatalogIdentity.merge(languageFiltered.map { it.copy(title = displayTitle(it.title)) }), query, popularity?.await().orEmpty())
    }

    private suspend fun discoverRelatedCards(anime: Anime): List<Anime> {
        if (anime.isLiveContent()) return emptyList()
        return relatedLookupLock.withLock {
            val key = "${anime.tag}|${anime.tmdbId ?: ""}|${CatalogIdentity.imdbId(anime.imdbId) ?: ""}|${CatalogIdentity.title(anime.title)}|${CatalogIdentity.effectiveYear(anime)}"
            relatedLookups[key]?.takeIf { System.currentTimeMillis() - it.first <
                if (it.second.isEmpty()) 15_000 else 120_000 }?.let { return@withLock it.second }
            val titleKey = CatalogIdentity.title(anime.title)
            titleAliases[titleKey] = (titleAliases[titleKey].orEmpty() + anime.aliases + TitleAliases.exactVariants(anime.title))
                .distinct()
            val isAnime = anime.tag == "Série" && (anime.genres.any { it.contains("animation", true) } ||
                anime.provider.contains("anime", true) || anime.references.any { it.provider.contains("anime", true) } ||
                TitleAliases.exactVariants(anime.title).isNotEmpty())
            var partial = emptyList<Anime>()
            val cards = withTimeoutOrNull(12_000) {
                searchAllProviders(if (anime.tag == "Série") CatalogIdentity.numberedBase(anime.title) else anime.title,
                    if (anime.tag == "Série") if (isAnime) "Anime" else "Séries" else "Films",
                    includePopularity = false, onPartial = { partial = it })
            } ?: partial
            val matched = relatedCatalogueMatches(anime, cards)
            if (relatedLookups.size >= 64) relatedLookups.entries.minByOrNull { it.value.first }?.let { relatedLookups.remove(it.key) }
            relatedLookups[key] = System.currentTimeMillis() to matched
            matched
        }
    }

    suspend fun loadDetails(anime: Anime, onPartial: (suspend (Anime) -> Unit)? = null): Anime = withContext(Dispatchers.IO) {
        // A merged card may display a film while its catalogue reference is still a series
        // page (or the reverse). Always load the page with the tag the provider published.
        val primaryRef = anime.references.firstOrNull { it.provider == anime.provider && it.id == anime.id }
            ?: MediaReference(anime.provider, anime.id, anime.tag)
        // The series' official episode list, asked at once: the first episodes shown already hold every
        // season (and the specials), instead of seasons appearing one site after another.
        val canonStarted = System.currentTimeMillis()
        val canonJob = if (anime.tag != "Film" && !anime.isLiveContent()) async {
            withTimeoutOrNull(5_000) { SeriesCanon.forSeries(StreamFlixApp.instance, anime) }
        } else null
        suspend fun withCanon(item: Anime): Anime {
            val job = canonJob ?: return item
            val canon = if (job.isCompleted) job.await()
                else withTimeoutOrNull((3_000 - (System.currentTimeMillis() - canonStarted)).coerceAtLeast(0)) { job.await() }
            return SeriesCanon.complete(item, canon)
        }
        val partialCallback = onPartial
        val onPartial: (suspend (Anime) -> Unit)? = partialCallback?.let { callback -> val wrapped: suspend (Anime) -> Unit = { item -> callback(withCanon(item)) }; wrapped }
        val primary = if (isProviderEnabled(anime.provider)) async {
            val item = try {
                loadProviderDetails(anime.copy(tag = primaryRef.tag, references = listOf(primaryRef)))
                    .takeIf { it.episodes.isNotEmpty() && editionMatches(anime, it) }
            }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { crashLog("Details:${anime.provider}", e.message ?: "erreur inconnue", e); statuses[anime.provider] = "Fiche indisponible • ${e.message?.take(60).orEmpty()}"; null }
            catch (_: Error) { statuses[anime.provider] = "Fiche indisponible"; null }
            if (item != null) onPartial?.invoke(item.copy(references = CatalogIdentity.coalesceReferences(listOf(primaryRef) + anime.references)
                .filter { isProviderEnabled(it.provider) }))
            item
        } else null
        val relatedCards = discoverRelatedCards(anime)
        val seriesTitle = relatedCards.firstOrNull { card -> card.references.any { it.id == anime.id && it.provider == anime.provider } }?.title ?: anime.title
        val related = relatedCards.flatMap { it.references }
        val references = CatalogIdentity.coalesceReferences(listOf(primaryRef) + anime.references + related)
            .filter { isProviderEnabled(it.provider) }
        Log.d("TvSama", "Details ${anime.title} [${anime.provider}] refs=${(listOf(primaryRef) + anime.references + related).distinctBy { Triple(it.provider, it.id, it.tag) }.joinToString { it.provider + (if (isProviderEnabled(it.provider)) "" else "(off)") }}")
        fun combine(items: List<Anime>): Anime {
            val loaded = items.sortedBy { item -> references.indexOfFirst { it.provider == item.provider && it.id == item.id } }
            val first = loaded.first()
            val resolvedReferences = references.map { ref ->
                if (ref.seasonHint != null) ref else {
                    val published = loaded.firstOrNull { it.provider == ref.provider && it.id == ref.id }
                    ref.copy(seasonHint = published?.let { CatalogIdentity.seasonNumber(it.title, anime.title) })
                }
            }
            return SeparateSeasons.complete(first.copy(title = if (first.tag == "Série") CatalogIdentity.seriesTitle(seriesTitle) else first.title,
                poster = anime.poster.ifBlank { first.poster }, banner = anime.banner.ifBlank { first.banner },
                references = resolvedReferences,
                episodes = loaded.flatMap { it.episodes }.distinctBy { "${it.seasonNumber}|${it.number}|${it.language}" }
                    .sortedWith(compareBy<Episode> { it.seasonNumber }.thenBy { it.number }),
                aliases = (anime.aliases + loaded.flatMap { it.aliases }).distinct(),
                imdbId = loaded.firstNotNullOfOrNull { it.imdbId },
                tmdbId = loaded.mapNotNull { it.tmdbId }.distinct().singleOrNull() ?: anime.tmdbId,
                year = anime.year ?: first.year,
                originalLanguage = loaded.firstNotNullOfOrNull { it.originalLanguage } ?: anime.originalLanguage))
        }
        val completed = mutableListOf<Anime>()
        val completedLock = Mutex()
        withTimeoutOrNull(45_000) { coroutineScope {
            references.map { ref -> launch {
                val item = if (ref == primaryRef && primary != null) primary.await() else detailRequests.withAbandonablePermit {
                    try {
                        loadProviderDetails(anime.copy(title = seriesTitle, provider = ref.provider, id = ref.id, tag = ref.tag,
                            references = listOf(ref))).also { Log.d("TvSama", "Details ${ref.provider}: chargé ${it.title} ${it.year} ${it.tag} ep=${it.episodes.size} edition=${editionMatches(anime, it)}") }
                            .takeIf { it.episodes.isNotEmpty() && editionMatches(anime, it) }
                    } catch (e: TimeoutCancellationException) {
                        currentCoroutineContext().ensureActive(); statuses[ref.provider] = "Délai dépassé"; Log.d("TvSama", "Details ${ref.provider}: délai"); null
                    } catch (e: CancellationException) { throw e
                    } catch (e: Exception) {
                        Log.d("TvSama", "Details ${ref.provider}: ${e.javaClass.simpleName} ${e.message?.take(150)}")
                        statuses[ref.provider] = "Fiche indisponible • ${e.message?.take(60).orEmpty()}"; null
                    } catch (e: Error) { Log.d("TvSama", "Details ${ref.provider}: Error ${e.javaClass.name} ${e.message?.take(150)}", e); statuses[ref.provider] = "Fiche indisponible"; null }
                }
                Log.d("TvSama", "Details ${ref.provider}: ${item?.episodes?.size ?: "rejeté/échec"} épisodes")
                if (item != null) {
                    val partial = completedLock.withLock { completed += item; combine(completed) }
                    if (ref != primaryRef) onPartial?.invoke(partial)
                }
            } }.joinAll()
        } }
        val combined = completedLock.withLock { completed.takeIf { it.isNotEmpty() }?.let(::combine) }
            ?: anime.copy(references = references.filter { isProviderEnabled(it.provider) })
        val enriched = if (combined.isLiveContent()) combined else coroutineScope {
            // TMDb (genres, IMDb id, dates) and TVmaze (episodes) at the same time: one slow
            // service no longer leaves the other without time.
            val tmdb = async { withTimeoutOrNull(3_500) { enrichWithTmdb(combined) } }
            val series = withTimeoutOrNull(3_000) { enrichSeries(combined) } ?: combined
            tmdb.await()?.let { mergeEnrichments(combined, series, it) } ?: series
        }
        if (canonJob == null) enriched else {
            // A card without IMDb id may only get one from TMDb: the list is then found by that id.
            val canon = canonJob.await() ?: withTimeoutOrNull(4_000) { SeriesCanon.forSeries(StreamFlixApp.instance, enriched) }
            SeriesCanon.complete(enriched, canon)
        }
    }

    /** The address a source uses now: the user's own, or the original one after every remembered move. */
    fun currentAddress(name: String): String? {
        val base = originalAddress(name) ?: return null
        return com.streamflixreborn.streamflix.utils.SourceAddresses.custom(name) ?: com.streamflixreborn.streamflix.utils.SourceAddresses.rewrite(base)
    }
    fun pendingAddress(name: String): String? = com.streamflixreborn.streamflix.utils.SourceAddresses.pending(name)
    fun customAddress(name: String): String? = com.streamflixreborn.streamflix.utils.SourceAddresses.custom(name)
    private fun originalAddress(name: String) = providers.firstOrNull { it.name == name }?.baseUrl
        ?: defaultExternalSources.firstOrNull { it.name == name }?.url

    /**
     * Applies an address the user chose (the proposed one, or one typed in « Adresse perso »):
     * it must be a public HTTPS site that answers; a challenge page is accepted (validated in
     * « Ouvrir le site »). [custom] pins it: automatic directories then leave it alone.
     */
    suspend fun useAddress(name: String, address: String, custom: Boolean): String = directoryLock.withLock {
        val previous = originalAddress(name) ?: error("Source inconnue")
        val reach = com.streamflixreborn.streamflix.providers.SourceAddressValidation.reach(address)
        if (reach is com.streamflixreborn.streamflix.providers.SourceAddressValidation.Reach.Unreachable) {
            health[name] = "✕ ${reach.reason} · adresse précédente conservée"
            error(reach.reason)
        }
        val target = when (reach) { is com.streamflixreborn.streamflix.providers.SourceAddressValidation.Reach.Ok -> reach.address; is com.streamflixreborn.streamflix.providers.SourceAddressValidation.Reach.NeedsValidation -> reach.address; else -> address }
        check(com.streamflixreborn.streamflix.utils.SourceAddresses.update(name, previous, target)) { "Adresse refusée : https:// sans identifiant ni paramètre" }
        if (custom) com.streamflixreborn.streamflix.utils.SourceAddresses.pinCustom(name, target) else com.streamflixreborn.streamflix.utils.SourceAddresses.unpinCustom(name)
        com.streamflixreborn.streamflix.utils.SourceAddresses.clearPending(name)
        providers.firstOrNull { it.name == name }?.let { provider ->
            UserPreferences.setProviderCache(provider, UserPreferences.PROVIDER_URL, target)
            (provider as? com.streamflixreborn.streamflix.providers.CatalogueCacheProvider)?.clearCatalogueCache()
        }
        addressWarnings.remove(name)
        details.entries.removeIf { it.value.provider == name }
        serverCache.clear(); streamCache.clear(); cinemaMatches.clear(); relatedLookups.clear()
        val host = java.net.URI(target).host ?: target
        val message = if (reach is com.streamflixreborn.streamflix.providers.SourceAddressValidation.Reach.NeedsValidation) "⚠ Adresse appliquée : $host · validez le site avec « Ouvrir le site »"
            else "✓ Adresse appliquée : $host"
        health[name] = message; directoryResults[name] = message
        message
    }

    /** Back to automatic addresses: the next directory check may move the source again. */
    fun clearCustomAddress(name: String) {
        com.streamflixreborn.streamflix.utils.SourceAddresses.unpinCustom(name)
        directoryCheckedAt = 0L
        health[name] = "○ Adresse automatique · actualisez pour chercher la dernière"
    }

    /**
     * The address proposed by the directories, applied on request. A catalogue check is tried
     * first; when the site cannot prove its catalogue that way (or asks for a challenge), the
     * user's choice still applies as long as the site answers.
     */
    suspend fun applyPendingAddress(name: String): String? {
        val candidate = com.streamflixreborn.streamflix.utils.SourceAddresses.pending(name) ?: return null
        val validated = try { withTimeoutOrNull(10_000) { com.streamflixreborn.streamflix.providers.SourceAddressValidation.resolve(name, candidate) } }
            catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        return useAddress(name, validated ?: candidate, custom = false)
    }
    suspend fun retrySourceAccess(name: String) {
        ProviderReliability.reset(preferences, name)
        applyPendingAddress(name)
    }

    private suspend fun loadProviderDetails(anime: Anime): Anime {
        val provider = owner(anime.provider)
        details[identity(anime) + "|" + anime.title]?.let { return it.copy(references = anime.references) }
        var partial = false
        val loaded = if (anime.tag == "Film") withTimeout(35_000) { movie(provider.getMovie(anime.id), provider.name) }
        else {
            val tv = withTimeout(35_000) { provider.getTvShow(anime.id) }
            val seasonResults = coroutineScope { tv.seasons.map { season -> async {
                requests.withAbandonablePermit {
                    try {
                        val eps = if (season.episodes.isNotEmpty()) season.episodes else
                            withTimeout(25_000) { provider.getEpisodesBySeason(season.id) }
                        eps.map { ep ->
                            val title = ep.title ?: "Épisode ${ep.number}"
                            Episode(title, ep.overview.orEmpty(), emptyList(), ep.id, ep.number,
                                if (tv.seasons.size == 1 && season.number <= 1)
                                    CatalogIdentity.seasonNumber(tv.title, anime.title) ?: season.number
                                else season.number.coerceAtLeast(0), artwork(ep.poster, provider.name), episodeLanguage(title, ep.overview.orEmpty(), provider.language))
                        } to (eps.isEmpty() || (provider as? com.streamflixreborn.streamflix.providers.PartialSeasonProvider)?.isIncomplete(season.id) == true)
                    } catch (e: TimeoutCancellationException) {
                        currentCoroutineContext().ensureActive()
                        emptyList<Episode>() to true
                    } catch (e: CancellationException) { throw e
                    } catch (e: Exception) { emptyList<Episode>() to true }
                }
            } }.awaitAll() }
            partial = seasonResults.any { it.second }
            val episodes = seasonResults.flatMap { it.first }
                .distinctBy { "${it.seasonNumber}|${it.id}" }
                .sortedWith(compareBy<Episode> { it.seasonNumber }.thenBy { it.number })
            show(tv, provider.name).copy(episodes = episodes)
        }
        statuses[provider.name] = if (partial) "Disponible • certaines saisons n’ont pas répondu" else "Disponible"
        val result = loaded.copy(references = anime.references, imdbId = loaded.imdbId ?: anime.imdbId,
            aliases = (anime.aliases + (provider as? com.streamflixreborn.streamflix.providers.MediaAliasesProvider)?.aliases(anime.id).orEmpty()).distinct(),
            poster = loaded.poster.ifBlank { anime.poster }, banner = loaded.banner.ifBlank { anime.banner },
            description = loaded.description.ifBlank { TvSamaAnimeProvider.cleanSynopsis(anime.description) },
            genres = loaded.genres.ifEmpty { anime.genres }, year = loaded.year ?: anime.year,
            firstAired = preciseReleaseDate(loaded.firstAired, anime.firstAired),
            popularity = maxOf(loaded.popularity, anime.popularity),
            rating = if (loaded.voteCount > 0) loaded.rating else anime.rating,
            voteCount = maxOf(loaded.voteCount, anime.voteCount))
        // A partial response remains retryable instead of poisoning the detail cache.
        if (!partial && result.episodes.isNotEmpty()) {
            evict(details, 48)
            details[identity(anime) + "|" + anime.title] = result
        }
        return result
    }
    suspend fun getDetails(anime: Anime) = loadDetails(anime)
    suspend fun findCinemaMovie(anime: Anime): Anime = coroutineScope {
        val cacheKey = "${identity(anime)}|${anime.title}"
        fun withReleaseMetadata(available: Anime) = available.copy(
            poster = anime.poster.ifBlank { available.poster },
            description = available.description.ifBlank { anime.description },
            firstAired = preciseReleaseDate(anime.firstAired, available.firstAired),
            year = anime.year ?: available.year)
        cinemaMatches[cacheKey]?.takeIf { System.currentTimeMillis() - it.first < 120_000L && isProviderEnabled(it.second.provider) }
            ?.let { return@coroutineScope withReleaseMetadata(it.second) }
        fun matches(cards: List<Anime>) = cinemaCatalogueMatches(anime, cards, ::isProviderEnabled)
        var partial = emptyList<Anime>()
        val firstMatch = CompletableDeferred<Anime?>()
        val search = launch {
            try {
                val cards = withTimeoutOrNull(8_000) {
                    searchAllProviders(anime.title, if (anime.tag == "Film") "Films" else "Séries", onPartial = { snapshot ->
                        partial = matches(snapshot)
                        // External identity is strong enough to accept a partial result;
                        // title-only homonyms still wait for the full search.
                        val exact = partial.filter { CatalogIdentity.shareExternalId(anime, it) }
                        if (exact.isNotEmpty()) firstMatch.complete(CatalogIdentity.merge(exact).firstOrNull())
                    })
                } ?: partial
                firstMatch.complete(CatalogIdentity.merge(matches(cards)).firstOrNull())
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { firstMatch.complete(CatalogIdentity.merge(partial).firstOrNull()) }
        }
        val available = try { firstMatch.await() } finally { search.cancelAndJoin() }
            ?: return@coroutineScope anime
        evict(cinemaMatches, 48)
        cinemaMatches[cacheKey] = System.currentTimeMillis() to available
        withReleaseMetadata(available)
    }
    suspend fun cinemaCandidates(): List<Anime> = withContext(Dispatchers.IO) {
        providers.filter { it.name in setOf("WarFlix", "Coflix", "Wiflix") && isProviderEnabled(it.name) }.map { provider -> async {
            attempt(provider.name, emptyList<Anime>(), 6_000) {
                val movies = if (provider.name == "WarFlix") com.streamflixreborn.streamflix.providers.WarFlixProvider.cinemaMovies() else provider.getMovies(1)
                movies.map { movie(it, provider.name).copy(aliases = (provider as? com.streamflixreborn.streamflix.providers.MediaAliasesProvider)?.aliases(it.id).orEmpty()) }
            }
        } }.awaitAll().flatten()
    }

    private val DIRECTORY_SAVED = "directory_entries"

    suspend fun refreshDirectory(force: Boolean = true): List<DirectorySource> = directoryLock.withLock {
        if (!force && System.currentTimeMillis() - directoryCheckedAt < 5 * 60_000L) return@withLock directoryEntries
        directoryResults.clear()
        val entries = try {
            SourceDirectory.loadFrench().also {
                directoryResults["OùStreamer"] = SourceDirectory.lastReport
                if (it.isNotEmpty()) preferences.edit().putString(DIRECTORY_SAVED, SourceDirectory.encode(it)).apply()
            }
        }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            directoryResults["OùStreamer"] = (e.message?.takeIf { "réserve" in it } ?: "Annuaire indisponible") +
                " · dernières adresses conservées, redirections et annuaires de secours utilisés"
            // Last directory received (this session, then the one kept on the device), then the release's snapshot.
            SourceDirectory.fallbackEntries(directoryEntries.filter { it.origin == "OùStreamer" }
                .ifEmpty { SourceDirectory.decode(preferences.getString(DIRECTORY_SAVED, null)) })
        }
        val backupEntries = java.util.Collections.synchronizedList(mutableListOf<DirectorySource>())
        val aliases = mapOf("Wiflix" to "wiflix", "MyFluneo" to "fluneo",
            "FrenchStream" to "french-stream.one", "FrenchManga" to "french-stream-manga", "AnimeOVF" to "animeo",
            "Papadustream" to "papadustream", "Anime-Sama" to "anime-sama", "Animes-Sama" to "animes-sama",
            "AnimeSite" to "animesite", "Vostfree" to "vostfree", "Anime-Ultime" to "animeultime", "FRAnime" to "franime", "Voiranime" to "voiranime", "VoirDrama" to "voir-drama", "VostAnime" to "vostanime", "Animoflix" to "animoflix", "StreamFlix" to "streamflix", "Purstream" to "purstream",
            "Coflix" to "coflix", "Movix" to "movix", "Kidraz" to "kidraz", "AnimeKO" to "animeko")
        val historicalBases = mapOf("AnimeKO" to listOf("https://animeko.ws/"),
            "Wiflix" to listOf("https://flemmix.rip/", "https://flemmix.team/", "https://flemmix.style/"))
        val sources = providers.map { it.name to it.baseUrl } + defaultExternalSources.map { it.name to it.url }
        coroutineScope { sources.distinctBy { it.first.lowercase() }.map { (name, previous) -> async {
            addressChecks.withPermit {
                val completed = withTimeoutOrNull(90_000) {
                    val primary = selectDirectoryEntry(entries, aliases, name)
                    val provider = providers.firstOrNull { it.name == name }
                    if (!force && provider != null && UserPreferences.getProviderCache(provider, UserPreferences.PROVIDER_AUTOUPDATE) == "false")
                        return@withTimeoutOrNull
                    // An address the user typed stays: the directories only suggest.
                    com.streamflixreborn.streamflix.utils.SourceAddresses.custom(name)?.let { mine ->
                        directoryResults[name] = "Adresse personnalisée conservée · $mine"
                        return@withTimeoutOrNull
                    }
                    var issue = primary?.takeIf { it.status !in setOf("active", "redirected") }
                        ?.let { "${reportedDirectoryStatus(it.status)} (OùStreamer)" }
                    // A guessed address that asks for a human check proves nothing: it is never offered.
                    suspend fun validate(entry: DirectorySource, guessed: Boolean = false): String? {
                        if (entry.status !in setOf("active", "redirected", "candidate")) return null
                        val compatibleAddress = if (name == "Anime-Ultime" && URL(entry.url).host.endsWith("anime-ultime.net"))
                            "https://v5.anime-ultime.net/" else entry.url
                        val candidate = if (provider != null && name != "Kidraz") URL(compatibleAddress).let { target ->
                            val path = URL(previous).path.takeUnless { it.isBlank() || it == "/" }
                                ?: (provider as? ProviderConfigUrl)?.defaultBaseUrl?.let { URL(it).path } ?: "/"
                            "${target.protocol}://${target.authority}${path.ifBlank { "/" }}"
                        } else compatibleAddress
                        return try {
                            withTimeout(if (name in setOf("Wiflix", "Coflix")) 25_000 else 10_000) {
                                com.streamflixreborn.streamflix.providers.SourceAddressValidation.resolve(name, candidate)
                            }
                        } catch (e: com.streamflixreborn.streamflix.providers.SourceValidationRequired) {
                            if (guessed) return null
                            com.streamflixreborn.streamflix.utils.SourceAddresses.rememberPending(name, e.address)
                            issue = "Validation du site requise · ouvrez « Ouvrir le site »"
                            null
                        } catch (e: TimeoutCancellationException) {
                            currentCoroutineContext().ensureActive(); issue = "Vérification trop lente · adresse précédente conservée"; null
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { issue = "Adresse proposée non vérifiable · adresse précédente conservée"; null }
                    }
                    var selectedEntry = primary
                    var replacement = primary?.let { validate(it) }
                    if (replacement == null) {
                        // Most sites send their old domain to the new one: follow the current address first.
                        val reported = issue
                        val current = com.streamflixreborn.streamflix.utils.SourceAddresses.rewrite(previous)
                        val probe = DirectorySource(name, "", current, "candidate", origin = "Redirection du site")
                        val followed = validate(probe)
                        if (followed != null) { replacement = followed; selectedEntry = probe } else issue = reported
                    }
                    if (replacement == null) {
                        // Numbered domains ("fs27" → "fs28"): a missing name fails at DNS in milliseconds.
                        val current = com.streamflixreborn.streamflix.utils.SourceAddresses.rewrite(previous)
                        val reported = issue
                        for (guess in SourceDirectory.rotationGuesses(current)) {
                            val validated = validate(DirectorySource(name, "", guess, "candidate", origin = "Adresse suivante devinée"), guessed = true) ?: continue
                            replacement = validated; selectedEntry = DirectorySource(name, "", guess, "candidate", origin = "Adresse suivante devinée"); break
                        }
                        if (replacement == null) issue = reported
                    }
                    if (replacement == null) {
                        val backups = try { SourceDirectory.fallback(name) }
                        catch (e: CancellationException) { throw e }
                        catch (_: Exception) {
                            directoryResults["Secours $name"] = "Annuaire de secours indisponible · aucune panne du site déduite"
                            emptyList()
                        }
                        backupEntries.addAll(backups)
                        for (backup in backups) {
                            val validated = validate(backup) ?: continue
                            replacement = validated; selectedEntry = backup; break
                        }
                    }
                    if (replacement == null) {
                        val wiki = try { SourceDirectory.wiki(name) }
                        catch (e: CancellationException) { throw e }
                        catch (_: Exception) {
                            directoryResults["Wiki FMHY"] = "Annuaire de secours indisponible · aucune panne du site déduite"
                            emptyList()
                        }
                        backupEntries.addAll(wiki)
                        for (record in wiki) {
                            val validated = validate(record) ?: continue
                            replacement = validated; selectedEntry = record; break
                        }
                    }
                    if (replacement == null) {
                        // Last resort: the addresses this site used before on this device (some come back).
                        val reported = issue
                        val current = com.streamflixreborn.streamflix.utils.SourceAddresses.rewrite(previous).trimEnd('/')
                        for (old in com.streamflixreborn.streamflix.utils.SourceAddresses.knownOrigins(name).filter { it.trimEnd('/') != current }.sorted().take(4)) {
                            val record = DirectorySource(name, "", "$old/", "candidate", origin = "Ancienne adresse du site")
                            val validated = validate(record, guessed = true) ?: continue
                            replacement = validated; selectedEntry = record; break
                        }
                        if (replacement == null) issue = reported
                    }
                    val address = replacement
                    if (address == null) {
                        if (issue != null) addressWarnings[name] = issue!!
                        directoryResults[name] = issue ?: "Aucune nouvelle adresse validée · dernière adresse conservée"
                        return@withTimeoutOrNull
                    }
                    addressWarnings.remove(name)
                    historicalBases[name].orEmpty().forEach { com.streamflixreborn.streamflix.utils.SourceAddresses.update(name, it, address) }
                    val changed = com.streamflixreborn.streamflix.utils.SourceAddresses.update(name, previous, address)
                    provider?.let { UserPreferences.setProviderCache(it, UserPreferences.PROVIDER_URL, address) }
                    if (changed) {
                        ProviderReliability.reset(preferences, name)
                        details.entries.removeIf { it.value.provider == name }
                        (provider as? com.streamflixreborn.streamflix.providers.CatalogueCacheProvider)?.clearCatalogueCache()
                        relatedLookups.clear(); streamCache.clear(); serverCache.clear(); cinemaMatches.clear()
                    }
                    directoryResults[name] = if (changed) "Adresse mise à jour et mémorisée · ${selectedEntry?.origin} : $address"
                        else "Adresse confirmée · ${selectedEntry?.origin}"

                }
                if (completed == null) {
                    addressWarnings[name] = "Recherche d’adresse trop lente · dernière adresse conservée"
                    directoryResults[name] = "Vérification interrompue après 90 s · aucune panne du site déduite"
                }
        } } }.awaitAll() }
        directoryEntries = (entries + backupEntries.toList()).distinctBy { "${it.origin}|${it.slug}|${it.url}" }
        directoryCheckedAt = System.currentTimeMillis()
        directoryEntries
    }

    /** Extensions de torrents : collection Stremio relue chaque semaine, instances ressondées chaque jour. */
    suspend fun maintainTorrentAddons() = withContext(Dispatchers.IO) {
        if (!torrentsEnabled()) return@withContext
        val job = currentCoroutineContext()[Job]
        val fetch = { url: String ->
            // The user is back: stop here, without counting the skipped probes as failures.
            if (job?.isActive == false) throw CancellationException("Entretien interrompu")
            runCatching {
                fr.nekotv.torrent.StremioManifestParser.client.newCall(okhttp3.Request.Builder().url(url)
                    .header("User-Agent", "TvSama/1.0").build()).execute().use { if (it.isSuccessful) it.body?.string()?.take(2_000_000) else null }
            }.getOrNull()
        }
        fr.nekotv.torrent.StremioAddons.maintain(preferences, fetch)
        fr.nekotv.torrent.TrackerList.maintain(preferences, fetch)
    }

    suspend fun refreshSources() = refreshLock.withLock { withContext(Dispatchers.IO) {
        val startedAt = System.currentTimeMillis()
        rejectedShortMedia.clear()
        try { refreshDirectory(); health.remove("Annuaire") }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { health["Annuaire"] = "✕ Actualisation impossible : ${e.message.orEmpty().take(80)}" }
        details.clear(); streamCache.clear(); relatedLookups.clear(); cinemaMatches.clear()
        serverCache.clear()
        val checks = Semaphore(3)
        val providerRefreshes = providers.filter { isProviderEnabled(it.name) }.map { p -> async {
            checks.withPermit {
                health[p.name] = "Vérification…"
                if (com.streamflixreborn.streamflix.utils.SourceAddresses.pending(p.name) != null) {
                    health[p.name] = "⚠ Nouvelle adresse trouvée · touchez « Utiliser la nouvelle adresse »"
                    return@withPermit
                }
                try {
                    withTimeout(8_000) {
                        // The home page may already have fetched a fresh catalogue during directory lookup.
                        (p as? com.streamflixreborn.streamflix.providers.CatalogueCacheProvider)?.clearCatalogueCache(startedAt)
                        check(p.getHome().any { it.list.isNotEmpty() }) { "Catalogue vide" }
                    }
                    health[p.name] = "○ Catalogue accessible · aucune vidéo encore testée"
                } catch (e: TimeoutCancellationException) {
                    currentCoroutineContext().ensureActive()
                health[p.name] = "⚠ Site trop lent · réessayez plus tard"
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) {
                    val message = e.message?.take(100) ?: "Indisponible"
                    health[p.name] = sourceFailureStatus(message)
                } finally {
                    if (health[p.name] == "Vérification…") health[p.name] = "○ Test interrompu · relancez la vérification"
                }
            }
        } }
        val externalRefreshes = externalSources.filter { isProviderEnabled(it.name) }.map { source -> async {
            checks.withPermit { checkExternalSource(source) }
        } }
        (providerRefreshes + externalRefreshes).awaitAll()
        Unit
    } }

    suspend fun verifySourceMedia(name: String): Boolean = withContext(Dispatchers.IO) {
        val provider = providers.firstOrNull { it.name == name } ?: return@withContext false
        health[name] = "Vérification du média…"
        details.entries.removeIf { it.value.provider == name }
        serverCache.clear(); streamCache.clear(); cinemaMatches.clear()
        try {
            applyPendingAddress(provider.name)
            val reference = if (name in setOf("Anime-Sama", "Animes-Sama", "Vostfree", "AnimeSite", "Voiranime", "MyFluneo", "FrenchManga"))
                withTimeoutOrNull(6_000) { provider.search("Naruto").filterIsInstance<TvShow>()
                    .filter { CatalogIdentity.title(it.title) == CatalogIdentity.title("Naruto") }.take(2) }.orEmpty()
            else emptyList()
            val home = try { withTimeout(8_000) { provider.getHome().flatMap { it.list.take(2) }.take(6) } }
                catch (e: TimeoutCancellationException) { currentCoroutineContext().ensureActive(); emptyList() }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { emptyList() }
            val cards = reference + home
            if (cards.isEmpty()) {
                health[name] = "⚠ Catalogue indisponible · aucun échantillon à tester"
                return@withContext false
            }
            var failure = ""
            val deadline = android.os.SystemClock.elapsedRealtime() + 75_000
            for (card in cards) {
                val remaining = deadline - android.os.SystemClock.elapsedRealtime()
                if (remaining <= 0) break
                val sample = when (card) {
                    is Movie -> movie(card, name)
                    is TvShow -> show(card, name)
                    else -> continue
                }
                var playable = false
                try { withTimeoutOrNull(minOf(45_000, remaining)) {
                    val details = loadProviderDetails(sample)
                    val episode = details.firstEpisode() ?: return@withTimeoutOrNull
                    for (language in listOf("VF", "VOSTFR")) {
                        resolveSources(details, episode, language, refresh = true, onPartial = { sources ->
                            if (sources.any { it.provider == name && it.reachable && it.language == language }) playable = true
                        })
                        if (playable) break
                    }
                } } catch (e: CancellationException) { throw e
                } catch (e: Exception) { failure = e.message.orEmpty() }
                if (playable) {
                    if (health[name]?.startsWith("✓ Lecture") != true) health[name] = "○ Média accessible · décodage vérifié au lancement"
                    return@withContext true
                }
            }
            health[name] = if (protectedAccess(failure) || health[name]?.contains("Validation du site requise") == true) "⚠ Validation du site requise · ouvrez « Ouvrir le site »"
                else "⚠ Aucun lecteur utilisable trouvé · essayez un autre programme"
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            health[name] = "⚠ Site trop lent · réessayez plus tard"
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) {
            health[name] = sourceFailureStatus(e.message)
        } finally {
            if (health[name] == "Vérification du média…") health[name] = "○ Test interrompu · relancez la vérification"
        }
        false
    }

    private suspend fun checkExternalSource(source: ExternalSource) {
        health[source.name] = "Vérification…"
        if (com.streamflixreborn.streamflix.utils.SourceAddresses.pending(source.name) != null) {
            health[source.name] = "⚠ Nouvelle adresse trouvée · touchez « Utiliser la nouvelle adresse »"
            return
        }
        try {
            withTimeout(12_000) {
                val connection = (URL(source.url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 2_000
                    readTimeout = 3_000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "TvSama/1.0 AndroidTV")
                }
                try {
                    check(connection.responseCode in 200..399) { "HTTP ${connection.responseCode}" }
                } finally { connection.disconnect() }
            }
            health[source.name] = if (source.name == "Vidrift") "○ Site officiel accessible · lecture vérifiée au lancement" else "○ Site web uniquement · pas de lecteur intégré"
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            health[source.name] = "⚠ Site trop lent · réessayez plus tard"
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) {
            val message = e.message?.take(100) ?: "Site indisponible"
            health[source.name] = sourceFailureStatus(message)
        } finally {
            if (health[source.name] == "Vérification…") health[source.name] = "○ Test interrompu · relancez la vérification"
        }
    }

    fun rememberSources(anime: Anime, episode: Episode?, language: String, sources: List<VideoSource>) {
        val selected = episode ?: anime.firstEpisode() ?: return
        val key = sourceCacheKey(anime, selected, language)
        if (sources.isNotEmpty()) {
            evict(streamCache, 128)
            streamCache[key] = System.currentTimeMillis() to sources
        }
        sources.filter { it.reachable }.forEach { if (health[it.provider]?.startsWith("✓") != true) health[it.provider] = "○ Vidéo trouvée · lecture vérifiée au lancement" }
    }

    private suspend fun serversFor(provider: Provider, media: Anime, episode: Episode, type: Video.Type, refresh: Boolean = false): List<Video.Server> {
        val key = "${provider.name}|${canonicalCacheKey(media)}|${episode.id}"
        if (!refresh) serverCache[key]?.takeIf { System.currentTimeMillis() - it.first < 60_000 }?.let { return it.second }
        // The film's page, or the episode's own page: a show page could hold another episode's players.
        val page = if (media.tag == "Film") media.id else episode.id.takeIf { it != media.id }
        val generic = provider is TvSamaAnimeProvider && page != null
        suspend fun scanned(): List<Video.Server> = if (!generic) emptyList() else try {
            (provider as TvSamaAnimeProvider).scanServers(page!!).also {
                if (it.isNotEmpty()) Log.d("TvSama", "Src ${provider.name}: lecture de secours, ${it.size} lecteurs reconnus")
            }
        } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
        val published = try {
            provider.getServers(if (media.tag == "Film") media.id else episode.id, type)
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            // A layout the adapter no longer reads: its players may still be on the page. A network
            // failure or a security check is not a layout change and stays reported as it is.
            if (!generic || e is java.io.IOException || e.message.orEmpty().contains("validation", true)) throw e
            scanned().ifEmpty { throw e }
        }
        return published.ifEmpty { scanned() }.also { servers ->
            if (servers.isNotEmpty()) {
                evict(serverCache, 64)
                serverCache[key] = System.currentTimeMillis() to servers
            }
        }
    }

    suspend fun prefetchServers(anime: Anime, episode: Episode?) = withContext(Dispatchers.IO) {
        val selected = episode ?: anime.firstEpisode() ?: return@withContext
        interleaveReferences(anime.references.ifEmpty { listOf(MediaReference(anime.provider, anime.id, anime.tag)) })
            .distinctBy { it.provider }.take(2).forEach { ref ->
                if (!isProviderEnabled(ref.provider)) return@forEach
                try { withTimeout(5_000) {
                    val provider = owner(ref.provider)
                    val media = loadProviderDetails(anime.copy(id = ref.id, provider = ref.provider, tag = ref.tag, references = listOf(ref)))
                    val candidate = media.episodes.firstOrNull { it.seasonNumber == selected.seasonNumber && it.number == selected.number }
                        ?: return@withTimeout
                    val type = if (media.tag == "Film") Video.Type.Movie(media.id, media.title, media.year?.toString().orEmpty(), media.poster, media.imdbId)
                        else Video.Type.Episode(candidate.id, candidate.number, candidate.title, candidate.poster, candidate.description,
                            Video.Type.Episode.TvShow(media.id, media.title, media.poster, media.banner, media.year?.toString(), media.imdbId),
                            Video.Type.Episode.Season(candidate.seasonNumber, "Saison ${candidate.seasonNumber}"))
                    serversFor(provider, media, candidate, type)
                } } catch (e: TimeoutCancellationException) { currentCoroutineContext().ensureActive() }
                catch (e: CancellationException) { throw e } catch (_: Exception) { }
            }
    }

    /** Anime-Sama catalogue matches per title, kept for the session. */
    private val animeSamaRefs = ConcurrentHashMap<String, List<MediaReference>>()

    suspend fun resolveSources(anime: Anime, episode: Episode? = null, language: String = "VF", refresh: Boolean = false,
        onPartial: (suspend (List<VideoSource>) -> Unit)? = null,
        limitedToReferences: Boolean = false): List<VideoSource> = withContext(Dispatchers.IO) {
        crashLog("ResolveSources", "Début résolution pour ${anime.title} (tag=${anime.tag}, episodes=${anime.episodes.size}, imdbId=${anime.imdbId ?: "null"}, tmdbId=${anime.tmdbId ?: "null"})", null)
        Log.d("TvSama", "ResolveSources DÉBUT ${anime.title} tag=${anime.tag} episodes=${anime.episodes.size} imdbId=${anime.imdbId ?: "null"} tmdbId=${anime.tmdbId ?: "null"}")
        // A catalogue card may have no episodes yet. Resolve its references anyway:
        // Torrentio publishes early while web providers load their own details.
        val selected = episode ?: anime.firstEpisode()
            ?: Episode("Épisode 1", "", emptyList(), "s1e1", 1, 1, "", "UNKNOWN")
        val cacheKey = sourceCacheKey(anime, selected, language)
        if (!refresh) streamCache[cacheKey]?.takeIf { it.second.isNotEmpty() && System.currentTimeMillis() - it.first < 120_000 }
            ?.let { return@withContext rankSources(it.second, language) }
        // The film's own length (TMDb): sources measured shorter are copies filmed in a cinema.
        val fullLength = java.util.concurrent.atomic.AtomicLong(filmLengthMs(FilmFacts.complete(anime)))
        // A release card (TMDb, AlloCiné) already has its TMDb id but neither length nor release dates.
        val needsFilmFacts = anime.tag == "Film" && anime.runtimeMinutes == null && anime.homeRelease == null &&
            FilmFacts.complete(anime).let { it.runtimeMinutes == null && it.homeRelease == null }
        val metadataJob = async {
            if (!limitedToReferences && (anime.tmdbId == null || needsFilmFacts) && anime.tag in listOf("Film", "Série") && !anime.isLiveContent()) {
                try { withTimeoutOrNull(4_000) { enrichWithTmdb(anime) } ?: anime }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { anime }
            } else anime
        }.also { job -> launch {
            val enriched = job.await()
            FilmFacts.remember(enriched)
            filmLengthMs(enriched).takeIf { it > 0 && it != fullLength.get() }?.let { fullLength.set(it) }
        } }
        val subtitlesOn = preferences.getBoolean("subtitles", true)
        val subtitleMutex = Mutex()
        var subtitleResult: List<VideoSubtitle>? = null
        suspend fun frenchSubtitleOptions(): List<VideoSubtitle> {
            if (language != "VOSTFR" || !subtitlesOn) return emptyList()
            return subtitleMutex.withLock {
                subtitleResult?.let { return@withLock it }
                val metadata = metadataJob.await()
                val (subtitleId, subtitleSeason) = SeparateSeasons.release(metadata.imdbId, selected.seasonNumber)
                val found = withTimeoutOrNull(10_000) {
                    fr.nekotv.torrent.OpenSubtitlesService(StreamFlixApp.instance).findFrenchSubtitleOptions(
                        subtitleId, anime.title,
                        if (anime.tag == "Série") subtitleSeason else null,
                        if (anime.tag == "Série") selected.number else null)
                }.orEmpty()
                subtitleResult = found
                found
            }
        }
        val animation = anime.tag == "Série" && (anime.genres.any { it.contains("animation", true) } ||
            (anime.references + MediaReference(anime.provider, anime.id, anime.tag)).any { it.provider.contains("anime", true) })
        val aniListLookup = if (!limitedToReferences && animation && isProviderEnabled("Vidrift") && language in listOf("VF", "VOSTFR"))
            async { findAniListTitle(anime) } else null
        // A special from the official list: sites number their specials their own way, so their
        // series pages never serve it by number (it could be another special). Torrents use the
        // list's numbering; the film the sites publish it as serves it too.
        val canonSpecial = anime.tag == "Série" && selected.seasonNumber == 0 && SeriesCanon.parts(selected.id) != null
        val known = if (canonSpecial) emptyList() else anime.references.ifEmpty { listOf(MediaReference(anime.provider, anime.id, anime.tag)) }
        // Old favourites and provider-specific cards also need newly added language sources.
        val partialLock = Mutex()
        val callbackLock = Mutex()
        val available = mutableListOf<VideoSource>()
        // Several catalogue references can lead to the same player for one selected
        // episode. Extract that player once per resolution, even when refs run in parallel.
        val attemptedPlayers = ConcurrentHashMap.newKeySet<String>()
        var lastPublished = emptyList<VideoSource>()
        fun rankedAvailable() = rankSources(available
            .filter { it.language == language }
            .map { source -> fullLength.get().let { length -> if (length > 0 && source.fullLengthMs != length) source.copy(fullLengthMs = length) else source } }
            .distinctBy { listOf(it.provider, it.url, it.fileIndex, it.language) }, language)
        suspend fun notifySources() {
            if (onPartial != null) callbackLock.withLock {
                val snapshot = partialLock.withLock { rankedAvailable() }
                if (snapshot != lastPublished) {
                    lastPublished = snapshot
                    onPartial.invoke(snapshot)
                }
            }
        }
        suspend fun publish(found: List<VideoSource>) {
            if (found.isEmpty()) return
            partialLock.withLock { available += found }
            notifySources()
        }
        // Speed: Torrentio and Vidrift run from the start instead of after every web provider,
        // and slow reference discovery no longer delays the providers already known.
        val torrentJob = if (!limitedToReferences) async {
            safeAttempt(emptyList<VideoSource>()) {
                val torrentAnime = if (!anime.imdbId.isNullOrBlank() || anime.tmdbId != null) anime else metadataJob.await()
                resolveTorrents(torrentAnime, selected, language, subtitlesOn, ::frenchSubtitleOptions, ::publish)
            }.also { publish(it) }
        } else null
        val vidJob = if (!limitedToReferences) async {
            safeAttempt(emptyList<VideoSource>()) {
                val enrichedAnime = metadataJob.await()
                val animeNative = if (aniListLookup != null) {
                    try { withTimeout(6_000) { aniListLookup.await() }?.let { resolveVidriftNativeSources(anime, selected, language, it) }.orEmpty() }
                    catch (error: TimeoutCancellationException) { currentCoroutineContext().ensureActive(); emptyList() }
                } else emptyList()
                if (!isProviderEnabled("Vidrift")) emptyList() else {
                    // Only a Vidrift track whose API really resolves (HLS, audio, subtitles) is listed.
                    val candidates = resolveVidriftNativeSources(enrichedAnime, selected, language) + animeNative
                    coroutineScope { candidates.map { candidate -> async { withTimeoutOrNull(10_000) { resolveVidriftStream(candidate) } } }.awaitAll().filterNotNull() }
                        .also { found ->
                            // Its API answers 403 to the app today: say so in Sources rather than "intégré".
                            if (candidates.isNotEmpty() && found.isEmpty() && health["Vidrift"]?.startsWith("✓") != true)
                                health["Vidrift"] = "⚠ Le site refuse la lecture intégrée pour le moment"
                            else if (found.isNotEmpty()) health["Vidrift"] = "✓ Lecture native confirmée"
                        }
                }
            }.also { publish(it) }
        } else null
        // An episode a site also publishes as a film (a special, or an episode shown in cinemas).
        val specialFilm = if (anime.tag == "Série") (SeriesCanon.parts(selected.id)?.first ?: CatalogIdentity.imdbId(anime.imdbId))?.let { imdb ->
            SeriesSpecials.film(StreamFlixApp.instance, imdb, selected.seasonNumber, selected.number) } else null
        val specialJob = specialFilm?.let { film -> async {
            safeAttempt(emptyList<VideoSource>()) {
                resolveSources(film, null, language, refresh, onPartial = { found -> publish(found) })
            }.also { publish(it) }
        } }
        val extraRefs = async {
        if (limitedToReferences || canonSpecial) return@async emptyList<MediaReference>()
        val enrichedAnime = metadataJob.await()
        val discovered = if (animation && language in listOf("VF", "VOSTFR") &&
            known.none { it.provider == "Animes-Sama" } && isProviderEnabled("Animes-Sama")) {
            // Found once, reused for every episode and season: the site is often slow behind its
            // anti-bot check, and a timed-out search used to leave a whole season without source.
            val titleKey = CatalogIdentity.title(anime.title)
            animeSamaRefs[titleKey] ?: run {
                var found = emptyList<MediaReference>()
                for (budget in listOf(9_000L, 14_000L)) {
                    found = attempt("Animes-Sama", emptyList<MediaReference>(), budget) {
                        com.streamflixreborn.streamflix.providers.AnimesSamaProvider.search(anime.title).filterIsInstance<TvShow>()
                            .filter { titleMatchesAliases(anime, it.title) }
                            .map { MediaReference("Animes-Sama", it.id, "Série", CatalogIdentity.seasonNumber(it.title, anime.title)) }
                    }
                    if (found.isNotEmpty()) break
                }
                found.also { if (it.isNotEmpty()) animeSamaRefs[titleKey] = it }
            }
        } else emptyList()
        val fallback = if (enrichedAnime.tag in listOf("Film", "Série") && !enrichedAnime.isLiveContent())
            fallbackReferences(enrichedAnime, known + discovered, selected.seasonNumber) else emptyList()
        (discovered + fallback).filter { it !in known }
        }
        val refs = interleaveReferences(known).filter { anime.tag != "Série" || (referenceMatchesSeason(it, anime.title, selected.seasonNumber) &&
            SeparateSeasons.allows(anime, selected.seasonNumber, it)) }
        Log.d("TvSama", "ResolveSources refs=${refs.joinToString { it.provider + (if (isProviderEnabled(it.provider)) "" else "(off)") }}")
        // A native provider failure (WebView renderer Error, OOM-adjacent) must not abort
        // the whole resolution before the torrent fallback runs: degrade to no web source.
        try {
            withTimeoutOrNull(45_000L) {
                val resolveRef: suspend (MediaReference) -> List<VideoSource> = { ref ->
            attempt(ref.provider, emptyList<VideoSource>(), 35_000) {
                val p = owner(ref.provider)
                val matching = detailRequests.withAbandonablePermit {
                    loadProviderDetails(anime.copy(id = ref.id, provider = ref.provider,
                        tag = ref.tag, episodes = emptyList(), references = listOf(ref)))
                }
                if (anime.tag == "Série" && !referenceMatchesSeason(MediaReference(ref.provider, matching.title, ref.tag), anime.title, selected.seasonNumber)) {
                    Log.d("TvSama", "Src ${ref.provider}: saison publiée ${matching.title} différente de S${selected.seasonNumber}")
                    return@attempt emptyList()
                }
                if (!editionMatches(anime, matching)) { Log.d("TvSama", "Src ${ref.provider}: édition rejetée (${matching.title} ${matching.year})"); return@attempt emptyList() }
                val candidates = episodeCandidates(matching.episodes, selected, language)
                if (candidates.isEmpty()) { Log.d("TvSama", "Src ${ref.provider}: aucun épisode S${selected.seasonNumber}E${selected.number} en $language (${matching.episodes.size} chargés ; exemple=${matching.episodes.take(3).joinToString { "S${it.seasonNumber}E${it.number}:${it.language}" }})"); return@attempt emptyList() }
                val collected = mutableListOf<VideoSource>()
                for (ep in candidates) {
                val type: Video.Type = if (matching.tag == "Film") Video.Type.Movie(matching.id, matching.title, matching.year?.toString().orEmpty(), matching.poster, matching.imdbId)
                    else Video.Type.Episode(ep.id, ep.number, ep.title, ep.poster, ep.description,
                        Video.Type.Episode.TvShow(matching.id, matching.title, matching.poster, matching.banner, matching.year?.toString(), matching.imdbId),
                        Video.Type.Episode.Season(ep.seasonNumber, "Saison ${ep.seasonNumber}"))
                val servers = requests.withAbandonablePermit { serversFor(p, matching, ep, type, refresh) }
                    .sortedByDescending { server -> languageHint(server.name) == language }
                Log.d("TvSama", "Src ${ref.provider}: ${servers.size} serveurs ${servers.joinToString { it.name }.take(200)}")

                // A published player is only a capture input. It is never exposed as a
                // playable source: the list may contain native HLS/DASH/MP4 only.
                val providerExtractors = Semaphore(if (refs.count { isProviderEnabled(it.provider) } == 1) 4
                    else if (LowResourceDevice.isLowResource(StreamFlixApp.instance)) 1 else 2)
                val extracted = coroutineScope { servers.map { server -> async {
                        try {
                            withTimeout(35_000) {
                                val label = "${server.name} ${ep.language.takeUnless { it == "UNKNOWN" }.orEmpty()}"
                                // French anime sites label hardsubbed players "VO": that is VOSTFR, never another language.
                                val frenchAnimeSite = p is TvSamaAnimeProvider || p.name in FRENCH_ANIME_PROVIDERS
                                val serverLanguage = languageHint(server.name).let { if (it == "VO" && frenchAnimeSite) "VOSTFR" else it }
                                if (serverLanguage != null && serverLanguage != language &&
                                    !(serverLanguage == "VO" && language == "VOSTFR" && subtitlesOn)) return@withTimeout null
                                if (!attemptedPlayers.add("${p.name}|${server.src}|${serverLanguage.orEmpty()}"))
                                    return@withTimeout null
                                val video = providerExtractors.withPermit { extractors.withPermit {
                                    withContext(com.streamflixreborn.streamflix.utils.ExtractionProvider(p)) {
                                        // Coflix resolves its API and then the original host, each with its own HTTP budget.
                                        withTimeout(if (p.name == "Coflix") 24_000 else 12_000) { p.getVideo(server) }
                                    }
                                } }
                                val rawLang = (serverLanguage ?: detectLanguage(label, video, p)).let { known ->
                                    if (known != "UNKNOWN") known else languageHint(runCatching { java.net.URI(matching.id.substringBefore('#')).path.orEmpty().substringAfterLast('/') }.getOrDefault("")) ?: "UNKNOWN"
                                }
                                val publishedLabel = "${ep.title} ${matching.id} ${server.name}"
                                val explicitVo = declaresOriginalVersion(publishedLabel, matching.originalLanguage ?: anime.originalLanguage)
                                val frenchNativeSubtitles = video.subtitles.filter { french(it.label) }.map {
                                    VideoSubtitle(it.file, "fr", it.label,
                                        if (it.file.substringBefore('?').endsWith(".srt")) "application/x-subrip" else "text/vtt")
                                }
                                // Keep extractor permits available while OpenSubtitles responds.
                                val sidecar = if (language == "VOSTFR" && subtitlesOn && explicitVo && frenchNativeSubtitles.isEmpty())
                                    frenchSubtitleOptions() else emptyList()
                                val originalVoWithFrenchSubs = language == "VOSTFR" && explicitVo &&
                                    (frenchNativeSubtitles.isNotEmpty() || sidecar.isNotEmpty())
                                val lang = if (originalVoWithFrenchSubs) "VOSTFR" else if (rawLang != "UNKNOWN") rawLang else sourceLanguageFallback(
                                    publishedLabel, p.name, p.language, language)
                                if (!acceptsMediaLanguage(language, lang)) { Log.d("TvSama", "Src ${p.name}/${server.name}: langue $lang refusée"); return@withTimeout null }
                                if (!video.source.startsWith("http")) { Log.d("TvSama", "Src ${p.name}/${server.name}: URL non http ${video.source.take(60)}"); return@withTimeout null }
                                val raw = VideoSource(server.name.ifBlank { p.name }, video.source, lang, declaredQuality(server.name), p.name,
                                    video.headers.orEmpty(), (frenchNativeSubtitles + sidecar).distinctBy { it.url }, video.type,
                                    serverId = server.id, originalLanguage = matching.originalLanguage ?: anime.originalLanguage)
                                // Movix relays Anime-Sama players ("Anime …"): hardsubbed like the site itself.
                                val isFrenchAnimeProvider = frenchAnimeSite || p.name == "Movix" && server.name.startsWith("Anime ")
                                val hls = raw.mimeType?.contains("mpegurl", true) == true ||
                                    raw.url.substringBefore('?').endsWith(".m3u8", true)
                                if (lang == "VOSTFR" && raw.subtitles.isEmpty() && !(hls && hlsDeclaresFrenchSubtitles(raw)) && !isFrenchAnimeProvider)
                                    return@withTimeout null
                                providerExtractors.withPermit { extractors.withPermit {
                                    probe(raw, matching.isLiveContent())
                                } }.takeIf { it.reachable }?.also { usable ->
                                    partialLock.withLock { available += usable }
                                    if (health[p.name]?.startsWith("✓") != true) health[p.name] = "○ Vidéo trouvée · lecture vérifiée au lancement"
                                    notifySources()
                                } ?: run { Log.d("TvSama", "Src ${p.name}/${server.name}: flux rejeté par la validation ${raw.url.take(100)}"); null }
                            }
                        } catch (e: TimeoutCancellationException) { Log.d("TvSama", "Src ${p.name}/${server.name}: délai dépassé"); currentCoroutineContext().ensureActive(); null }
                        catch (e: CancellationException) { throw e }
                        catch (e: Exception) {
                            Log.d("TvSama", "Src ${p.name}/${server.name}: échec ${e.javaClass.simpleName} ${e.message?.take(120)}")
                            if (protectedAccess(e.message) && health[p.name]?.startsWith("✓") != true)
                                health[p.name] = "⚠ Validation du site requise · ouvrez « Ouvrir le site »"
                            null
                        }
                } }.awaitAll().filterNotNull() }
                collected += extracted
                Log.d("TvSama", "Src ${ref.provider}: ${extracted.size} source(s) natives")

                if (extracted.isEmpty()) {
                    // A published player is used only as a hidden capture input. If no native
                    // media request is captured, the provider contributes no source.
                    val activity = com.streamflixreborn.streamflix.utils.SourceWebSession.currentActivity()
                    if (activity != null) for (server in servers.filter { it.src.startsWith("https://") && !it.src.contains("/api/") }.take(2)) {
                        // Only attempt a page whose language is explicitly published. The
                        // episode's language alone does not guarantee the embedded audio.
                        val lang = languageHint(server.name) ?: continue
                        if (!acceptsMediaLanguage(language, lang)) continue
                        try {
                            val candidate = withTimeout(8_000) { resolveLiveWebPlayer(activity, server.src, p.baseUrl) }
                                .copy(name = server.name, provider = p.name, language = lang, serverId = server.id)
                            val validated = probe(candidate, matching.isLiveContent()).takeIf { it.reachable } ?: continue
                            partialLock.withLock { available += validated }
                            if (health[p.name]?.startsWith("✓") != true) health[p.name] = "○ Vidéo trouvée · lecture vérifiée au lancement"
                            notifySources()
                            collected += validated
                            break
                        } catch (e: TimeoutCancellationException) { currentCoroutineContext().ensureActive() }
                        catch (e: CancellationException) { throw e }
                        catch (_: Exception) { }
                    }
                }
                }
                collected
            }
        }
                val first = refs.filter { isProviderEnabled(it.provider) }.map { ref -> async { resolveRef(ref) } }
                val more = extraRefs.await().filter { isProviderEnabled(it.provider) && (anime.tag != "Série" ||
                    (referenceMatchesSeason(it, anime.title, selected.seasonNumber) && SeparateSeasons.allows(anime, selected.seasonNumber, it))) }.map { ref -> async { resolveRef(ref) } }
                (first + more).awaitAll().flatten()
            }
        } catch (e: CancellationException) { throw e
        } catch (_: Exception) {
            // Keep the sources already published by the other providers.
        } catch (_: LinkageError) {
            // A missing native extractor must not discard the other providers.
        }
        vidJob?.await()
        torrentJob?.await()
        specialJob?.await()
        // ------------------------------------------------

        // Never relabel an unconfirmed reader: a VO page hidden behind a VF label is exactly
        // what makes the wrong audio start. Only explicitly matching languages survive.
        val verified = rankedAvailable()
        // A torrent candidate already gives the user a playable path. Repeating every
        // web provider just because the torrent is not HTTP-probed stalls the fiche.
        if (verified.isEmpty() && !refresh && !limitedToReferences) {
            val previousAddresses = refs.associate { it.provider to sourceUrl(it.provider) }
            try { withTimeout(8_000) { refreshDirectory(force = false) } }
            catch (e: TimeoutCancellationException) { currentCoroutineContext().ensureActive() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { }
            if (previousAddresses.any { (name, address) -> sourceUrl(name) != address })
                return@withContext resolveSources(anime, selected, language, refresh = true, onPartial = onPartial)
        }
        // A transient provider outage must not turn a failed search into a two-minute
        // negative cache entry. The next attempt should be allowed to query again.
        if (verified.isNotEmpty()) {
            evict(streamCache, 128)
            streamCache[cacheKey] = System.currentTimeMillis() to verified
        }
        else streamCache.remove(cacheKey)
        verified
    }
    /**
     * Query the missing French providers and retain matches even if another provider times out.
     */
    private suspend fun fallbackReferences(anime: Anime, known: List<MediaReference>, seasonNumber: Int): List<MediaReference> = coroutineScope {
        val present = known.map { it.provider }.toSet()
        val wanted = FRENCH_FALLBACK_PROVIDERS.filter { it !in present && isProviderEnabled(it) }
            .mapNotNull { name -> providers.firstOrNull { it.name == name } }
            .filter { if (anime.tag == "Film") Provider.supportsMovies(it) else Provider.supportsTvShows(it) }
        val query = if (anime.tag == "Série") CatalogIdentity.numberedBase(anime.title) else anime.title
        val queries = (listOfNotNull(anime.localizedTitles["fr"]) +
            TitleAliases.exactVariants(query).drop(1).take(1) + query)
            .filter(String::isNotBlank).distinctBy { it.trim().lowercase() }
        val searched = java.util.concurrent.ConcurrentLinkedQueue<MediaReference>()
        withTimeoutOrNull(6_000) {
            wanted.map { provider -> launch {
                attempt(provider.name, Unit, 6_000) {
                    for (title in queries) {
                        val cards = requests.withAbandonablePermit { provider.search(title, 1) }.mapNotNull { item -> when (item) {
                            is Movie -> movie(item, provider.name)
                            is TvShow -> show(item, provider.name)
                            else -> null
                        } }.filter { it.tag == anime.tag }
                        val match = relatedCatalogueMatches(anime, cards).firstOrNull {
                            anime.tag != "Série" || (referenceMatchesSeason(MediaReference(provider.name, it.id, it.tag), anime.title, seasonNumber) &&
                                referenceMatchesSeason(MediaReference(provider.name, it.title, it.tag), anime.title, seasonNumber))
                        } ?: continue
                        searched.add(MediaReference(provider.name, match.id, match.tag,
                            match.references.firstOrNull { it.provider == provider.name && it.id == match.id }?.seasonHint
                                ?: CatalogIdentity.seasonNumber(match.title, anime.title)))
                        break
                    }
                }
            } }.joinAll()
        }
        val discoveredId = searched.mapNotNull { tmdbId(it.provider, it.id) }.distinct().singleOrNull()
        val tmdb = (anime.tmdbId ?: discoveredId)?.takeIf { it > 0 }
        val tmdbKeyed = tmdb?.takeIf { "Frembed" !in present && isProviderEnabled("Frembed") }
            ?.let { listOf(MediaReference("Frembed", it.toString(), anime.tag)) }.orEmpty() +
            // StreamFlix is keyed by TMDb id too: a film needs no title search there.
            tmdb?.takeIf { anime.tag == "Film" && "StreamFlix" !in present && isProviderEnabled("StreamFlix") }
                ?.let { listOf(MediaReference("StreamFlix", com.streamflixreborn.streamflix.providers.StreamFlixSiteProvider.movieId(it), "Film")) }.orEmpty()
        (tmdbKeyed + searched).also { if (it.isNotEmpty()) Log.d("TvSama", "ResolveSources repli +${it.joinToString { r -> r.provider }}") }
    }

    suspend fun getStreamsForEpisode(anime: Anime, episode: Episode, language: String = "VF") = resolveSources(anime, episode, language)
    suspend fun getStreamsForAnime(anime: Anime) = resolveSources(anime)
    suspend fun getAllStreamsForAnime(anime: Anime) = resolveSources(anime)

    /**
     * Résout les sources torrent Torrentio, indépendamment des providers de streaming.
     * Cette fonction est appelée même quand aucun épisode n'a pu être chargé (tous les
     * sites externes en panne), afin que les torrents restent une source de secours fiable.
     * Applique la règle métier VF : si l'utilisateur demande la VF et qu'aucun torrent VF
     * n'existe, aucun torrent n'est retourné.
     */
    /** Retourne true si les sources torrent sont activées dans les préférences. */
    private fun torrentsEnabled(): Boolean =
        preferences.getBoolean("torrents_enabled", true)

    private suspend fun resolveTorrents(anime: Anime, episode: Episode?, language: String, subtitlesOn: Boolean,
        frenchSubtitles: suspend () -> List<VideoSubtitle>, onPartial: suspend (List<VideoSource>) -> Unit): List<VideoSource> {
        if (!torrentsEnabled()) {
            crashLog("Torrentio", "Sources torrent désactivées par l'utilisateur", null)
            return emptyList()
        }
        crashLog("Torrentio", "Résolution Torrentio pour ${anime.title} (langue=$language, imdbId=${anime.imdbId ?: "null"}, tmdbId=${anime.tmdbId ?: "null"})", null)
        Log.d("TvSama", "Torrentio DÉBUT ${anime.title} langue=$language imdbId=${anime.imdbId ?: "null"} tmdbId=${anime.tmdbId ?: "null"}")
        val candidates = runCatching {
            fr.nekotv.torrent.StremioManifestParser.parseSources(preferences, anime, episode, language,
                includeVo = language == "VOSTFR" && subtitlesOn)
        }.getOrElse { emptyList<VideoSource>() }
        crashLog("Torrentio", "${candidates.size} source(s) brute(s) pour ${anime.title}", null)
        // Live state of each swarm (seeders announced by add-ons are often months old), then a
        // ranking against what this connection actually reached on earlier torrents.
        val live = fr.nekotv.torrent.TorrentHealth.refresh(candidates)
        val connection = fr.nekotv.torrent.TorrentBandwidth.estimate(preferences)
        val runtime = fr.nekotv.torrent.StreamQualityPicker.runtimeSeconds(anime.tag, anime.genres)
        crashLog("Torrentio", "État réel : ${live.count { it.seeders > 0 }} torrent(s) partagé(s) sur ${live.size}, connexion ≈ ${connection * 8 / 1_000_000} Mbit/s", null)
        val direct = fr.nekotv.torrent.StreamQualityPicker.filterAndRank(
            live, allowedLanguages = setOf(language), connectionBytesPerSecond = connection, runtimeSeconds = runtime)
        val originalVersions = if (language == "VOSTFR" && subtitlesOn) live.filter { it.language == "VO" } else emptyList()
        if (direct.isNotEmpty() && originalVersions.isNotEmpty()) onPartial(direct)
        val sidecar = if (originalVersions.isNotEmpty()) frenchSubtitles() else emptyList()
        val subtitledVo = subtitledOriginalSources(originalVersions, sidecar, anime.originalLanguage)
        val filtered = fr.nekotv.torrent.StreamQualityPicker.filterAndRank(
            direct + subtitledVo, allowedLanguages = setOf(language), connectionBytesPerSecond = connection, runtimeSeconds = runtime)
        crashLog("Torrentio", "${filtered.size} source(s) après filtrage (langue=$language)", null)
        return filtered.map { it.copy(originalLanguage = anime.originalLanguage) }
    }
    private fun french(label: String) = Regex("(?i)french|français|francais|\\bfr\\b|vostfr").containsMatchIn(label)
    private fun episodeLanguage(title: String, overview: String, providerLanguage: String): String {
        val value = "$title $overview"
        return when {
            Regex("(?i)vostfr|sous[- ]?titres?|sub(fr|title)").containsMatchIn(value) -> "VOSTFR"
            Regex("(?i)\\b(vf|vff|vfq|français|french|doublage)\\b").containsMatchIn(value) -> "VF"
            else -> "UNKNOWN"
        }
    }
    private fun detectLanguage(label: String, video: Video, provider: Provider): String =
        if (provider is IptvProvider && provider.language == "fr") "VF"
        else mediaLanguage(label, video.subtitles.map { it.label })
    private fun qualityScore(q: String) = when(q) { "1080p" -> 4; "720p" -> 3; "4K" -> 2; "480p" -> 1; else -> 0 }
    /** Native confirmed readers first, then Vidrift, then uqload. */
    private fun reliabilityRank(source: VideoSource): Int = when {
        source.provider == "Torrentio" -> when {
            // A French track still to be confirmed comes after every confirmed version.
            source.name.endsWith(fr.nekotv.torrent.UNVERIFIED_FRENCH_AUDIO) -> 4
            // Same groups as StreamQualityPicker: sustainable, tight, unlikely.
            source.playability >= 2 -> 1
            source.playability == 1 -> 2
            source.playability == 0 -> 3
            source.seeders >= 20 -> 1
            source.seeders >= 5 -> 2
            else -> 3
        }
        source.mimeType == VIDRIFT_MIME_TYPE -> 2
        source.name.contains("uqload", true) || source.url.contains("uqload", true) -> 1
        else -> 0
    }
    /**
     * Order: confirmed status -> requested version -> reliability -> quality -> latency.
     * Providers are interleaved so one host never fills the whole list, then the
     * status/reliability order is re-applied; the sort is stable, so interleaving is kept
     * inside equal ranks.
     */
    internal fun rankSources(sources: List<VideoSource>, requestedLanguage: String? = null) =
        sources.filterNot { it.url in rejectedShortMedia || it.isClip || (requestedLanguage != null && it.language != requestedLanguage) }.sortedWith(
        compareBy<VideoSource> { !it.reachable }
            .thenBy { requestedLanguage != null && it.language != requestedLanguage }
            .thenBy { it.language == "UNKNOWN" }
            // A complete copy before an unmeasured one, a copy cut before the credits last.
            .thenBy { it.completeness() }
            .thenBy { reliabilityRank(it) }
            .thenByDescending { qualityScore(it.quality) }
            .thenBy { if (it.latencyMs < 0) Long.MAX_VALUE else it.latencyMs }
            .thenBy { it.provider }).groupBy { it.language == "UNKNOWN" }.values.flatMap { languageGroup ->
        val providers = languageGroup.groupBy { it.provider }.values.toList()
        (0 until (providers.maxOfOrNull { it.size } ?: 0)).flatMap { index -> providers.mapNotNull { it.getOrNull(index) } }
    }.sortedWith(compareBy<VideoSource> { !it.reachable }.thenBy { it.completeness() }.thenBy { reliabilityRank(it) })
    private suspend fun probe(source: VideoSource, live: Boolean = false): VideoSource = withContext(Dispatchers.IO) {
        if (source.url in rejectedShortMedia) return@withContext source.copy(latencyMs = -1, reachable = false)
        val started = System.nanoTime()
        val checked = validateLiveSource(source, minimumVodDurationMs = if (live) 0 else 25_000, verifyLanguage = !live) { reason ->
            Log.d("TvSama", "Validation ${source.provider}/${source.name}: $reason")
        }
        if (checked == null || source.url in rejectedShortMedia) source.copy(latencyMs = -1, reachable = false)
        else checked.copy(latencyMs = ((System.nanoTime() - started) / 1_000_000L).coerceAtLeast(1L))
    }
    private fun artwork(value: String?, provider: String): String {
        if (value.isNullOrBlank()) return ""
        val base = owner(provider).baseUrl
        val url = runCatching { java.net.URI(base).resolve(value.trim()).toString() }.getOrDefault("")
        if (!url.startsWith("http")) return ""
        if (url.contains("sf_headers=")) return url
        return com.streamflixreborn.streamflix.utils.ArtworkRequestHeaders.withHeaders(url,
            referer = base, userAgent = com.streamflixreborn.streamflix.utils.NetworkClient.USER_AGENT).orEmpty()
    }
    private fun releaseDate(date: Calendar?) = date?.takeUnless { it.get(Calendar.MONTH) == Calendar.JANUARY && it.get(Calendar.DAY_OF_MONTH) == 1 }?.let {
        java.time.LocalDate.of(it.get(Calendar.YEAR), it.get(Calendar.MONTH) + 1, it.get(Calendar.DAY_OF_MONTH)).toString()
    }
    private fun tmdbId(provider: String, id: String): Int? = providerTmdbId(provider, id)
    private fun movie(m: Movie, provider: String) = Anime(m.title, "Film", listOf(Episode("Film", m.overview.orEmpty(), emptyList(), m.id, 1, 1, artwork(m.poster, provider))),
        m.id, artwork(m.poster, provider), TvSamaAnimeProvider.cleanSynopsis(m.overview), m.released?.get(Calendar.YEAR), m.genres.map { it.name },
        provider, artwork(m.banner, provider), listOf(MediaReference(provider, m.id, "Film")), m.imdbId,
        firstAired = releaseDate(m.released), rating = m.rating ?: 0.0,
        tmdbId = tmdbId(provider, m.id),
        originalLanguage = if (provider == "WarFlix") com.streamflixreborn.streamflix.providers.WarFlixProvider.originalLanguage(m.id) else null,
        popularity = if (provider == "WarFlix") com.streamflixreborn.streamflix.providers.WarFlixProvider.signals(m.id)?.popularity ?: 0.0 else 0.0,
        voteCount = if (provider == "WarFlix") com.streamflixreborn.streamflix.providers.WarFlixProvider.signals(m.id)?.votes ?: 0 else 0)
    private fun show(t: TvShow, provider: String) = Anime(t.title, "Série", emptyList(), t.id, artwork(t.poster, provider), TvSamaAnimeProvider.cleanSynopsis(t.overview),
        t.released?.get(Calendar.YEAR), t.genres.map { it.name }, provider, artwork(t.banner, provider),
        listOf(MediaReference(provider, t.id, "Série", CatalogIdentity.seasonNumber(t.title, CatalogIdentity.numberedBase(t.title)))), t.imdbId,
        firstAired = releaseDate(t.released).takeUnless { provider.startsWith("StreamingCommunity") && it?.endsWith("-01-01") == true }, rating = t.rating ?: 0.0,
        tmdbId = tmdbId(provider, t.id),
        originalLanguage = if (provider == "WarFlix") com.streamflixreborn.streamflix.providers.WarFlixProvider.originalLanguage(t.id) else null,
        popularity = if (provider == "WarFlix") com.streamflixreborn.streamflix.providers.WarFlixProvider.signals(t.id)?.popularity ?: 0.0 else 0.0,
        voteCount = if (provider == "WarFlix") com.streamflixreborn.streamflix.providers.WarFlixProvider.signals(t.id)?.votes ?: 0 else 0,
        isLive = owner(provider) is IptvProvider)
}

data class ExternalSource(val name: String, val url: String, val limitation: String = "Lien externe · pas de catalogue intégré")
data class MediaReference(val provider: String, val id: String, val tag: String, val seasonHint: Int? = null)
/** TVmaze's changes to [base] win; every other field comes from the TMDb enrichment of [base]. */
internal fun mergeEnrichments(base: Anime, series: Anime, tmdb: Anime): Anime {
    fun <T> pick(field: (Anime) -> T): T = if (field(series) != field(base)) field(series) else field(tmdb)
    return series.copy(tmdbId = pick { it.tmdbId }, originalLanguage = pick { it.originalLanguage }, poster = pick { it.poster },
        banner = pick { it.banner }, description = pick { it.description }, year = pick { it.year }, genres = pick { it.genres },
        imdbId = pick { it.imdbId }, firstAired = pick { it.firstAired }, lastAired = pick { it.lastAired }, endDate = pick { it.endDate },
        status = pick { it.status }, metadataUrl = pick { it.metadataUrl }, localizedTitles = pick { it.localizedTitles },
        runtimeMinutes = pick { it.runtimeMinutes }, homeRelease = pick { it.homeRelease },
        aliases = (series.aliases + tmdb.aliases).distinct())
}

internal fun episodeCandidates(episodes: List<Episode>, selected: Episode, language: String): List<Episode> {
    val exactMatches = episodes.filter { it.number == selected.number && it.seasonNumber == selected.seasonNumber }
    val candidates = if (exactMatches.isNotEmpty()) exactMatches else {
        // Fallback for providers that publish seasons as separate standalone series with local seasonNumber == 1 or 0
        val distinctSeasons = episodes.map { it.seasonNumber }.distinct()
        if (distinctSeasons.size <= 1) {
            episodes.filter { it.number == selected.number }
        } else emptyList()
    }
    return candidates
        .filter { it.language == language || it.language == "UNKNOWN" }
        .distinctBy { it.id }
        .sortedWith(compareBy<Episode> {
            it.language != language
        }.thenBy { it.language == "UNKNOWN" })
        .take(4)
}

internal fun interleaveReferences(references: List<MediaReference>): List<MediaReference> {
    val grouped = references.distinctBy { Triple(it.provider, it.id, it.tag) }
        .groupBy { it.provider }.values.sortedBy { it.first().provider == "WarFlix" }
    return (0 until (grouped.maxOfOrNull { it.size } ?: 0)).flatMap { index -> grouped.mapNotNull { it.getOrNull(index) } }
}
internal fun referenceMatchesSeason(reference: MediaReference, seriesTitle: String, seasonNumber: Int): Boolean =
    (reference.seasonHint ?: CatalogIdentity.seasonNumber(reference.id.replace('-', ' ').replace('_', ' '), seriesTitle))
        ?.let { it == seasonNumber } ?: true
/**
 * Year that tells a series edition apart. A season page carries the year that season aired, not
 * the series' own: it is ignored, unless the page names the series' year in its title.
 */
internal fun editionYear(expected: Anime, loaded: Anime): Int? {
    val year = CatalogIdentity.effectiveYear(loaded)
    if (expected.tag != "Série" || loaded.tag != "Série" || CatalogIdentity.seasonNumber(loaded.title, expected.title) == null) return year
    val series = CatalogIdentity.seriesTitle(loaded.title)
    val wanted = CatalogIdentity.seriesTitle(expected.title)
    if (CatalogIdentity.title(series) == CatalogIdentity.title(wanted)) return null
    // "Doctor Who (2005) - Saison 13" is dated 2021, when that season aired: it belongs to the series of 2005.
    val named = seriesYearInTitle.find(series)?.groupValues?.get(1)?.toIntOrNull() ?: return year
    val bare = series.replace(seriesYearInTitle, "").trim()
    return if (CatalogIdentity.title(bare) == CatalogIdentity.title(wanted.replace(seriesYearInTitle, "").trim())) named else year
}
private val seriesYearInTitle = Regex("""\s*[(\[]\s*((?:19|20)\d{2})\s*[)\]]\s*$""")
internal fun sourceFailureStatus(message: String?): String = when {
    Regex("(?i)captcha|cloudflare|validation|à valider|accès protégé|antibot").containsMatchIn(message.orEmpty()) ->
        "⚠ Validation du site requise · ouvrez « Ouvrir le site »"
    Regex("(?i)\\b403\\b|\\b401\\b").containsMatchIn(message.orEmpty()) ->
        "⚠ Accès refusé par le site · essayez « Ouvrir le site »"
    Regex("(?i)\\b404\\b").containsMatchIn(message.orEmpty()) ->
        "⚠ Page introuvable · actualisez les adresses et catalogues"
    Regex("(?i)\\b429\\b").containsMatchIn(message.orEmpty()) ->
        "⚠ Trop de demandes au site · réessayez plus tard"
    message.orEmpty().contains("Catalogue vide", true) -> "⚠ Catalogue vide · actualisez ou réessayez plus tard"
    else -> "⚠ Connexion au site impossible · réessayez plus tard"
}
internal fun additionalProviderReferences(previous: Anime, current: Anime): List<MediaReference> {
    val known = previous.references.toSet() + MediaReference(previous.provider, previous.id, previous.tag)
    return current.references.filter { candidate -> known.none {
        it.provider == candidate.provider && it.id == candidate.id && it.tag == candidate.tag
    } }
}
internal fun titleMatchesAliases(target: Anime, candidate: String): Boolean {
    val titles = (listOf(target.title) + target.aliases + TitleAliases.exactVariants(target.title))
        .map(CatalogIdentity::title).toSet()
    return CatalogIdentity.title(candidate) in titles
}
internal fun relatedCatalogueMatches(target: Anime, cards: List<Anime>): List<Anime> {
    // Curated aliases (TitleAliases) connect the same work published under different names
    // (e.g. "The Disastrous Life of Saiki K." on WarFlix and "Saiki Kusuo" on Anime-Sama).
    val titles = (target.aliases + target.title + TitleAliases.exactVariants(target.title)).map(CatalogIdentity::title).filter(String::isNotBlank).toSet()
    val references = (target.references + MediaReference(target.provider, target.id, target.tag)).toSet()
    fun sameIdentity(card: Anime) = CatalogIdentity.shareExternalId(target, card) ||
        (card.references + MediaReference(card.provider, card.id, card.tag)).any { it in references }
    val targetYear = CatalogIdentity.effectiveYear(target)
    fun yearAccepts(card: Anime): Boolean {
        if (sameIdentity(card)) return true
        val cardYear = CatalogIdentity.effectiveYear(card)
        if (target.tag == "Film" || card.tag == "Film") {
            if (targetYear != null && cardYear != null && kotlin.math.abs(cardYear - targetYear) > 1) return false
            val cardTitleYear = CatalogIdentity.titleYear(card.title)
            if (targetYear != null && cardTitleYear != null && kotlin.math.abs(cardTitleYear - targetYear) > 1) return false
            val targetTitleYear = CatalogIdentity.titleYear(target.title)
            if (cardYear != null && targetTitleYear != null && kotlin.math.abs(cardYear - targetTitleYear) > 1) return false
            return if (targetYear != null) true else CatalogIdentity.titleYear(card.title) == null
        } else {
            // For series, allow later years for subsequent seasons (e.g. 2016 -> 2018 -> 2019)
            if (targetYear != null && cardYear != null) {
                return cardYear >= targetYear - 1 && cardYear <= targetYear + 15
            }
            return CatalogIdentity.titleYear(card.title) == null || (targetYear != null && CatalogIdentity.titleYear(card.title)!! >= targetYear - 1)
        }
    }
    val matched = cards.filter { card ->
        if (card.tag == "Direct" || target.tag == "Direct") return@filter false
        if (CatalogIdentity.haveConflictingExternalIds(target, card)) return@filter false
        val nameMatch = (card.aliases + card.title).any { CatalogIdentity.title(it) in titles }
        val filmish = card.tag != target.tag &&
            (CatalogIdentity.isMovieTitle(card.title) || CatalogIdentity.isMovieTitle(target.title))
        (card.tag == target.tag || filmish) && yearAccepts(card) && (sameIdentity(card) || nameMatch)
    }
    return (if (targetYear == null && (target.tag == "Film" || matched.any { it.tag == "Film" }) &&
        matched.mapNotNull(::effectiveYearOf).distinct().size > 1)
        matched.filter(::sameIdentity) else matched).distinctBy { "${it.provider}|${it.id}|${it.tag}" }
}

private fun effectiveYearOf(card: Anime) = CatalogIdentity.effectiveYear(card)
data class Anime(val title: String, val tag: String, val episodes: List<Episode>, val id: String = "", val poster: String = "",
    val description: String = "", val year: Int? = null, val genres: List<String> = emptyList(), val provider: String = "",
    val banner: String = "", val references: List<MediaReference> = emptyList(), val imdbId: String? = null,
    val firstAired: String? = null, val lastAired: String? = null, val status: String? = null, val seriesStatus: String? = null, val endDate: String? = null, val overviewSource: String? = null, val metadataUrl: String? = null,
    val aliases: List<String> = emptyList(), val popularity: Double = 0.0, val rating: Double = 0.0, val voteCount: Int = 0,
    val isLive: Boolean = false, val tmdbId: Int? = null, val originalLanguage: String? = null,
    val descriptions: Map<String, String> = emptyMap(),
    /** Language-tagged titles from TMDB/AniList: "fr", "en", "ja", "original", "romaji". */
    val localizedTitles: Map<String, String> = emptyMap(),
    /** Films: length announced by TMDb, to tell a complete copy from one filmed in a cinema. */
    val runtimeMinutes: Int? = null,
    /** Films: first digital, disc or TV release anywhere (TMDb); "" when none is announced, null when unknown. */
    val homeRelease: String? = null)
data class Episode(val title: String, val description: String, val sources: List<VideoSource>, val id: String = "",
    val number: Int = 1, val seasonNumber: Int = 1, val poster: String = "", val language: String = "UNKNOWN", val introSeason: Int? = null, val introNumber: Int? = null)
internal fun Anime.firstEpisode(): Episode? = episodes.firstOrNull { it.seasonNumber == 1 && it.number == 1 }
    ?: episodes.firstOrNull { it.seasonNumber > 0 } ?: episodes.firstOrNull()
data class VideoSubtitle(val url: String, val language: String = "fr", val label: String = "Français", val mimeType: String = "text/vtt")
data class VideoSource(val name: String, val url: String, val language: String, val quality: String, val provider: String,
    val headers: Map<String, String> = emptyMap(), val subtitles: List<VideoSubtitle> = emptyList(), val mimeType: String? = null,
    val latencyMs: Long = -1, val reachable: Boolean = true, val serverId: String = "",
    val originalLanguage: String? = null, val fileIndex: Int = 0, val seeders: Int = -1,
    /** Torrents: clients still downloading (-1 unknown) and size of the video file in bytes (-1 unknown). */
    val leechers: Int = -1, val sizeBytes: Long = -1,
    /** HLS: length of the video measured in its playlist (-1 unknown); [fullLengthMs]: the film's own length. */
    val durationMs: Long = -1, val fullLengthMs: Long = -1,
    /** Torrents: 0–3, how well the swarm and the connection sustain this file (StreamQualityPicker.fit); -1 not rated. */
    val playability: Int = -1)

internal fun Anime.isLiveContent() = isLive || tag == "Direct" || provider == "Pluto TV FR"

/** French film/series catalogues queried directly when catalogue discovery missed them. */
internal val FRENCH_FALLBACK_PROVIDERS = listOf("Coflix", "WarFlix", "FrenchStream", "FrenchStreaming", "Wiflix", "Movix", "CineAndStream", "Anime-Sama")

/** French anime catalogues: hardsubbed VOSTFR, so separate French subtitle files are not required. */
internal val FRENCH_ANIME_PROVIDERS = setOf("Anime-Sama", "Animes-Sama", "FRAnime", "Vostfree", "Voiranime", "VostAnime", "Animoflix", "AnimeKO", "AnimeSite", "Anime-Ultime", "MyFluneo", "FrenchManga")

/**
 * Sources that fit a French app: French sites (VF and VOSTFR), French TV, and two sites of
 * original versions. Spanish, Italian, German or Polish dubs and foreign TV channels are left out:
 * they could never pass the VF/VOSTFR gate and only slowed every search.
 */
internal object CoherentSources {
    val ORIGINAL_VERSION = setOf("SFlix", "Ridomovies")
    fun keep(name: String, language: String): Boolean {
        val lang = language.lowercase()
        return lang == "fr" || lang.startsWith("fr-") || lang == "multi" || name in ORIGINAL_VERSION
    }
}

/** The TMDb id a provider publishes as its own id, for the providers keyed by TMDb. */
internal fun providerTmdbId(provider: String, id: String): Int? = when (provider) {
    "WarFlix" -> id.trimEnd('/').substringAfterLast('/').toIntOrNull()
    // Movix is backed by TMDb and publishes the TMDb id directly.
    "Movix" -> id.trimEnd('/').substringAfterLast('/').toIntOrNull()
    // StreamFlix's film ids are TMDb ids: …/movie/27205.
    "StreamFlix" -> id.trimEnd('/').substringAfterLast('/').toIntOrNull()
    // Frembed is keyed by TMDb id too: without it two homonymous series (Doctor Who 2005 and
    // 2024) looked like one, and the 2005 series lost its Frembed sources to the wrong card.
    "Frembed" -> id.toIntOrNull()
    else -> null
}
