package fr.nekotv

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MimeTypes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

// Règles de lecture communes à Android et Windows. Le moteur (Media3 sur Android, libVLC sur
// Windows) est NativeTvSamaPlayer, défini par chaque plateforme avec les mêmes paramètres.

internal const val SHORT_PROGRAM_ERROR = "Ce serveur ne propose qu’un court extrait. Recherche d’un autre lecteur."
internal const val UNKNOWN_PROGRAM_ERROR = "La durée de ce lecteur n’est pas vérifiable. Recherche d’un autre lecteur."
internal val OFFLINE_PROVIDERS = setOf("Téléchargement", "Torrent hors ligne")

/** The loading screen's step: finding peers, the first piece, then the few seconds kept ahead. */
internal fun torrentStepLabel(progress: fr.nekotv.torrent.TorrentSession.StartProgress): String = when (progress.step) {
    fr.nekotv.torrent.TorrentSession.StartProgress.Step.Peers -> "Recherche des pairs…"
    fr.nekotv.torrent.TorrentSession.StartProgress.Step.Start -> "Réception du début de la vidéo…"
    fr.nekotv.torrent.TorrentSession.StartProgress.Step.Buffer -> "Mise en réserve · ${(progress.fraction * 100).toInt()} %"
}

/** "VF · 1,3 Mo/s · 5 pairs · 12 s": the speed once data flows, so a slow swarm is visible. */
internal fun torrentStepDetails(progress: fr.nekotv.torrent.TorrentSession.StartProgress, language: String, seconds: Int): String {
    val rate = progress.rate.takeIf { it > 0 }?.let { if (it >= 1_000_000) "%.1f Mo/s".format(java.util.Locale.FRANCE, it / 1_000_000.0) else "${it / 1000} Ko/s" }
    val peers = progress.peers.takeIf { it > 0 }?.let { if (it == 1) "1 pair" else "$it pairs" }
    return listOfNotNull("Version $language", rate, peers, "${seconds} s").joinToString(" · ")
}

/** Shown while a torrent connects: it gathers peers before the first image, unlike a site's stream. */
internal const val TORRENT_WAIT_NOTICE = "Un torrent met plus de temps à démarrer qu’une source classique : il cherche d’abord des pairs."
internal fun isOfflinePlayback(source: VideoSource) = source.provider in OFFLINE_PROVIDERS ||
    source.url.startsWith("file:") || source.url.startsWith("content:")

internal const val LANGUAGE_MISMATCH_ERROR = "Ce lecteur ne diffuse pas la version choisie. Recherche d’un autre lecteur."

/** Original language unknown: an anime release lists its English dub first, so Japanese wins there;
 *  anything else keeps its first non-French track. */
internal fun probableOriginalAudio(declared: List<String>, anime: Anime?): String? {
    val tags = declared.mapNotNull(::mediaLanguageTag).filter { it != "fr" }
    val animation = anime != null && (anime.genres.any { it.contains("anim", true) } || anime.provider in FRENCH_ANIME_PROVIDERS ||
        anime.references.any { it.provider in FRENCH_ANIME_PROVIDERS })
    return if (animation && "ja" in tags) "ja" else tags.firstOrNull()
}

/** VF must select French audio; VOSTFR must select the original audio, never the French dub. */
internal fun preferredAudioLanguages(source: VideoSource): Array<String> = when (source.language) {
    "VF" -> arrayOf("fr", "fra", "fre")
    "VO" -> mediaLanguageTag(source.originalLanguage)?.let { arrayOf(it) } ?: emptyArray()
    "VOSTFR" -> {
        val original = source.originalLanguage?.trim()?.lowercase()
            ?.takeIf { it.matches(Regex("[a-z]{2,3}")) && it != "fr" }
        if (original != null) arrayOf(original)
        else arrayOf("ja", "en", "ko", "zh", "es", "de", "it", "pt", "ru", "ar")
    }
    else -> arrayOf("fr", "fra")
}

