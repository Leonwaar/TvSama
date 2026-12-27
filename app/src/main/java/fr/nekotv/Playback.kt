package fr.nekotv

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.MediaSeekOptions
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.cast.MediaTrack
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.common.images.WebImage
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

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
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
    var casting by remember(source) { mutableStateOf(false) }
    var playing by remember(source) { mutableStateOf(false) }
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
    val castContext = remember(context) { castContextOrNull(context) }
    val loadStartedAt = remember(source) { android.os.SystemClock.elapsedRealtime() }
    val timer = remember(context) { SleepTimer(context) }
    // A new lecture starts a fresh countdown using the choice saved in Settings.
    // This also clears an expired deadline when the timer was left enabled.
    val initialSleepDeadline = remember(source) { timer.restart() }
    var sleepDeadline by remember(source) { mutableLongStateOf(initialSleepDeadline) }
    val playerResult = remember(source) {
        var allocated: ExoPlayer? = null
        try {
            // A local torrent URL identifies a live session, not a persistent cache entry.
            val dataSource = when {
                // DefaultDataSource reads the saved subtitles (file://), the store serves the video.
                source.provider == "Téléchargement" -> androidx.media3.datasource.DefaultDataSource.Factory(context, PlaybackCache.offlineFactory(context))
                source.provider == "Torrent hors ligne" -> androidx.media3.datasource.DefaultDataSource.Factory(context)
                live || source.provider == "Local Torrent" -> MediaNetwork.factory(source)
                else -> PlaybackCache.factory(context, source)
            }
            val leveling = context.getSharedPreferences("tvsama_settings", 0).getBoolean("audio_boost", true)
            ExoPlayer.Builder(context, object : androidx.media3.exoplayer.DefaultRenderersFactory(context) {
                // Software volume leveller in the PCM chain: works on every device (the platform
                // effects were skipped on 1–2 GB projectors and their expander lowered dialogue).
                override fun buildAudioSink(context: android.content.Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean) =
                    androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
                        .setAudioProcessors(arrayOf(AudioLevelerProcessor(leveling)))
                        .setEnableFloatOutput(enableFloatOutput)
                        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                        .build()
            }
                .setEnableDecoderFallback(true)
                .setExtensionRendererMode(androidx.media3.exoplayer.DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON))
                .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource))
                // Symmetric -15 / +15 buttons (Media3 defaults to 5 s back and 15 s forward).
                .setSeekBackIncrementMs(PLAYER_SEEK_STEP_MS).setSeekForwardIncrementMs(PLAYER_SEEK_STEP_MS).apply {
                if (live) setLoadControl(androidx.media3.exoplayer.DefaultLoadControl.Builder()
                    .setBufferDurationsMs(2_000, 10_000, 500, 1_000)
                    .setPrioritizeTimeOverSizeThresholds(true).build())
                // Sized to the device (PlayerBuffers): 1–2 GB projectors keep 30 s capped at 32 MB,
                // where an unbounded 1080p buffer starved the UI and the decoder.
                else PlayerBuffers.plan(PlayerBuffers.totalMemory(context), LowResourceDevice.isLowResource(context),
                    torrent = source.provider == "Local Torrent").let { plan ->
                    setLoadControl(androidx.media3.exoplayer.DefaultLoadControl.Builder()
                        .setBufferDurationsMs(plan.minMs, plan.maxMs, plan.playbackMs, plan.rebufferMs)
                        .setTargetBufferBytes(plan.bytes)
                        .setPrioritizeTimeOverSizeThresholds(false).build())
                }
            }.build().also { allocated = it }.apply {
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setPreferredAudioLanguages(*preferredAudioLanguages(source))
                    // VF: a French dub needs no full subtitles. Multi-audio releases flag their
                    // full French track as default; only forced (signs/songs) subtitles stay.
                    .setPreferredTextLanguage(if (source.language == "VF") null else "fr")
                    .setIgnoredTextSelectionFlags(if (source.language == "VF") C.SELECTION_FLAG_DEFAULT else 0)
                    .setSelectUndeterminedTextLanguage(false).build()
                setAudioAttributes(androidx.media3.common.AudioAttributes.DEFAULT, true)
                volume = 1f
                setHandleAudioBecomingNoisy(true)
                // Keeps Wi-Fi awake in picture-in-picture or with the phone screen off.
                if (!offlineFile) setWakeMode(C.WAKE_MODE_NETWORK)
                setMediaItem(MediaItem.Builder().setUri(source.url).apply {
                    setMediaMetadata(androidx.media3.common.MediaMetadata.Builder().setTitle(title)
                        .apply { if (poster.startsWith("https://")) setArtworkUri(Uri.parse(poster)) }.build())
                    source.contentType()?.let { setMimeType(it) }
                    setSubtitleConfigurations(source.subtitles.map { subtitle ->
                        MediaItem.SubtitleConfiguration.Builder(Uri.parse(subtitle.url))
                            .setMimeType(subtitle.mimeType).setLanguage(subtitle.language).setLabel(subtitle.label)
                            .setSelectionFlags(if (subtitle.language == "fr" && subtitlesEnabled) C.SELECTION_FLAG_DEFAULT else 0).build()
                    })
                }.build())
                if (live) seekToDefaultPosition() else seekTo(resumeAt.coerceAtLeast(0))
            }.let { Result.success(it) }
        } catch (error: Exception) {
            allocated?.release()
            Result.failure(error)
        }
    }
    val player = playerResult.getOrNull()
    if (player == null) {
        LaunchedEffect(source) { errorCallback("Impossible d’initialiser le lecteur. Réessayez ou choisissez un autre serveur.") }
        Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) { Text("Lecture indisponible", color = Color.White) }
        return
    }
    if (source.provider == "Local Torrent") LaunchedEffect(player) {
        var waitingSince = 0L
        while (true) {
            delay(1_000)
            val waiting = player.playbackState == Player.STATE_BUFFERING &&
                (player.playWhenReady || (!firstFrame && !durationApproved))
            if (!waiting) waitingSince = 0L
            else {
                if (waitingSince == 0L) waitingSince = android.os.SystemClock.elapsedRealtime()
                // Before the first image a dead torrent is abandoned quickly; once playing, a seek may
                // legitimately wait for new peers and must not restart the film elsewhere.
                if (android.os.SystemClock.elapsedRealtime() - waitingSince >= if (firstFrame) 90_000 else 35_000) {
                    // shortcut: a slow but viable torrent may be skipped; use measured peer throughput when available.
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
        if (BuildConfig.DEBUG) android.util.Log.d("TvSamaSubtitle", "${options.size} piste(s) françaises pour ${anime.title} (${source.provider})")
        if (options.isEmpty()) return@LaunchedEffect
        val hasFrenchTrack = player.currentTracks.groups.any { group ->
            group.type == C.TRACK_TYPE_TEXT && (0 until group.length).any { index ->
                group.getTrackFormat(index).language in listOf("fr", "fra", "fre")
            }
        }
        if (hasFrenchTrack) return@LaunchedEffect
        val current = player.currentMediaItem ?: return@LaunchedEffect
        val position = player.currentPosition.coerceAtLeast(0)
        val wasPlaying = player.playWhenReady
        val configs = source.subtitles.map { subtitle ->
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(subtitle.url))
                .setMimeType(subtitle.mimeType).setLanguage(subtitle.language).setLabel(subtitle.label).build()
        } + options.mapIndexed { index, subtitle ->
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(subtitle.url))
                .setMimeType(subtitle.mimeType).setLanguage("fr").setLabel(subtitle.label)
                .setSelectionFlags(if (index == 0) C.SELECTION_FLAG_DEFAULT else 0).build()
        }
        // shortcut: Media3 reloads the item to add a sidecar, replace with a dynamic subtitle source if it causes visible rebuffering.
        player.replaceMediaItem(player.currentMediaItemIndex, current.buildUpon().setSubtitleConfigurations(configs).build())
        if (BuildConfig.DEBUG) android.util.Log.d("TvSamaSubtitle", "Pistes ajoutées au bouton CC : ${configs.size}")
        player.prepare()
        player.seekTo(position)
        player.playWhenReady = wasPlaying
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
    SideEffect { (context as? MainActivity)?.pictureInPictureEligible = playing && !casting }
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
    var autoDim by remember { mutableStateOf(dimPreferences.getBoolean("pause_dimming", true)) }
    var playerView by remember(player) { mutableStateOf<PlayerView?>(null) }
    BackHandler(!inPip && (sleepMenu || controlsVisible)) {
        when {
            sleepMenu -> sleepMenu = false
            else -> playerView?.hideController()
        }
    }
    var pauseDimmed by remember(player) { mutableStateOf(false) }
    val pauseDimming = remember(player) { PauseDimming() }
    val activity = context as? MainActivity
    // Restart the deadline on user input, never on playback-position updates.
    // Keep an open menu available long enough to choose a duration or scan its QR.
    // Input is observed in an effect: read here, every key press recomposed the whole player.
    FocusOnOpen(playerView)
    LaunchedEffect(playerView, sleepMenu, pairingMenu) {
        snapshotFlow { activity?.lastInteraction ?: 0L }.collect {
            playerView?.controllerShowTimeoutMs = if (sleepMenu || pairingMenu) 0 else 8_000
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
            val remote = castContext?.sessionManager?.currentCastSession?.remoteMediaClient
            val paused = if (casting) remote?.isPaused == true else !player.playWhenReady && player.playbackState == Player.STATE_READY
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
            val remote = castContext?.sessionManager?.currentCastSession?.remoteMediaClient
                ?.takeIf { casting && it.mediaInfo?.contentId == source.url }
            // A disconnected Cast session must not start a second, local audio stream.
            if (casting && remote == null) continue
            when (command.action) {
                "toggle" -> {
                    val isPlaying = remote?.isPlaying ?: player.playWhenReady
                    if (isPlaying) {
                        if (remote != null) remote.pause() else player.pause()
                    } else {
                        if (timer.expired()) { sleepDeadline = timer.restart(); sleepExpired = false; dimmed = false }
                        if (remote != null) remote.play() else player.play()
                    }
                }
                "seek", "seek_by" -> {
                    val duration = remote?.streamDuration ?: player.duration
                    val requested = if (command.action == "seek_by") (remote?.approximateStreamPosition ?: player.currentPosition) + command.position else command.position
                    val target = requested.coerceIn(0, duration.takeIf { it > 0 } ?: Long.MAX_VALUE)
                    if (remote != null) remote.seek(MediaSeekOptions.Builder().setPosition(target).build())
                    else player.seekTo(target)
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
        castContext?.sessionManager?.currentCastSession?.remoteMediaClient?.pause()
        sleepExpired = true
        dimmed = true
    }
    val darkened = dimmed || pauseDimmed
    DisposableEffect(darkened, context) {
        val window = (context as? android.app.Activity)?.window
        val previous = window?.attributes?.screenBrightness ?: -1f
        // Force the lowest brightness supported by the window while dimmed.
        if (darkened && window != null) window.attributes = window.attributes.apply { screenBrightness = 0f }
        onDispose { if (darkened && window != null) window.attributes = window.attributes.apply { screenBrightness = previous } }
    }
    LaunchedEffect(player, subtitlesEnabled, casting) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !subtitlesEnabled).build()
        if (casting) castContext?.sessionManager?.currentCastSession?.remoteMediaClient
            ?.takeIf { it.mediaInfo?.contentId == source.url }?.setActiveMediaTracks(
                if (subtitlesEnabled && source.language == "VOSTFR" && source.subtitles.isNotEmpty()) longArrayOf(1) else longArrayOf())
    }
    LaunchedEffect(player, casting) {
        var watchedMs = 0L
        var lastTick = android.os.SystemClock.elapsedRealtime()
        var confirmed = false
        while (true) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (!confirmed && !casting && firstFrame && player.isPlaying && !live && anime?.tag in listOf("Film", "Série")) {
                watchedMs += (now - lastTick).coerceIn(0L, 500L)
                if (watchedMs >= 90_000) {
                    StreamFlixProviderManager.getInstance().confirmProgramPlayback(source, player.duration)
                    playbackSampleConfirmed = true
                    confirmed = true
                }
            }
            lastTick = now
            // Keep the Compose toolbar in sync with Media3's actual state,
            // including the intermediate states of its hide/show animations.
            // Reuse the existing player ticker rather than start another timer.
            val visible = playerView?.isControllerFullyVisible == true
            if (controlsVisible != visible) {
                controlsVisible = visible
                controlsCallback(visible)
            }
            val remote = castContext?.sessionManager?.currentCastSession?.remoteMediaClient
            if (casting && remote?.mediaInfo?.contentId == source.url) {
                position = remote.approximateStreamPosition
                playbackDuration = remote.streamDuration
            } else {
                position = player.currentPosition
                playbackDuration = player.duration
            }
            if (!prefetched && !casting && player.isPlaying && position >= 10_000 && player.totalBufferedDuration >= 15_000 &&
                prefetchCallback != null && PlaybackCache.canPrefetch(context)) {
                prefetched = true
                prefetchCallback?.invoke()
            }
            val playingNow = if (casting) remote?.isPlaying == true else player.isPlaying
            val hasNext = autoNextCallback != null && !isMovie && !live && !timer.expired() && !sleepExpired
            fun startNext() {
                // Stop the old stream and record the episode as completed before resolving the next one.
                if (!advance.claim(playbackDuration, playbackDuration, null, eligible = true)) return
                if (casting) remote?.pause() else { player.pause(); player.seekTo(playbackDuration) }
                progressCallback(playbackDuration, playbackDuration)
                autoNextCallback?.invoke()
            }
            val outcome = if (live || inPip) SegmentCountdown.Outcome.None
                else countdown.update(position, playbackDuration, segments.skipSegments(playbackDuration), hasNext,
                    boundedSegment(segments?.postCredits, playbackDuration, true))
            countdownPrompt = countdown.prompt
            when (outcome) {
                SegmentCountdown.Outcome.Prefetch -> if (!casting) prefetchCallback?.invoke()
                SegmentCountdown.Outcome.NextEpisode -> if (playingNow) startNext()
                is SegmentCountdown.Outcome.Seek -> if (casting) remote?.seek(MediaSeekOptions.Builder().setPosition(outcome.to).build())
                    else player.seekTo(outcome.to)
                SegmentCountdown.Outcome.None -> {}
            }
            // Without a known outro, the next episode still starts when the file ends.
            if (hasNext && playingNow && playbackDuration > 0 && position >= playbackDuration) startNext()
            RemoteLink.playback = RemotePlayback(title, position.coerceAtLeast(0), playbackDuration.coerceAtLeast(0),
                if (casting) remote?.isPlaying == true else playing, previousCallback != null, nextCallback != null, anime, episode, source.language,
                sleepLeft = if (sleepDeadline > 0L) (sleepDeadline - System.currentTimeMillis()).coerceAtLeast(0) else 0)
            RemoteLink.playingUrl = source.url
            // Finer steps while a skip is near: it lands on the segment's start, not after it.
            delay(if (countdownPrompt != null) 100 else 250)
        }
    }
    DisposableEffect(player, lifecycle) {
        val mediaSession = androidx.media3.session.MediaSession.Builder(context, player)
            .setCallback(object : androidx.media3.session.MediaSession.Callback {
                override fun onPlayerCommandRequest(session: androidx.media3.session.MediaSession,
                    controller: androidx.media3.session.MediaSession.ControllerInfo, command: Int): Int {
                        if (command in setOf(Player.COMMAND_PLAY_PAUSE, Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                            Player.COMMAND_SEEK_BACK, Player.COMMAND_SEEK_FORWARD)) {
                        if (activity?.notifyPlayerInteraction() == true) return androidx.media3.session.SessionResult.RESULT_ERROR_INVALID_STATE
                        if (command == Player.COMMAND_PLAY_PAUSE && sleepExpired) {
                            sleepDeadline = timer.restart(); sleepExpired = false; dimmed = false
                        }
                    }
                    return androidx.media3.session.SessionResult.RESULT_SUCCESS
                }
            }).build()
        var errorReported = false
        // Phones lose the network for a few seconds (Wi-Fi ↔ 4G, tunnel, screen off): retry the
        // same source at the same position before giving up on it.
        var networkRetries = 0
        val retryHandler = android.os.Handler(android.os.Looper.getMainLooper())
        var liveWindowRecoveries = 0
        var lastLiveWindowRecovery = 0L
        var pendingAutoplay = initialSleepDeadline == 0L || initialSleepDeadline > System.currentTimeMillis()
        var durationChecked = live || offlineFile || anime?.tag !in listOf("Film", "Série")
        var languageChecked = live || offlineFile || casting || source.language !in listOf("VF", "VOSTFR", "VO")
        fun rejectBadDuration(duration: Long): Boolean {
            if (offlineFile) return false
            if (durationRejected) return true
            val issue = programDurationIssue(anime?.tag, duration, live) ?: return false
            durationRejected = true
            player.stop()
            errorCallback(issue)
            return true
        }
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                firstFrame = true
                if (BuildConfig.DEBUG) android.util.Log.d("TvSamaPlayer", "Première image ${source.provider} : ${android.os.SystemClock.elapsedRealtime() - loadStartedAt} ms ; ${player.videoFormat?.width}x${player.videoFormat?.height} ; audio ${player.audioFormat?.sampleMimeType.orEmpty()}")
            }

            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                if (BuildConfig.DEBUG) {
                    val selected = tracks.groups.flatMap { group -> (0 until group.length).filter(group::isTrackSelected).map { group.getTrackFormat(it) } }
                    android.util.Log.d("TvSamaPlayer", "Pistes actives ${source.provider} : ${selected.joinToString { "${it.sampleMimeType} ${it.language.orEmpty()} ${it.width}x${it.height}" }}")
                }
                if (languageChecked || casting) return
                val audioGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
                val declaredAudio = audioGroups.flatMap { group ->
                    (0 until group.length).mapNotNull { group.getTrackFormat(it).language?.takeIf(String::isNotBlank) }
                }
                if (declaredAudio.isEmpty()) return
                languageChecked = true
                if (source.provider == "Torrentio" || source.provider == "Local Torrent")
                    (fr.nekotv.torrent.TorrentTrackVerdicts.infoHash(source.url) ?: fr.nekotv.torrent.TorrentTrackVerdicts.infoHash(source.serverId))
                    ?.let { hash ->
                    val subtitleLanguages = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }.flatMap { group ->
                        (0 until group.length).mapNotNull { group.getTrackFormat(it).language?.takeIf(String::isNotBlank) }
                    }
                    fr.nekotv.torrent.TorrentTrackVerdicts.record(hash, declaredAudio, subtitleLanguages)
                    crashLog("Torrentio", "Pistes réelles $hash : audio=${declaredAudio.distinct()} sous-titres=${subtitleLanguages.distinct()}", null)
                }
                // A server name is only a hint. If the manifest declares its audio languages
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
                fun matchesAudio(format: androidx.media3.common.Format): Boolean {
                    val tag = mediaLanguageTag(format.language) ?: return false
                    return if (wantsFrench) tag == "fr" else original?.let { tag == it } ?: (tag != "fr")
                }
                val target = audioGroups.firstOrNull { group ->
                    (0 until group.length).any { matchesAudio(group.getTrackFormat(it)) }
                } ?: return
                val matching = (0 until target.length).filter { matchesAudio(target.getTrackFormat(it)) }
                if (matching.isEmpty()) return
                // Force the confirmed track instead of relying on language scoring alone.
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setOverrideForType(androidx.media3.common.TrackSelectionOverride(target.mediaTrackGroup, matching))
                    .build()
            }
            override fun onPlayerError(error: PlaybackException) {
                if (BuildConfig.DEBUG) android.util.Log.w("TvSamaPlayer", "Lecture ${source.provider} : ${error.errorCodeName} (${error.cause?.javaClass?.simpleName.orEmpty()})")
                if (live && error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (now - lastLiveWindowRecovery > 60_000) liveWindowRecoveries = 0
                    if (liveWindowRecoveries++ < 2) {
                        lastLiveWindowRecovery = now
                        val resume = player.playWhenReady && !casting && !timer.expired()
                        player.seekToDefaultPosition()
                        player.prepare()
                        player.playWhenReady = resume
                        return
                    }
                }
                if (errorReported) return
                if (!offlineFile && isTransientNetworkError(error.errorCode) && networkRetries < 3) {
                    networkRetries++
                    // prepare() keeps the position and the current play/pause state, so a video
                    // paused meanwhile (app sent to the background) does not start again.
                    retryHandler.postDelayed({ player.prepare() }, 2_000L * networkRetries)
                    return
                }
                errorReported = true
                val http = generateSequence<Throwable>(error) { it.cause }
                    .filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
                errorCallback(if (http != null) "Le serveur vidéo répond HTTP $http. Recherche d’un autre lecteur."
                    else "Ce serveur ne peut pas être lu (${error.errorCodeName}). Essayez un autre serveur.")
            }
            override fun onPlaybackStateChanged(state: Int) {
                playing = player.isPlaying
                if (state == Player.STATE_READY) networkRetries = 0
                if (state == Player.STATE_READY && !durationChecked) {
                    durationChecked = true
                    if (rejectBadDuration(player.duration)) return
                    durationApproved = player.duration >= 90_000L
                    player.playWhenReady = pendingAutoplay && !timer.expired()
                }
                if (state == Player.STATE_ENDED && !casting && !timer.expired() && !advance.triggered) {
                    if (rejectBadDuration(player.currentPosition)) return
                    if (live) castMessage = "La diffusion est terminée."
                    else { progressCallback(player.duration.coerceAtLeast(0), player.duration.coerceAtLeast(0)); endedCallback() }
                }
            }
            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                if (!live && anime?.tag in listOf("Film", "Série")) {
                    if (player.duration > 0 && rejectBadDuration(player.duration)) return
                    if (durationChecked && player.playbackState == Player.STATE_READY)
                        durationApproved = player.duration >= 90_000L
                }
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!durationChecked && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                    pendingAutoplay = playWhenReady
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                qualityCallback(actualQuality(videoSize.width, videoSize.height))
            }
        }
        player.addListener(listener)
        player.prepare()
        player.playWhenReady = durationChecked && pendingAutoplay
        var resumeOnStart = false
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                resumeOnStart = player.playWhenReady || (!durationChecked && pendingAutoplay)
                pendingAutoplay = false
                if (playbackSampleConfirmed || live || anime?.tag !in listOf("Film", "Série"))
                    progressCallback(player.currentPosition.coerceAtLeast(0), player.duration.coerceAtLeast(0))
                // A visible PiP activity remains STARTED; STOP means it was hidden or dismissed.
                player.pause()
            } else if (event == Lifecycle.Event.ON_START && resumeOnStart && !casting && !durationRejected && !timer.expired()) {
                pendingAutoplay = true
                if (durationChecked) player.play()
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            if (!durationRejected) progressCallback(player.currentPosition.coerceAtLeast(0), player.duration.coerceAtLeast(0))
            lifecycle.removeObserver(observer)
            retryHandler.removeCallbacksAndMessages(null)
            player.removeListener(listener)
            playerView?.takeIf { it.player === player }?.player = null
            (context as? MainActivity)?.pictureInPictureEligible = false
            RemoteLink.playback = RemotePlayback(); RemoteLink.playingUrl = ""
            mediaSession.release()
            player.release()
        }
    }
    DisposableEffect(player, castContext, durationApproved) {
        var active = true
        var trackedRemote: RemoteMediaClient? = null
        var lastRemotePosition = resumeAt.coerceAtLeast(0)
        var lastRemoteDuration = 0L
        var remoteFinished = false
        var remoteWantedPlayback = player.playWhenReady
        fun saveRemote() {
            trackedRemote?.let { remote ->
                if (remote.mediaInfo?.contentId == source.url) {
                    lastRemotePosition = remote.approximateStreamPosition.coerceAtLeast(0)
                    lastRemoteDuration = remote.streamDuration.coerceAtLeast(0)
                    when (remote.playerState) {
                        MediaStatus.PLAYER_STATE_PLAYING, MediaStatus.PLAYER_STATE_BUFFERING -> remoteWantedPlayback = true
                        MediaStatus.PLAYER_STATE_PAUSED -> remoteWantedPlayback = false
                        MediaStatus.PLAYER_STATE_IDLE -> if (remote.mediaStatus?.idleReason == MediaStatus.IDLE_REASON_FINISHED) remoteWantedPlayback = false
                    }
                    progressCallback(lastRemotePosition, lastRemoteDuration)
                }
            }
        }
        val remoteCallback = object : RemoteMediaClient.Callback() {
            override fun onStatusUpdated() {
                if (!active || !casting) return
                val remote = trackedRemote ?: return
                val status = remote.mediaStatus ?: return
                if (remote.mediaInfo?.contentId != source.url) return
                saveRemote()
                if (status.playerState == MediaStatus.PLAYER_STATE_IDLE && status.idleReason == MediaStatus.IDLE_REASON_FINISHED && !remoteFinished) {
                    remoteFinished = true
                    if (!timer.expired() && !advance.triggered) endedCallback()
                } else if (status.playerState == MediaStatus.PLAYER_STATE_IDLE && status.idleReason == MediaStatus.IDLE_REASON_ERROR) {
                    castMessage = "La télévision ne peut pas lire ce serveur. Choisissez une autre source."
                }
            }
        }
        fun track(remote: RemoteMediaClient) {
            if (trackedRemote === remote) return
            trackedRemote?.unregisterCallback(remoteCallback)
            trackedRemote = remote
            remote.registerCallback(remoteCallback)
        }
        fun resumeLocal() {
            if (!casting) return
            saveRemote()
            casting = false
            player.seekTo(lastRemotePosition)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) && remoteWantedPlayback && !timer.expired()) player.play()
        }
        fun sendTo(session: CastSession) {
            if (!durationApproved) {
                castMessage = "Vérification de la durée avant diffusion sur la télévision…"
                return
            }
            // The default receiver cannot attach arbitrary Referer/Cookie headers to requests.
            if (source.headers.isNotEmpty()) {
                castMessage = "Ce serveur exige des en-têtes privés et ne peut pas être casté. Choisissez un autre serveur."
                return
            }
            val remote = session.remoteMediaClient ?: return
            track(remote)
            if (remote.mediaInfo?.contentId == source.url && remote.playerState != MediaStatus.PLAYER_STATE_IDLE) {
                casting = true
                player.pause()
                if (timer.expired()) remote.pause()
                saveRemote()
                player.seekTo(lastRemotePosition)
                return
            }
            val metadata = MediaMetadata(MediaMetadata.MEDIA_TYPE_MOVIE).apply {
                putString(MediaMetadata.KEY_TITLE, title)
                if (poster.startsWith("http")) addImage(WebImage(Uri.parse(poster)))
            }
            val info = MediaInfo.Builder(source.url)
                .setContentType(source.contentType() ?: "video/mp4")
                .setStreamType(if (live) MediaInfo.STREAM_TYPE_LIVE else MediaInfo.STREAM_TYPE_BUFFERED).setMetadata(metadata)
                .setMediaTracks(source.subtitles.mapIndexed { index, subtitle ->
                    MediaTrack.Builder(index.toLong() + 1, MediaTrack.TYPE_TEXT)
                        .setSubtype(MediaTrack.SUBTYPE_SUBTITLES).setContentId(subtitle.url)
                        .setContentType(subtitle.mimeType).setLanguage(subtitle.language).setName(subtitle.label).build()
                }).build()
            val request = MediaLoadRequestData.Builder().setMediaInfo(info)
                .setCurrentTime(player.currentPosition.coerceAtLeast(0)).setAutoplay(player.playWhenReady && !timer.expired())
            request.setActiveTrackIds(if (subtitlesEnabled && source.language == "VOSTFR" && source.subtitles.isNotEmpty()) longArrayOf(1) else longArrayOf())
            remote.load(request.build()).setResultCallback { result ->
                if (!active) return@setResultCallback
                if (result.status.isSuccess) {
                    casting = true
                    remoteFinished = false
                    castMessage = null
                    player.pause()
                    if (timer.expired()) remote.pause()
                } else {
                    castMessage = "La télévision n'a pas pu lire ce serveur. Essayez une autre source."
                }
            }
        }
        val listener = object : SessionManagerListener<CastSession> {
            override fun onSessionStarted(session: CastSession, id: String) = sendTo(session)
            override fun onSessionResumed(session: CastSession, suspended: Boolean) {
                if (!durationApproved) return
                val remote = session.remoteMediaClient
                if (remote?.mediaInfo?.contentId == source.url) {
                    track(remote)
                    casting = true
                    player.pause()
                    if (timer.expired()) remote.pause()
                    saveRemote()
                    player.seekTo(lastRemotePosition)
                }
            }
            override fun onSessionEnded(session: CastSession, error: Int) { resumeLocal() }
            override fun onSessionSuspended(session: CastSession, reason: Int) {
                saveRemote()
                castMessage = "Connexion à la télévision interrompue. Reconnexion en cours…"
            }
            override fun onSessionStarting(session: CastSession) {}
            override fun onSessionStartFailed(session: CastSession, error: Int) { castMessage = "Connexion à la télévision impossible." }
            override fun onSessionEnding(session: CastSession) { saveRemote() }
            override fun onSessionResuming(session: CastSession, id: String) {}
            override fun onSessionResumeFailed(session: CastSession, error: Int) { resumeLocal() }
        }
        castContext?.sessionManager?.addSessionManagerListener(listener, CastSession::class.java)
        castContext?.sessionManager?.currentCastSession?.takeIf { it.isConnected }?.let { sendTo(it) }
        onDispose {
            active = false
            if (casting) saveRemote()
            trackedRemote?.unregisterCallback(remoteCallback)
            castContext?.sessionManager?.removeSessionManagerListener(listener, CastSession::class.java)
        }
    }
    LaunchedEffect(player) {
        while (true) {
            delay(3000)
            val remote = castContext?.sessionManager?.currentCastSession?.remoteMediaClient
            if (!casting && !playbackSampleConfirmed && !live && anime?.tag in listOf("Film", "Série")) continue
            if (casting && remote != null) {
                progressCallback(remote.approximateStreamPosition.coerceAtLeast(0), remote.streamDuration.coerceAtLeast(0))
                player.seekTo(remote.approximateStreamPosition.coerceAtLeast(0))
            } else progressCallback(player.currentPosition.coerceAtLeast(0), player.duration.coerceAtLeast(0))
        }
    }
    var composeHasFocus by remember { mutableStateOf(false) }
    val routedConfirm = remember { mutableStateOf<Int?>(null) }
    val routedArrow = remember { mutableStateOf<Int?>(null) }
    DisposableEffect(activity, playerView) {
        val view = playerView
        val route: (android.view.KeyEvent) -> Boolean = route@{ event ->
            if (view == null) return@route false
            if (playerArrowKey(event.keyCode)) {
                // Hidden controls: the arrows reveal them (and left/right seek) even when Compose
                // kept the window focus and would otherwise swallow the key for its own traversal.
                if (routedArrow.value == event.keyCode && event.action == android.view.KeyEvent.ACTION_UP) {
                    routedArrow.value = null; view.dispatchKeyEvent(event); return@route true
                }
                if (event.action != android.view.KeyEvent.ACTION_DOWN || view.isControllerFullyVisible || composeHasFocus) return@route false
                routedArrow.value = event.keyCode
                if (!activity?.currentFocus.isInside(view)) view.requestFocus()
                view.dispatchKeyEvent(event)
                return@route true
            }
            if (!playerConfirmKey(event.keyCode)) return@route false
            if (routedConfirm.value == event.keyCode) {
                if (event.action == android.view.KeyEvent.ACTION_UP) routedConfirm.value = null
                return@route view.dispatchKeyEvent(event).let { true }
            }
            val focused = activity?.currentFocus
            if (event.action != android.view.KeyEvent.ACTION_DOWN || !confirmGoesToPlayer(view.isControllerFullyVisible,
                    focused.isInside(view), composeHasFocus, countdownPrompt != null && !inPip)) return@route false
            // First OK pauses, even with the controls hidden and "Épisode suivant" / "Passer le
            // générique" holding the focus: those buttons are reached once the controls are shown.
            routedConfirm.value = event.keyCode
            view.findViewById<android.view.View>(androidx.media3.ui.R.id.exo_play_pause)?.requestFocus() ?: view.requestFocus()
            view.dispatchKeyEvent(event)
            true
        }
        activity?.playerKeyRoute = route
        val touched: () -> Unit = { (view as? TvPlayerView)?.leaveTouchModeForKeys() }
        activity?.afterPlayerTouch = touched
        onDispose { activity?.let {
            if (it.playerKeyRoute === route) it.playerKeyRoute = null
            if (it.afterPlayerTouch === touched) it.afterPlayerTouch = null
        } }
    }
    // True while a Compose control (Retour, passer l’intro, épisode suivant…) really holds the focus.
    Box(modifier.background(Color.Black).onFocusChanged { composeHasFocus = it.hasFocus }) {
        AndroidView(modifier = Modifier.fillMaxSize(), factory = {
            (android.view.LayoutInflater.from(it).inflate(R.layout.tvsama_player_view, null) as TvPlayerView).apply {
                playerView = this
                this.player = player
                useController = true
                controllerAutoShow = false
                controllerShowTimeoutMs = 8_000
                setControllerAnimationEnabled(false)
                addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
                    if (android.os.Build.VERSION.SDK_INT >= 26 && context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
                        val bounds = android.graphics.Rect()
                        if (view.getGlobalVisibleRect(bounds)) runCatching {
                            (context as? android.app.Activity)?.setPictureInPictureParams(
                                android.app.PictureInPictureParams.Builder().setSourceRectHint(bounds).build())
                        }
                    }
                }
                setShowSubtitleButton(true)
                setShowPreviousButton(false)
                setShowNextButton(false)
                findViewById<android.widget.LinearLayout>(androidx.media3.ui.R.id.exo_time)?.let { timeBar ->
                    fun episodeButton(tagName: String, description: String, icon: Int, click: () -> Unit) {
                        timeBar.addView(android.widget.ImageButton(context).apply {
                            tag = tagName; contentDescription = description
                            setImageResource(icon); setColorFilter(android.graphics.Color.WHITE)
                            setBackgroundResource(R.drawable.player_control_focus)
                            isFocusable = true
                            setOnClickListener { click() }
                        }, android.widget.LinearLayout.LayoutParams((56 * resources.displayMetrics.density).toInt(), (56 * resources.displayMetrics.density).toInt()))
                    }
                    episodeButton("episode_previous", "Épisode précédent", androidx.media3.ui.R.drawable.exo_icon_previous) { previousCallback?.invoke() }
                    episodeButton("episode_next", "Épisode suivant", androidx.media3.ui.R.drawable.exo_icon_next) { nextCallback?.invoke() }
                }
                findViewById<androidx.media3.ui.DefaultTimeBar>(androidx.media3.ui.R.id.exo_progress)?.apply {
                    setBackgroundResource(R.drawable.player_control_focus)
                    setKeyTimeIncrement(5_000)
                    setOnKeyListener { _, code, event ->
                        if (code == android.view.KeyEvent.KEYCODE_DPAD_LEFT || code == android.view.KeyEvent.KEYCODE_DPAD_RIGHT) {
                            setKeyTimeIncrement(seekIncrement(event.eventTime - event.downTime))
                        }
                        false
                    }
                }
                fun highlightControls(view: android.view.View) {
                    if (view !== this && view.isClickable && view.isFocusable)
                        view.setBackgroundResource(R.drawable.player_control_focus)
                    if (view is android.view.ViewGroup) for (index in 0 until view.childCount) highlightControls(view.getChildAt(index))
                }
                highlightControls(this)
                if (!context.isPairingScreen()) usePhoneControlSizes()
                centerSeekAmounts()
                var lastTap = 0L
                var seekTarget = 0L
                var tapDirection = 0
                var lastSeekPlayer: Player? = null
                fun seekTap(event: android.view.MotionEvent) {
                    // AndroidView survives a server change; use the player currently attached to it.
                    val activePlayer = this.player ?: return
                    val now = android.os.SystemClock.elapsedRealtime()
                    val direction = if (event.x < width / 2) -1 else 1
                    val base = if (lastSeekPlayer === activePlayer && now - lastTap < 900 && direction == tapDirection) seekTarget else activePlayer.currentPosition
                    seekTarget = (base + direction * 15_000L).coerceIn(0, activePlayer.duration.takeIf { it > 0 } ?: Long.MAX_VALUE)
                    lastTap = now; tapDirection = direction
                    lastSeekPlayer = activePlayer
                    activePlayer.seekTo(seekTarget)
                }
                val gestures = android.view.GestureDetector(context, object : android.view.GestureDetector.SimpleOnGestureListener() {
                    override fun onDown(event: android.view.MotionEvent) = true
                    override fun onSingleTapUp(event: android.view.MotionEvent): Boolean {
                        if (android.os.SystemClock.elapsedRealtime() - lastTap < 900) { seekTap(event); return true }
                        return false
                    }
                    override fun onDoubleTap(event: android.view.MotionEvent): Boolean {
                        seekTap(event)
                        return true
                    }
                })
                setOnTouchListener { _, event -> gestures.onTouchEvent(event); false }
                setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                keepScreenOn = true
                isFocusable = true
                requestFocus()
                showController()
            }
        }, update = { view ->
            if (playerView !== view) playerView = view
            view.player = player; view.keepScreenOn = playing && !casting
            view.findViewById<SegmentTimeBar>(androidx.media3.ui.R.id.exo_progress)?.setSegments(segments.skipSegments(playbackDuration))
            view.useController = !inPip
            if (inPip) view.hideController()
            view.findViewWithTag<android.widget.ImageButton>("episode_previous")?.apply {
                isEnabled = onPrevious != null; alpha = if (isEnabled) 1f else .35f
            }
            view.findViewWithTag<android.widget.ImageButton>("episode_next")?.apply {
                isEnabled = onNext != null; alpha = if (isEnabled) 1f else .35f
            }
        })
        val showTitle = controlsVisible && !casting && !inPip && !live && anime != null && anime.tag in listOf("Série", "Film")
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
            if (android.os.Build.VERSION.SDK_INT >= 26 && context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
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
                // Phone: the title in the top-left corner. In landscape it shares the line with the
                // buttons; in portrait, too narrow for both, the buttons go on the line below it.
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
        if (casting) Column(Modifier.fillMaxSize().background(Color.Black), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text("Lecture sur votre télévision", color = Color.White)
            Text(title, color = Color.White, modifier = Modifier.padding(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Action("−30 s") {
                    castContext?.sessionManager?.currentCastSession?.remoteMediaClient?.let { remote ->
                        remote.seek(MediaSeekOptions.Builder().setPosition((remote.approximateStreamPosition - 30000).coerceAtLeast(0)).build())
                    }
                }
                androidx.compose.material3.IconButton(onClick = { castContext?.sessionManager?.currentCastSession?.remoteMediaClient?.togglePlayback() }, modifier = Modifier.size(72.dp)) {
                    androidx.compose.material3.Icon(painterResource(R.drawable.ic_kiki_play), contentDescription = "Lecture / Pause", tint = Color.Unspecified)
                }
                Action("+30 s") {
                    castContext?.sessionManager?.currentCastSession?.remoteMediaClient?.let { remote ->
                        val position = (remote.approximateStreamPosition + 30000).let { if (remote.streamDuration > 0) it.coerceAtMost(remote.streamDuration) else it }
                        remote.seek(MediaSeekOptions.Builder().setPosition(position).build())
                    }
                }
                CastRouteButton(Modifier.size(48.dp))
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
                .padding(end = 20.dp, bottom = if (controlsVisible && !casting) 92.dp else 24.dp)
                .then(Modifier.focusRequester(nextFocus)).background(Color.Black), primary = true) { nextCallback?.invoke() }
        }
        val countdownFocus = remember { androidx.compose.ui.focus.FocusRequester() }
        val shownCountdown = countdownPrompt.takeIf { !inPip }
        LaunchedEffect(shownCountdown?.segment?.range?.start) {
            if (shownCountdown != null && context.isTelevision()) { withFrameNanos { }; runCatching { countdownFocus.requestFocus() } }
        }
        if (shownCountdown != null) Column(Modifier.align(Alignment.BottomStart)
            .padding(start = 16.dp, bottom = if (controlsVisible && !casting) 88.dp else 20.dp)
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
                .padding(start = 16.dp, bottom = if (controlsVisible && !casting) 88.dp else 20.dp)
                .background(Color.Black.copy(alpha = .6f))) {
                val target = if (activeSegment.ending) boundedSegment(segments?.postCredits, playbackDuration, true)
                    ?.takeIf { segment.start < it.start }?.start ?: segment.end else segment.end
                if (casting) castContext?.sessionManager?.currentCastSession?.remoteMediaClient?.seek(
                    MediaSeekOptions.Builder().setPosition(target).build())
                else player.seekTo(target)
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
                val remote = castContext?.sessionManager?.currentCastSession?.remoteMediaClient
                    ?.takeIf { casting && it.mediaInfo?.contentId == source.url }
                if (!casting || remote != null) {
                    sleepDeadline = timer.restart(); sleepExpired = false; dimmed = false
                    if (remote != null) remote.play() else player.play()
                }
            }
        }
        castMessage?.let { Text(it, color = Color.White, modifier = Modifier.align(Alignment.TopCenter).background(Color.Black).padding(16.dp)) }
    }
}

