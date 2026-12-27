package fr.nekotv

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import fr.nekotv.desktop.player.ControllerState
import fr.nekotv.desktop.player.DesktopPlayerView
import fr.nekotv.desktop.player.MediaProxy
import fr.nekotv.desktop.player.PlayerTicks
import fr.nekotv.desktop.player.VlcEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Lecteur Windows : mêmes règles et même interface que le lecteur Media3 d'Android (Playback.kt
// de l'application), servi par libVLC. Les sources passent par le proxy local (en-têtes privés,
// DNS et adresses tournantes de l'application), les téléchargements sont lus depuis le disque.

/** Connexion perdue ou lente, pas un flux cassé : la même source mérite un nouvel essai. */
internal fun isTransientNetworkError(code: Int) = code == 0

/** Adresse que libVLC doit ouvrir pour [source], et la route du proxy à libérer ensuite. */
private class PreparedMedia(val url: String, val subtitles: List<String>, val routeId: Int?)

private fun prepareMedia(context: android.content.Context, source: VideoSource): PreparedMedia {
    fun localFile(url: String): String = when {
        url.startsWith("file:") -> fr.nekotv.desktop.player.Vlc.mrl(java.io.File(java.net.URI(url)))
        url.startsWith("content:") -> android.content.ContentResolver.fileOf(Uri.parse(url))?.let(fr.nekotv.desktop.player.Vlc::mrl) ?: url
        else -> fr.nekotv.desktop.player.Vlc.mrl(java.io.File(url))
    }
    if (source.provider == "Téléchargement") {
        val file = androidx.media3.exoplayer.offline.DownloadManager.localMediaFor(source.url)
            ?: run { OfflineDownloads.getDownloadManager(context); androidx.media3.exoplayer.offline.DownloadManager.localMediaFor(source.url) }
            ?: error("Ce téléchargement n’est plus sur le disque.")
        return PreparedMedia(fr.nekotv.desktop.player.Vlc.mrl(file), source.subtitles.map { localFile(it.url) }, null)
    }
    if (isOfflinePlayback(source)) return PreparedMedia(localFile(source.url), source.subtitles.map {
        if (it.url.startsWith("http")) it.url else localFile(it.url) }, null)
    val host = runCatching { Uri.parse(source.url).host }.getOrNull()
    if (host == "127.0.0.1" || host == "localhost") return PreparedMedia(source.url, source.subtitles.map { it.url }, null)
    val route = MediaNetwork.factory(source).desktopRoute()
    val routeId = MediaProxy.register(route)
    return PreparedMedia(MediaProxy.url(routeId, source.url), source.subtitles.map { subtitle ->
        if (subtitle.url.startsWith("http")) MediaProxy.url(routeId, subtitle.url) else localFile(subtitle.url)
    }, routeId)
}