// shortcut: seuil fixe de 90 s, utiliser la durée du catalogue si des programmes légitimes plus courts sont ajoutés.
internal fun programDurationIssue(tag: String?, durationMs: Long, live: Boolean = false): String? {
    if (live || tag != "Film" && tag != "Série") return null
    if (durationMs in 1 until 90_000L) return SHORT_PROGRAM_ERROR
    if (durationMs <= 0) return UNKNOWN_PROGRAM_ERROR
    return null
}

internal fun VideoSource.contentType(): String? = mimeType ?: when {
    Uri.parse(url).path.orEmpty().endsWith(".m3u8", true) -> MimeTypes.APPLICATION_M3U8
    Uri.parse(url).path.orEmpty().endsWith(".mpd", true) -> MimeTypes.APPLICATION_MPD
    Uri.parse(url).path.orEmpty().endsWith(".mp4", true) -> MimeTypes.VIDEO_MP4
    else -> null
}

/** Race the public Vidrift API against the hidden iframe capture so the first working
 *  native manifest wins, and never keep a hidden WebView alive after the player starts. */
private val vidriftStreamCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, VideoSource>>()
private val vidriftFailureCache = java.util.concurrent.ConcurrentHashMap<String, Long>()
private const val VIDRIFT_CACHE_TTL = 3 * 60_000L
private const val VIDRIFT_FAILURE_TTL = 30_000L

/** One in-flight API resolution per Vidrift URL. The detail screen prewarms it while the
 *  viewer reads the sheet, then the player awaits the same request instead of issuing a
 *  second one when Play is pressed. The job lives in its own scope so leaving the detail
 *  screen does not throw away work that is one second away from finishing. */
private val vidriftApiScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
private val vidriftApiInFlight = java.util.concurrent.ConcurrentHashMap<String, Deferred<VideoSource?>>()

private fun vidriftApiResolution(source: VideoSource): Deferred<VideoSource?> {
    val cacheKey = "${source.url}|${source.language}"
    vidriftApiInFlight[cacheKey]?.let { return it }
    val started = vidriftApiScope.async(start = CoroutineStart.LAZY) {
        val resolved = try {
            withTimeoutOrNull(14_000) { resolveVidriftStream(source)
                ?.let { candidate -> withTimeoutOrNull(8_000) { validateLiveSource(candidate, minimumVodDurationMs = 90_000, verifyLanguage = true) } }
            }
        } catch (e: CancellationException) { throw e
        } catch (_: Exception) { null }
        if (resolved != null) {
            vidriftStreamCache[cacheKey] = System.currentTimeMillis() to resolved
            vidriftFailureCache.remove(cacheKey)
        }
        resolved
    }
    val existing = vidriftApiInFlight.putIfAbsent(cacheKey, started)
    if (existing != null) return existing
    started.invokeOnCompletion { vidriftApiInFlight.remove(cacheKey, started) }
    started.start()
    return started
}

private suspend fun resolveFirstVidrift(context: android.content.Context, source: VideoSource): VideoSource? {
    val cacheKey = "${source.url}|${source.language}"
    vidriftStreamCache[cacheKey]?.takeIf { System.currentTimeMillis() - it.first < VIDRIFT_CACHE_TTL }
        ?.let { return it.second }
    if ((vidriftFailureCache[cacheKey] ?: 0L) > System.currentTimeMillis()) return null
    val resolved = coroutineScope {
        val results = Channel<VideoSource?>(2)
        val api = launch(Dispatchers.IO) {
            val value = try { withTimeoutOrNull(18_000) { vidriftApiResolution(source).await() } }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { null }
            results.send(value)
        }
        val web = launch(Dispatchers.Main) {
            val value = try { withTimeoutOrNull(22_000) { resolveVidriftWebStream(context, source) } }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { null }
            results.send(value)
        }
        var winner: VideoSource? = null
        var received = 0
        while (received < 2 && winner == null) {
            winner = results.receive()
            received++
        }
        api.cancel(); web.cancel(); results.close()
        winner
    }
    if (resolved != null) {
        vidriftStreamCache[cacheKey] = System.currentTimeMillis() to resolved
        vidriftFailureCache.remove(cacheKey)
    } else vidriftFailureCache[cacheKey] = System.currentTimeMillis() + VIDRIFT_FAILURE_TTL
    return resolved
}