private fun PlayerView.usePhoneControlSizes() {
    val density = resources.displayMetrics.density
    fun px(dp: Int) = (dp * density).toInt()
    fun resize(view: android.view.View?, size: Int, padding: Int) {
        view ?: return
        view.layoutParams = view.layoutParams?.apply { width = px(size); height = px(size) }
        view.setPadding(px(padding), px(padding), px(padding), px(padding))
    }
    listOf(androidx.media3.ui.R.id.exo_rew_with_amount, androidx.media3.ui.R.id.exo_ffwd_with_amount,
        androidx.media3.ui.R.id.exo_play_pause).forEach { resize(findViewById(it), 56, 4) }
    findViewById<android.view.ViewGroup>(androidx.media3.ui.R.id.exo_basic_controls)?.let { bar ->
        for (index in 0 until bar.childCount) bar.getChildAt(index).takeIf { it is android.widget.ImageButton }?.let { resize(it, 44, 10) }
    }
    listOf("episode_previous", "episode_next").forEach { resize(findViewWithTag(it), 44, 10) }
}

internal fun PlayerView.centerSeekAmounts() {
    listOf(androidx.media3.ui.R.id.exo_rew_with_amount, androidx.media3.ui.R.id.exo_ffwd_with_amount).forEach { id ->
        val button = findViewById<android.widget.TextView>(id) ?: return@forEach
        val size = button.layoutParams?.height?.takeIf { it > 0 } ?: return@forEach
        button.gravity = android.view.Gravity.CENTER
        button.includeFontPadding = false
        button.minHeight = 0; button.minimumHeight = 0
        button.setPadding(0, size / 12, 0, 0)
        button.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size * .19f)
    }
}

internal fun isTransientNetworkError(code: Int) = code in setOf(
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
    PlaybackException.ERROR_CODE_IO_UNSPECIFIED)