@Composable
internal fun NativeTvSamaPlayer(
    source: VideoSource,
    anime: Anime?,
    episode: Episode?,
    title: String,
    poster: String,
    resumeAt: Long,
    subtitlesEnabled: Boolean,
    isFullscreen: Boolean,
    onControlsVisibleChange: (Boolean) -> Unit,
    onToggleFullscreen: () -> Unit,
    onBack: () -> Unit,
    onPrevious: (() -> Unit)?,
    onNext: (() -> Unit)?,
    onAutoNext: (() -> Unit)?,
    imdbId: String?,
    isMovie: Boolean,
    seasonNumber: Int,
    episodeNumber: Int,
    offlineSegments: EpisodeSegments?,
    onActualQuality: (String) -> Unit,
    onPrefetchNext: (() -> Unit)?,
    /** position, duration and where the end credits start (0 if unknown), in ms. */
    onProgress: (Long, Long, Long) -> Unit,
    modifier: Modifier,
    onError: (String) -> Unit,
    onEnded: () -> Unit
) {
    val context = LocalContext.current
    val live = anime?.isLiveContent() == true
    // A downloaded file is what the user chose to keep: play it as-is, never judge it like a stream.
    val offlineFile = isOfflinePlayback(source)
    val phone = remember(context) { !context.isPairingScreen() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val inPip = (context as? MainActivity)?.inPictureInPicture == true
    val errorCallback by rememberUpdatedState(onError)
    val endedCallback by rememberUpdatedState(onEnded)
    val previousCallback by rememberUpdatedState(onPrevious)
    val nextCallback by rememberUpdatedState(onNext)
    val autoNextCallback by rememberUpdatedState(onAutoNext)
    val prefetchCallback by rememberUpdatedState(onPrefetchNext)
    var prefetched by remember(anime?.id, episode?.id) { mutableStateOf(false) }
    val advance = remember(anime?.id, episode?.id, seasonNumber, episodeNumber) { EpisodeAdvance() }
    val countdown = remember(anime?.id, episode?.id, seasonNumber, episodeNumber) { SegmentCountdown() }
    var countdownPrompt by remember(countdown) { mutableStateOf<SegmentCountdown.Prompt?>(null) }
    val qualityCallback by rememberUpdatedState(onActualQuality)
    val controlsCallback by rememberUpdatedState(onControlsVisibleChange)
    var playing by remember(source) { mutableStateOf(false) }
    var buffering by remember(source) { mutableStateOf(true) }
    var controlsVisible by remember { mutableStateOf(true) }
    var segments by remember(imdbId, seasonNumber, episodeNumber, isMovie) { mutableStateOf<EpisodeSegments?>(null) }
    var playbackDuration by remember(source) { mutableLongStateOf(0L) }
    var position by remember(source) { mutableLongStateOf(0L) }
    var firstFrame by remember(source) { mutableStateOf(false) }
    var durationApproved by remember(source, anime?.tag) { mutableStateOf(live || anime?.tag !in listOf("Film", "Série")) }
    var durationRejected by remember(source) { mutableStateOf(false) }
    var playbackSampleConfirmed by remember(source) { mutableStateOf(false) }
    // Kept from one source to the next; asked again on a switch when none came (timeout, busy network).
    LaunchedEffect(imdbId, seasonNumber, episodeNumber, isMovie, offlineSegments, source.url) {
        segments = segmentsFor(segments, offlineSegments, imdbId, seasonNumber, episodeNumber, isMovie)
    }
    var castMessage by remember(source) { mutableStateOf<String?>(null) }
    val loadStartedAt = remember(source) { android.os.SystemClock.elapsedRealtime() }
    val timer = remember(context) { SleepTimer(context) }
    // A new lecture starts a fresh countdown using the choice saved in Settings.
    val initialSleepDeadline = remember(source) { timer.restart() }
    var sleepDeadline by remember(source) { mutableLongStateOf(initialSleepDeadline) }
    val controller = remember { ControllerState() }
    val playerResult = remember(source) {
        var allocated: VlcEngine? = null
        try {
            val prepared = prepareMedia(context, source)
            val leveling = context.getSharedPreferences("tvsama_settings", 0).getBoolean("audio_boost", true)
            VlcEngine(leveling).also { allocated = it }.apply {
                // VF : piste française et pas de sous-titres complets ; VOSTFR : audio d'origine et français.
                selectFirstSubtitle = subtitlesEnabled && source.language != "VF" &&
                    source.subtitles.firstOrNull()?.language in listOf("fr", "fra", "fre")
                setMedia(prepared.url, prepared.subtitles, if (live) 0 else resumeAt.coerceAtLeast(0))
                volume = desktopVolumePercent()
            }.let { Result.success(it to prepared) }
        } catch (error: Throwable) {
            allocated?.release()
            Result.failure(error)
        }
    }
    val engineAndMedia = playerResult.getOrNull()
    if (engineAndMedia == null) {
        LaunchedEffect(source) {
            errorCallback(playerResult.exceptionOrNull()?.message?.takeIf { it.endsWith(".") }
                ?: "Impossible d’initialiser le lecteur. Réessayez ou choisissez un autre serveur.")
        }
        Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) { Text("Lecture indisponible", color = Color.White) }
        return
    }
    val player = engineAndMedia.first
    val prepared = engineAndMedia.second
    if (source.provider == "Local Torrent") LaunchedEffect(player) {
        var waitingSince = 0L
        while (true) {
            delay(1_000)
            val waiting = player.playbackState == VlcEngine.STATE_BUFFERING &&
                (player.playWhenReady || (!firstFrame && !durationApproved))
            if (!waiting) waitingSince = 0L
            else {
                if (waitingSince == 0L) waitingSince = android.os.SystemClock.elapsedRealtime()
                if (android.os.SystemClock.elapsedRealtime() - waitingSince >= if (firstFrame) 90_000 else 35_000) {
                    player.stop()
                    errorCallback("Le torrent ne fournit pas la vidéo assez vite. Recherche d’un autre lecteur.")
                    break
                }
            }
        }
    }
    val subtitleService = remember(context) { fr.nekotv.torrent.OpenSubtitlesService(context) }
    LaunchedEffect(player, subtitlesEnabled, anime?.id, episode?.id) {
        if (offlineFile || !subtitlesEnabled || source.language !in setOf("VF", "VOSTFR") ||
            source.subtitles.any { it.language in listOf("fr", "fra", "fre") } || anime == null) return@LaunchedEffect
        val options = subtitleService.findFrenchSubtitleOptions(anime.imdbId, anime.title, seasonNumber, episodeNumber)
        if (options.isEmpty()) return@LaunchedEffect
        // Laisse libVLC publier les pistes du flux avant de juger s'il en manque une française.
        delay(1_500)
        val hasFrenchTrack = player.textTracks().any { mediaLanguageTag(it.language) == "fr" }
        if (hasFrenchTrack) return@LaunchedEffect
        options.forEachIndexed { index, subtitle ->
            val url = prepared.routeId?.let { MediaProxy.url(it, subtitle.url) } ?: subtitle.url
            player.addSubtitle(url, select = index == 0 && source.language != "VF")
        }
    }
    // Pre-flight duration validation: reject short clips (ads / promos) before the player
    // starts, using the HLS manifest duration when it can be probed ahead of the first frame.
    LaunchedEffect(source, anime?.tag, live) {
        if (!live && !offlineFile && anime?.tag in listOf("Film", "Série")) {
            val ok = validateProgramDuration(source, anime?.tag, live)
            if (!ok) {
                durationRejected = true
                player.stop()
                errorCallback(programDurationIssue(anime?.tag, 0, live) ?: UNKNOWN_PROGRAM_ERROR)
            }
        }
    }
    SideEffect { (context as? MainActivity)?.pictureInPictureEligible = playing }
    val latestSegments = rememberUpdatedState(segments)
    val progressCallback = remember(player, advance) {
        { position: Long, duration: Long ->
            // The credits' start is kept with the progress: "watched" then follows the real end.
            val creditsAt = boundedSegment(latestSegments.value?.outro, duration, true)?.start ?: 0L
            onProgress(if (advance.triggered && duration > 0) duration else position, duration, creditsAt)
        }
    }
    var sleepRemaining by remember { mutableLongStateOf(0L) }
    var sleepExpired by remember { mutableStateOf(false) }
    var sleepMenu by remember { mutableStateOf(false) }
    var pairingMenu by remember { mutableStateOf(false) }
    var dimmed by remember { mutableStateOf(false) }
    val dimPreferences = remember(context) { context.getSharedPreferences("tvsama_settings", 0) }
    val autoDim by remember { mutableStateOf(dimPreferences.getBoolean("pause_dimming", true)) }
    BackHandler(!inPip && (sleepMenu || controlsVisible)) {
        when {
            sleepMenu -> sleepMenu = false
            else -> controller.hide()
        }
    }
    var pauseDimmed by remember(player) { mutableStateOf(false) }
    val pauseDimming = remember(player) { PauseDimming() }
    val activity = context as? MainActivity
    // Keep an open menu available long enough to choose a duration or scan its QR.
    LaunchedEffect(sleepMenu, pairingMenu) {
        snapshotFlow { activity?.lastInteraction ?: 0L }.collect {
            controller.showTimeoutMs = if (sleepMenu || pairingMenu) 0 else 8_000
            controller.touch()
        }
    }
    DisposableEffect(activity, player) {
        val wake: () -> Boolean = { pauseDimmed.also { if (it) pauseDimmed = false } }
        activity?.wakePausedScreen = wake
        onDispose { activity?.let { if (it.wakePausedScreen === wake) it.wakePausedScreen = null } }
    }
    LaunchedEffect(player, autoDim, inPip) {
        pauseDimmed = false
        // Any input wakes a dimmed pause at once; the loop below only decides when to dim again.
        launch { snapshotFlow { activity?.lastInteraction ?: 0L }.collect { pauseDimmed = false } }
        while (true) {
            val paused = !player.playWhenReady && player.playbackState == VlcEngine.STATE_READY
            pauseDimmed = pauseDimming.shouldDim(paused, autoDim && !inPip, activity?.lastInteraction ?: 0L)
            delay(250)
        }
    }
    fun setSleep(minutes: Int) {
        timer.configure(minutes)
        sleepDeadline = timer.begin()
        sleepExpired = false
        dimmed = false
        sleepMenu = false
    }
    LaunchedEffect(player) {
        for (command in RemoteLink.playerCommands) {
            if (activity?.notifyPlayerInteraction() == true) continue
            when (command.action) {
                "toggle" -> {
                    if (player.playWhenReady) player.pause()
                    else {
                        if (timer.expired()) { sleepDeadline = timer.restart(); sleepExpired = false; dimmed = false }
                        player.play()
                    }
                }
                "seek", "seek_by" -> {
                    val duration = player.duration
                    val requested = if (command.action == "seek_by") player.currentPosition + command.position else command.position
                    player.seekTo(requested.coerceIn(0, duration.takeIf { it > 0 } ?: Long.MAX_VALUE))
                }
                "sleep" -> setSleep(command.sleepMinutes())
            }
        }
    }
    LaunchedEffect(player, sleepDeadline) {
        if (sleepDeadline == 0L) return@LaunchedEffect
        while (System.currentTimeMillis() < sleepDeadline) {
            sleepRemaining = sleepDeadline - System.currentTimeMillis()
            delay(minOf(1_000L, sleepRemaining.coerceAtLeast(1)))
        }
        sleepRemaining = 0
        player.pause()
        sleepExpired = true
        dimmed = true
    }
    LaunchedEffect(player, subtitlesEnabled) {
        if (!subtitlesEnabled) { delay(800); player.disableText() }
    }
    LaunchedEffect(player) {
        var watchedMs = 0L
        var lastTick = android.os.SystemClock.elapsedRealtime()
        var confirmed = false
        while (true) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (!confirmed && firstFrame && player.isPlaying && !live && anime?.tag in listOf("Film", "Série")) {
                watchedMs += (now - lastTick).coerceIn(0L, 500L)
                if (watchedMs >= 90_000) {
                    StreamFlixProviderManager.getInstance().confirmProgramPlayback(source, player.duration)
                    playbackSampleConfirmed = true
                    confirmed = true
                }
            }
            lastTick = now
            val visible = controller.isFullyVisible
            if (controlsVisible != visible) {
                controlsVisible = visible
                controlsCallback(visible)
            }
            val current = player.currentPosition
            // Shown to the second while the controls are hidden: each change recomposes the player screen.
            position = PlayerTicks.displayed(current, position, controller.isFullyVisible)
            playbackDuration = player.duration
            if (!prefetched && player.isPlaying && current >= 10_000 && player.totalBufferedDuration >= 15_000 &&
                prefetchCallback != null && PlaybackCache.canPrefetch(context)) {
                prefetched = true
                prefetchCallback?.invoke()
            }
            val playingNow = player.isPlaying
            val hasNext = autoNextCallback != null && !isMovie && !live && !timer.expired() && !sleepExpired
            fun startNext() {
                // Stop the old stream and record the episode as completed before resolving the next one.
                if (!advance.claim(playbackDuration, playbackDuration, null, eligible = true)) return
                player.pause(); player.seekTo(playbackDuration)
                progressCallback(playbackDuration, playbackDuration)
                autoNextCallback?.invoke()
            }
            val outcome = if (live || inPip) SegmentCountdown.Outcome.None
                else countdown.update(current, playbackDuration, segments.skipSegments(playbackDuration), hasNext,
                    boundedSegment(segments?.postCredits, playbackDuration, true))
            countdownPrompt = countdown.prompt
            when (outcome) {
                SegmentCountdown.Outcome.Prefetch -> prefetchCallback?.invoke()
                SegmentCountdown.Outcome.NextEpisode -> if (playingNow) startNext()
                is SegmentCountdown.Outcome.Seek -> player.seekTo(outcome.to)
                SegmentCountdown.Outcome.None -> {}
            }
            // Without a known outro, the next episode still starts when the file ends.
            if (hasNext && playingNow && playbackDuration > 0 && current >= playbackDuration) startNext()
            RemoteLink.playback = RemotePlayback(title, current.coerceAtLeast(0), playbackDuration.coerceAtLeast(0),
                playing, previousCallback != null, nextCallback != null, anime, episode, source.language,
                sleepLeft = if (sleepDeadline > 0L) (sleepDeadline - System.currentTimeMillis()).coerceAtLeast(0) else 0)
            RemoteLink.playingUrl = source.url
            // Finer steps while a skip is near: it lands on the segment's start, not after it.
            delay(if (countdownPrompt != null) 100 else 250)
        }
    }
    DisposableEffect(player, lifecycle) {
        var errorReported = false
        var networkRetries = 0
        var pendingAutoplay = initialSleepDeadline == 0L || initialSleepDeadline > System.currentTimeMillis()
        var durationChecked = live || offlineFile || anime?.tag !in listOf("Film", "Série")
        var languageChecked = live || offlineFile || source.language !in listOf("VF", "VOSTFR", "VO")
        val retryTimer = javax.swing.Timer(0, null).apply { isRepeats = false }
        fun rejectBadDuration(duration: Long): Boolean {
            if (offlineFile) return false
            if (durationRejected) return true
            val issue = programDurationIssue(anime?.tag, duration, live) ?: return false
            durationRejected = true
            player.stop()
            errorCallback(issue)
            return true
        }
        val listener = object : VlcEngine.Listener {
            override fun onFirstFrame() { firstFrame = true }

            override fun onTracksChanged() {
                if (languageChecked) return
                val audio = player.audioTracks()
                val declaredAudio = audio.mapNotNull { it.language?.takeIf(String::isNotBlank) }
                if (declaredAudio.isEmpty()) return
                languageChecked = true
                if (source.provider == "Torrentio" || source.provider == "Local Torrent")
                    (fr.nekotv.torrent.TorrentTrackVerdicts.infoHash(source.url) ?: fr.nekotv.torrent.TorrentTrackVerdicts.infoHash(source.serverId))
                    ?.let { hash ->
                        val subtitleLanguages = player.textTracks().mapNotNull { it.language?.takeIf(String::isNotBlank) }
                        fr.nekotv.torrent.TorrentTrackVerdicts.record(hash, declaredAudio, subtitleLanguages)
                        crashLog("Torrentio", "Pistes réelles $hash : audio=${declaredAudio.distinct()} sous-titres=${subtitleLanguages.distinct()}", null)
                    }
                // A server name is only a hint. If the stream declares its audio languages
                // and none matches the chosen version, the source is mislabelled: never play it.
                if (!audioMatchesRequested(source.language, source.originalLanguage, declaredAudio)) {
                    if (!errorReported) {
                        errorReported = true
                        player.stop()
                        errorCallback(LANGUAGE_MISMATCH_ERROR)
                    }
                    return
                }
                val wantsFrench = source.language == "VF"
                val original = mediaLanguageTag(source.originalLanguage)
                    ?.takeIf { it != "fr" || source.language == "VO" }
                    ?: probableOriginalAudio(declaredAudio, anime).takeIf { !wantsFrench }
                fun matches(language: String?): Boolean {
                    val tag = mediaLanguageTag(language) ?: return false
                    return if (wantsFrench) tag == "fr" else original?.let { tag == it } ?: (tag != "fr")
                }
                // Force the confirmed track instead of relying on language scoring alone.
                audio.firstOrNull { matches(it.language) }?.takeIf { !it.selected }?.let { player.selectAudio(it.id) }
                if (subtitlesEnabled && source.language != "VF") player.textTracks()
                    .firstOrNull { mediaLanguageTag(it.language) == "fr" }?.takeIf { !it.selected }?.let { player.selectText(it.id) }
            }

            override fun onError(message: String) {
                if (errorReported) return
                val http = prepared.routeId?.let { MediaProxy.lastHttpError(it) }
                if (!offlineFile && http == null && networkRetries < 3) {
                    networkRetries++
                    retryTimer.initialDelay = (2_000 * networkRetries)
                    retryTimer.actionListeners.forEach(retryTimer::removeActionListener)
                    retryTimer.addActionListener { player.prepare() }
                    retryTimer.restart()
                    return
                }
                errorReported = true
                errorCallback(if (http != null) "Le serveur vidéo répond HTTP $http. Recherche d’un autre lecteur."
                    else "Ce serveur ne peut pas être lu ($message). Essayez un autre serveur.")
            }

            override fun onStateChanged(state: Int) {
                playing = player.isPlaying
                buffering = state == VlcEngine.STATE_BUFFERING
                if (state == VlcEngine.STATE_READY) networkRetries = 0
                if (state == VlcEngine.STATE_READY && !durationChecked && player.duration > 0) {
                    durationChecked = true
                    if (rejectBadDuration(player.duration)) return
                    durationApproved = player.duration >= 90_000L
                    player.playWhenReady = pendingAutoplay && !timer.expired()
                }
                if (state == VlcEngine.STATE_ENDED && !timer.expired() && !advance.triggered) {
                    if (rejectBadDuration(player.currentPosition)) return
                    if (live) castMessage = "La diffusion est terminée."
                    else { progressCallback(player.duration.coerceAtLeast(0), player.duration.coerceAtLeast(0)); endedCallback() }
                }
            }

            override fun onLength(length: Long) {
                if (!live && anime?.tag in listOf("Film", "Série")) {
                    if (length > 0 && rejectBadDuration(length)) return
                    if (!durationChecked && length > 0 && player.playbackState == VlcEngine.STATE_READY) onStateChanged(VlcEngine.STATE_READY)
                    else if (durationChecked) durationApproved = length >= 90_000L
                }
            }

            override fun onIsPlayingChanged(playing2: Boolean) { playing = playing2; if (playing2) buffering = false }

            override fun onVideoSize(width: Int, height: Int) { qualityCallback(actualQuality(width, height)) }
        }
        player.addListener(listener)
        // libVLC ne sait pas ouvrir sans lire : la durée est vérifiée sur un démarrage en pause.
        player.playWhenReady = durationChecked && pendingAutoplay
        player.prepare()
        if (!durationChecked) {
            // Tant que la durée n'est pas validée, la lecture reste en attente (comme Media3 en STATE_READY).
        }
        var resumeOnStart = false
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                resumeOnStart = player.playWhenReady || (!durationChecked && pendingAutoplay)
                pendingAutoplay = false
                if (playbackSampleConfirmed || live || anime?.tag !in listOf("Film", "Série"))
                    progressCallback(player.currentPosition.coerceAtLeast(0), player.duration.coerceAtLeast(0))
                player.pause()
            } else if (event == Lifecycle.Event.ON_START && resumeOnStart && !durationRejected && !timer.expired()) {
                pendingAutoplay = true
                if (durationChecked) player.play()
            }
        }
        lifecycle.addObserver(observer)
        val volumeListener: (Int, Boolean) -> Unit = { level, _ -> player.volume = desktopVolumePercent(level) }
        android.desktop.DesktopRuntime.volumeListeners.add(volumeListener)
        onDispose {
            if (!durationRejected) progressCallback(player.currentPosition.coerceAtLeast(0), player.duration.coerceAtLeast(0))
            lifecycle.removeObserver(observer)
            retryTimer.stop()
            android.desktop.DesktopRuntime.volumeListeners.remove(volumeListener)
            player.removeListener(listener)
            (context as? MainActivity)?.pictureInPictureEligible = false
            RemoteLink.playback = RemotePlayback(); RemoteLink.playingUrl = ""
            player.release()
            prepared.routeId?.let(MediaProxy::unregister)
        }
    }
    LaunchedEffect(player) {
        while (true) {
            delay(3000)
            if (!playbackSampleConfirmed && !live && anime?.tag in listOf("Film", "Série")) continue
            progressCallback(player.currentPosition.coerceAtLeast(0), player.duration.coerceAtLeast(0))
        }
    }
    LaunchedEffect(inPip) { controller.enabled = !inPip; if (inPip) controller.hide() }
    var composeHasFocus by remember { mutableStateOf(false) }
    Box(modifier.background(Color.Black).onFocusChanged { composeHasFocus = it.hasFocus }) {
        DesktopPlayerView(player, controller, position, playbackDuration, playing, buffering,
            segments.skipSegments(playbackDuration), subtitlesAvailable = source.subtitles.isNotEmpty(),
            onPrevious = previousCallback, onNext = nextCallback, phone = phone, modifier = Modifier.fillMaxSize())
        val showTitle = controlsVisible && !inPip && !live && anime != null && anime.tag in listOf("Série", "Film")
        val topButtons: @Composable RowScope.() -> Unit = {
            Action("Retour", onClick = onBack)
            Box {
                IconAction(R.drawable.ic_sleep_timer, "Minuterie de veille") { sleepMenu = true }
                androidx.compose.material3.DropdownMenu(expanded = sleepMenu, onDismissRequest = { sleepMenu = false }) {
                    SleepTimer.options.forEach { minutes ->
                        androidx.compose.material3.DropdownMenuItem(text = { Text(if (minutes < 60) "$minutes min" else "${minutes / 60} h${if (minutes % 60 != 0) " ${minutes % 60} min" else ""}") }, onClick = { setSleep(minutes) })
                    }
                    androidx.compose.material3.DropdownMenuItem(text = { Text("Désactiver") }, onClick = { setSleep(0) })
                }
            }
            if (sleepDeadline > 0L && sleepRemaining > 0L) {
                Text(
                    text = "${(sleepRemaining / 60_000L) + 1} min",
                    color = Color.White,
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
            }
            CastRouteButton(Modifier.size(48.dp), onDialogVisibilityChange = { pairingMenu = it })
            if (context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
                androidx.compose.material3.IconButton(onClick = { (context as? android.app.Activity)?.enterPictureInPictureMode(android.app.PictureInPictureParams.Builder().setAspectRatio(android.util.Rational(16, 9)).build()) }) {
                    androidx.compose.material3.Icon(painterResource(R.drawable.ic_pip), contentDescription = "Image dans l’image", tint = Color.White)
                }
            }
            Action(if (isFullscreen) "×" else "⛶") { onToggleFullscreen() }
        }
        @Composable
        fun PlayerTitle(modifier: Modifier) {
            val shown = anime ?: return
            Column(modifier) {
                Text(shown.title, color = Color.White, style = (if (phone) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge).copy(
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                    shadow = androidx.compose.ui.graphics.Shadow(Color.Black, blurRadius = 4f)), maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                episode?.takeIf { shown.tag == "Série" }?.let { current ->
                    Text("S${current.seasonNumber} · E${current.number} · ${episodeDisplayTitle(current)}", color = Color.LightGray,
                        style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
        }
        if (controlsVisible && !inPip) {
            if (phone) {
                val roomy = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 560
                Column(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (roomy) Row(verticalAlignment = Alignment.Top) {
                        if (showTitle) PlayerTitle(Modifier.weight(1f).padding(top = 4.dp, end = 12.dp)) else Spacer(Modifier.weight(1f))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), content = topButtons)
                    } else {
                        if (showTitle) PlayerTitle(Modifier.fillMaxWidth())
                        Row(Modifier.fillMaxWidth().wheelHorizontalScroll(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), content = topButtons)
                    }
                }
            } else {
                Row(Modifier.align(Alignment.TopEnd).fillMaxWidth(if (showTitle) .55f else 1f).padding(14.dp)
                    .wheelHorizontalScroll(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), content = topButtons)
                if (showTitle) PlayerTitle(Modifier.align(Alignment.TopStart).padding(20.dp).fillMaxWidth(.42f))
            }
        }
        val nextPrompt = !inPip && !isMovie && !live && nextCallback != null && countdownPrompt?.nextEpisode != true && showNextEpisodePrompt(position, playbackDuration, segments?.outro, segments?.postCredits)
        val nextFocus = remember { androidx.compose.ui.focus.FocusRequester() }
        LaunchedEffect(nextPrompt, episode?.id) {
            if (nextPrompt && context.isTelevision()) {
                withFrameNanos { }
                runCatching { nextFocus.requestFocus() }
            }
        }
        if (nextPrompt) {
            val outroStart = boundedSegment(segments?.outro, playbackDuration, true)?.start
            val endPoint = outroStart ?: playbackDuration
            val remainingSecs = ((endPoint - position) / 1_000L).coerceAtLeast(0L)
            val label = if (remainingSecs <= 120L) "Épisode suivant · ${remainingSecs}s" else "Épisode suivant"
            Action(label, Modifier.align(Alignment.BottomEnd)
                .padding(end = 20.dp, bottom = if (controlsVisible) 92.dp else 24.dp)
                .then(Modifier.focusRequester(nextFocus)).background(Color.Black), primary = true) { nextCallback?.invoke() }
        }
        val countdownFocus = remember { androidx.compose.ui.focus.FocusRequester() }
        val shownCountdown = countdownPrompt.takeIf { !inPip }
        LaunchedEffect(shownCountdown?.segment?.range?.start) {
            if (shownCountdown != null && context.isTelevision()) { withFrameNanos { }; runCatching { countdownFocus.requestFocus() } }
        }
        if (shownCountdown != null) Column(Modifier.align(Alignment.BottomStart)
            .padding(start = 16.dp, bottom = if (controlsVisible) 88.dp else 20.dp)
            .background(Color.Black.copy(alpha = .72f), RoundedCornerShape(12.dp)).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(countdownLabel(shownCountdown), color = Color.White, style = MaterialTheme.typography.titleSmall)
            Action("Ne pas passer", Modifier.focusRequester(countdownFocus)) { countdown.decline(); countdownPrompt = null }
        }
        val activeSegment = segments.skipSegments(playbackDuration)
            .firstOrNull { part -> position >= part.range.start && position < part.range.end }
        if (!inPip && activeSegment != null && shownCountdown == null) {
            val segment = activeSegment.range
            Action(activeSegment.label, Modifier.align(Alignment.BottomStart)
                .padding(start = 16.dp, bottom = if (controlsVisible) 88.dp else 20.dp)
                .background(Color.Black.copy(alpha = .6f))) {
                val target = if (activeSegment.ending) boundedSegment(segments?.postCredits, playbackDuration, true)
                    ?.takeIf { segment.start < it.start }?.start ?: segment.end else segment.end
                player.seekTo(target)
            }
        }
        // Opaque veil: the paused video and source controls must not remain visible.
        if (pauseDimmed && !dimmed && !inPip) Box(Modifier.fillMaxSize().background(Color.Black))
        if (dimmed && !inPip) Column(
            Modifier.fillMaxSize().background(Color.Black),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text("Minuteur terminé", color = Color.White)
            Action("Reprendre la lecture") {
                sleepDeadline = timer.restart(); sleepExpired = false; dimmed = false
                player.play()
            }
        }
        castMessage?.let { Text(it, color = Color.White, modifier = Modifier.align(Alignment.TopCenter).background(Color.Black).padding(16.dp)) }
    }
}

/** Volume de l'application (0–15, comme le flux musique d'Android) en pourcentage libVLC. */
internal fun desktopVolumePercent(level: Int = android.desktop.DesktopRuntime.volume()): Int = (level * 100 / 15).coerceIn(0, 100)