/** A failed native playback must not be served again from the short-lived resolution cache. */
internal fun invalidateResolvedStream(source: VideoSource) {
    if (source.mimeType != VIDRIFT_MIME_TYPE) return
    val key = "${source.url}|${source.language}"
    vidriftStreamCache.remove(key)
    vidriftFailureCache.remove(key)
}

/** Resolve the public Vidrift API while the viewer is still browsing the server list.
 *  If it succeeds the player starts immediately; otherwise the normal WebView race runs. */
internal suspend fun prewarmPlaybackSource(source: VideoSource): Boolean = withContext(Dispatchers.IO) {
    if (source.mimeType != VIDRIFT_MIME_TYPE) return@withContext false
    val cacheKey = "${source.url}|${source.language}"
    val now = System.currentTimeMillis()
    if (vidriftStreamCache[cacheKey]?.takeIf { now - it.first < VIDRIFT_CACHE_TTL } != null) return@withContext true
    if ((vidriftFailureCache[cacheKey] ?: 0L) > now) return@withContext false
    val resolved = try {
        withTimeoutOrNull(22_000) { vidriftApiResolution(source).await() }
    } catch (e: CancellationException) { throw e
    } catch (_: Exception) { null }
    resolved != null
}

@Composable
fun TvSamaPlayer(
    source: VideoSource,
    anime: Anime? = null,
    episode: Episode? = null,
    title: String,
    poster: String = "",
    resumeAt: Long = 0,
    subtitlesEnabled: Boolean = true,
    isFullscreen: Boolean = false,
    onControlsVisibleChange: (Boolean) -> Unit = {},
    onToggleFullscreen: () -> Unit = {},
    onBack: () -> Unit = {},
    onPrevious: (() -> Unit)? = null,
    onNext: (() -> Unit)? = null,
    onAutoNext: (() -> Unit)? = null,
    imdbId: String? = null,
    isMovie: Boolean = false,
    seasonNumber: Int = 0,
    episodeNumber: Int = 0,
    offlineSegments: EpisodeSegments? = null,
    onActualQuality: (String) -> Unit = {},
    onPrefetchNext: (() -> Unit)? = null,
    /** position, duration and where the end credits start (0 if unknown), in ms. */
    onProgress: (Long, Long, Long) -> Unit,
    modifier: Modifier = Modifier,
    onError: (String) -> Unit = {},
    onEnded: () -> Unit = {}
) {
    // --- TORRENT PLAYBACK ---
    if (source.mimeType == "application/x-bittorrent") {
        val context = LocalContext.current
        var torrentSource by remember(source.url, source.fileIndex) { mutableStateOf<VideoSource?>(null) }
        var resolving by remember(source.url, source.fileIndex) { mutableStateOf(true) }
        var failure by remember(source.url, source.fileIndex) { mutableStateOf<String?>(null) }
        var elapsedSeconds by remember(source.url, source.fileIndex) { mutableIntStateOf(0) }

        // Kept between episodes of the same pack (TorrentKeeper): the next one starts with its peers,
        // and with its start already fetched when the device had room for it. One lease per episode:
        // the session is the same object from one episode of a pack to the next, so the effects
        // below are keyed on the lease, not on the session.
        val lease = remember(context, source.url, source.fileIndex) {
            TorrentLease(source.url, fr.nekotv.torrent.TorrentKeeper.graceMs(LowResourceDevice.isLowResource(context))) {
                fr.nekotv.torrent.TorrentSession(context.applicationContext, LowResourceDevice.torrentPeerLimit(context))
            }
        }
        val torrentSession = lease.session

        LaunchedEffect(lease) {
            resolving = true; failure = null
            try {
                torrentSession.startSession()
                val runtime = if (isMovie) fr.nekotv.torrent.StreamQualityPicker.runtimeSeconds("Film", emptyList())
                    else fr.nekotv.torrent.StreamQualityPicker.runtimeSeconds(anime?.tag ?: "Série", anime?.genres.orEmpty())
                val localUrl = torrentSession.addTorrent(source.url, source.fileIndex, runtimeSeconds = runtime)
                if (localUrl != null) {
                    torrentSource = source.copy(
                        url = localUrl,
                        // Let ExoPlayer sniff the container (MKV/MP4/AVI…) from the local
                        // stream instead of forcing MP4, which fails on Matroska torrents.
                        mimeType = null,
                        provider = "Local Torrent",
                        // The magnet stays known: the real tracks are recorded for this release.
                        serverId = source.url,
                        subtitles = source.subtitles
                    )
                } else {
                    failure = "Impossible de démarrer le torrent"
                    crashLog("Torrent", "$failure (état ${torrentSession.state.value})")
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = "Erreur de chargement du torrent : ${e.message}"
                crashLog("Torrent", failure.orEmpty(), e)
            } catch (e: Error) {
                failure = "Erreur système du lecteur torrent (problème de bibliothèque). Réessayez ou choisissez une autre source."
                crashLog("Torrent", failure.orEmpty(), e)
            }
            resolving = false
        }

        val errorState by rememberUpdatedState(onError)
        LaunchedEffect(failure) { failure?.let(errorState) }
        if (resolving) {
            LaunchedEffect(lease) {
                while (true) { delay(1_000); elapsedSeconds++ }
            }
            val progress by torrentSession.startProgress.collectAsState()
            Box(modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (progress.step == fr.nekotv.torrent.TorrentSession.StartProgress.Step.Buffer)
                        CircularProgressIndicator(progress = { progress.fraction }, color = Accent)
                    else CircularProgressIndicator(color = Accent)
                    Text(torrentStepLabel(progress), color = Color.White)
                    Text(torrentStepDetails(progress, source.language, elapsedSeconds), color = Color.White.copy(alpha = 0.7f))
                    Text(TORRENT_WAIT_NOTICE, color = Color.White.copy(alpha = 0.55f), fontSize = 13.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.widthIn(max = 420.dp))
                    OutlinedButton(onClick = onBack) { Text("Annuler") }
                }
            }
            return
        }
        val target = torrentSource
        if (target != null) {
            TvSamaPlayer(target, anime, episode, title,
                poster = poster, resumeAt = resumeAt, subtitlesEnabled = subtitlesEnabled,
                isFullscreen = isFullscreen, onControlsVisibleChange = onControlsVisibleChange,
                onToggleFullscreen = onToggleFullscreen, onBack = onBack, onPrevious = onPrevious,
                onNext = onNext, onAutoNext = onAutoNext, imdbId = imdbId, isMovie = isMovie,
                seasonNumber = seasonNumber, episodeNumber = episodeNumber,
                onActualQuality = onActualQuality, onPrefetchNext = onPrefetchNext,
                onProgress = onProgress, modifier = modifier, onError = onError, onEnded = onEnded)
            return
        }
        Box(modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            Text(failure ?: "Lecture indisponible", color = Color.White)
        }
        return
    }

    // --- VIDRIFT PLAYBACK ---
    if (source.mimeType == VIDRIFT_MIME_TYPE) {
        val context = LocalContext.current
        var nativeSource by remember(source.url) { mutableStateOf<VideoSource?>(null) }
        var resolving by remember(source.url) { mutableStateOf(true) }
        var failure by remember(source.url) { mutableStateOf<String?>(null) }
        LaunchedEffect(source.url) {
            resolving = true; failure = null
            val resolved = resolveFirstVidrift(context, source)
            nativeSource = resolved
            resolving = false
            if (resolved == null) failure =
                "Aucune piste ${source.language} confirmée pour cette source. Choisis une autre version ou une autre source."
        }
        val errorState by rememberUpdatedState(onError)
        LaunchedEffect(failure) { failure?.let(errorState) }
        if (resolving) {
            var elapsedSeconds by remember(source.url) { mutableIntStateOf(0) }
            LaunchedEffect(source.url) {
                while (true) { delay(1_000); elapsedSeconds++ }
            }
            Box(modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(color = Accent)
                    Text("Intégration du flux Vidrift…",
                        color = Color.White)
                    Text("Version ${source.language} · ${elapsedSeconds}s", color = Color.White.copy(alpha = 0.7f))
                    OutlinedButton(onClick = onBack) { Text("Annuler") }
                }
            }
            return
        }
        val target = nativeSource
        if (target != null) {
            TvSamaPlayer(target, anime, episode, title,
                poster = poster, resumeAt = resumeAt, subtitlesEnabled = subtitlesEnabled,
                isFullscreen = isFullscreen, onControlsVisibleChange = onControlsVisibleChange,
                onToggleFullscreen = onToggleFullscreen, onBack = onBack, onPrevious = onPrevious,
                onNext = onNext, onAutoNext = onAutoNext, imdbId = imdbId, isMovie = isMovie,
                seasonNumber = seasonNumber, episodeNumber = episodeNumber,
                onActualQuality = onActualQuality, onPrefetchNext = onPrefetchNext,
                onProgress = onProgress, modifier = modifier, onError = onError, onEnded = onEnded)
            return
        }
        Box(modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            Text(failure ?: "Lecture indisponible", color = Color.White)
        }
        return
    }
    NativeTvSamaPlayer(source = source, anime = anime, episode = episode, title = title, poster = poster, resumeAt = resumeAt, subtitlesEnabled = subtitlesEnabled, isFullscreen = isFullscreen, onControlsVisibleChange = onControlsVisibleChange, onToggleFullscreen = onToggleFullscreen, onBack = onBack, onPrevious = onPrevious, onNext = onNext, onAutoNext = onAutoNext, imdbId = imdbId, isMovie = isMovie, seasonNumber = seasonNumber, episodeNumber = episodeNumber, offlineSegments = offlineSegments, onActualQuality = onActualQuality, onPrefetchNext = onPrefetchNext, onProgress = onProgress, modifier = modifier, onError = onError, onEnded = onEnded)
}

/**
 * The transport icons are sized for a TV seen from the couch (76 dp / 56 dp). On a phone they
 * pushed the subtitles button into the overflow menu: use the usual touch sizes there.
 */

/**
 * Media3 places the seconds from the bottom edge, for its own icon size: at ours they fell under the
 * circle. Centre them on it instead (the circle's centre is 1/24 of the icon below the middle).
 */

/** Connection lost or slow, not a broken stream: worth retrying the same source. */

internal fun seekIncrement(heldMillis: Long): Long {
    val progress = heldMillis.coerceIn(0, 8_000) / 8_000.0
    return (15_000 + 105_000 * progress * progress).toLong() / 1_000 * 1_000
}

internal fun isEmbedPlaybackUrl(url: String): Boolean {
    val lower = url.lowercase()
    if (listOf(".m3u8", ".mpd", ".mp4", ".mkv", ".webm", ".ts").any { lower.substringBefore('?').endsWith(it) }) return false
    return lower.contains("/embed") || lower.contains("/e/") || lower.contains("embed.") ||
        lower.contains("player.") || lower.contains("/v/") || lower.contains("/video/") ||
        lower.endsWith(".html") || lower.endsWith(".htm") || lower.endsWith(".php") ||
        lower.contains("uqload") || lower.contains("voe.sx") || lower.contains("streamwish") ||
        lower.contains("vidmoly") || lower.contains("dood") || lower.contains("filelions") ||
        lower.contains("vidoza") || lower.contains("sibnet") || lower.contains("sendvid") ||
        lower.contains("frembed") || lower.contains("supervideo")
}

/**
 * Whether a remote OK must toggle playback rather than press the focused Compose button. With the
 * player controls hidden it always pauses, except during the 6 s countdown whose only button is
 * "Ne pas passer". With the controls shown, a Compose button the viewer focused keeps its OK.
 */

internal fun confirmGoesToPlayer(controlsShown: Boolean, focusInPlayer: Boolean, composeFocus: Boolean, countdownShown: Boolean) =
    !countdownShown && (!controlsShown || (!focusInPlayer && !composeFocus))

internal fun playerArrowKey(code: Int) = code in setOf(android.view.KeyEvent.KEYCODE_DPAD_UP,
    android.view.KeyEvent.KEYCODE_DPAD_DOWN, android.view.KeyEvent.KEYCODE_DPAD_LEFT, android.view.KeyEvent.KEYCODE_DPAD_RIGHT)

internal fun playerConfirmKey(code: Int) = code in setOf(android.view.KeyEvent.KEYCODE_DPAD_CENTER,
    android.view.KeyEvent.KEYCODE_ENTER, android.view.KeyEvent.KEYCODE_NUMPAD_ENTER, android.view.KeyEvent.KEYCODE_SPACE)

internal fun android.view.View?.isInside(parent: android.view.View): Boolean {
    var current: android.view.View? = this
    while (current != null) { if (current === parent) return true; current = current.parent as? android.view.View }
    return false
}

/** Play/pause and ±seconds are drawn as circles: their focus mark is a ring, not a square plate. */

/**
 * Skip timecodes of the playing episode: the download's own, those already found (they stay when
 * the viewer switches source), or IntroDB's. Logged, so a missing « Passer l'intro » can be traced.
 */
internal suspend fun segmentsFor(current: EpisodeSegments?, offline: EpisodeSegments?, imdbId: String?, season: Int, episode: Int,
    movie: Boolean, fetch: suspend (String?, Int, Int, Boolean) -> EpisodeSegments? = ::fetchSegments): EpisodeSegments? {
    offline?.let { return it }
    current?.let { return it }
    val found = fetch(imdbId, season, episode, movie)
    crashLog("Lecteur", "Repères ${imdbId ?: "sans IMDb"} " + (if (movie) "film" else "S${season}E$episode") + " : " +
        (found?.let { listOfNotNull(it.intro?.let { r -> "intro ${r.start / 1000}–${r.end / 1000} s" }, it.outro?.let { r -> "générique ${r.start / 1000} s" })
            .ifEmpty { listOf("rien à passer") }.joinToString(", ") } ?: "aucun"), null)
    return found
}

internal fun countdownLabel(prompt: SegmentCountdown.Prompt) = when {
    prompt.nextEpisode -> "Épisode suivant dans ${prompt.secondsLeft} s"
    prompt.segment.ending -> "Passage du générique de fin dans ${prompt.secondsLeft} s"
    else -> "Passage du générique dans ${prompt.secondsLeft} s"
}

internal const val PLAYER_SEEK_STEP_MS = 15_000L

/**
 * What follows the end of a title: the next saved copy, the next episode (autoplay), or back to the
 * sheet, which leaves full screen. Before, a film or a last episode stayed on its last frame in full
 * screen (on a computer, the window could not be left without a key). A live stream that stops stays.
 */
internal object PlaybackEnd {
    enum class Next { COPY, EPISODE, LEAVE, STAY }

    fun decide(tag: String?, autoplay: Boolean, nextCopy: Boolean, index: Int, episodes: Int): Next = when {
        tag == "Direct" -> Next.STAY
        nextCopy && autoplay -> Next.COPY
        tag != "Film" && autoplay && index >= 0 && index + 1 < episodes -> Next.EPISODE
        else -> Next.LEAVE
    }
}

/**
 * The torrent session of one episode, taken from TorrentKeeper while it is remembered and handed
 * back when it is forgotten (or the composition abandoned): exactly one release per acquire.
 */
private class TorrentLease(magnet: String, private val graceMs: Long, create: () -> fr.nekotv.torrent.TorrentSession) :
    androidx.compose.runtime.RememberObserver {
    val session = fr.nekotv.torrent.TorrentKeeper.acquire(magnet, create)
    private var released = false
    override fun onRemembered() {}
    override fun onForgotten() = release()
    override fun onAbandoned() = release()
    private fun release() {
        if (released) return
        released = true
        fr.nekotv.torrent.TorrentKeeper.release(session, graceMs)
    }
}
