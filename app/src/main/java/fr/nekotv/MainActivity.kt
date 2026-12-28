@file:OptIn(androidx.media3.common.util.UnstableApi::class)
package fr.nekotv

import android.app.Activity
import android.content.Intent
import android.util.Log
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.view.View
import android.view.WindowInsets
import android.content.pm.ActivityInfo
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.FragmentActivity
import androidx.compose.animation.core.tween
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import androidx.lifecycle.lifecycleScope
import fr.nekotv.crashLog

internal fun episodePositionChanged(before: Episode?, after: Episode?): Boolean =
    (before?.seasonNumber to before?.number) != (after?.seasonNumber to after?.number)

class MainActivity : FragmentActivity() {
    var lastInteraction by mutableLongStateOf(android.os.SystemClock.uptimeMillis())
        private set
    var wakePausedScreen: (() -> Boolean)? = null
    /** Set by the player: takes a remote key that no on-screen control owns. */
    var afterPlayerTouch: (() -> Unit)? = null
    var playerKeyRoute: ((android.view.KeyEvent) -> Boolean)? = null
    private fun recordInteraction() { lastInteraction = android.os.SystemClock.uptimeMillis() }
    fun notifyPlayerInteraction(): Boolean { recordInteraction(); return wakePausedScreen?.invoke() == true }
    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        if (event.actionMasked in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_MOVE)) {
            recordInteraction()
            if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN && wakePausedScreen?.invoke() == true) return true
        }
        return super.dispatchTouchEvent(event).also {
            // The click has been handled: the player now leaves touch mode so a keyboard's next
            // Space / OK is not swallowed.
            if (event.actionMasked == android.view.MotionEvent.ACTION_UP) window.decorView.post { afterPlayerTouch?.invoke() }
        }
    }
    override fun dispatchGenericMotionEvent(event: android.view.MotionEvent): Boolean {
        recordInteraction()
        if (wakePausedScreen?.invoke() == true) return true
        return super.dispatchGenericMotionEvent(event)
    }
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.action == android.view.KeyEvent.ACTION_DOWN && notifyPlayerInteraction()) return true
        if (playerKeyRoute?.invoke(event) == true) return true
        return super.dispatchKeyEvent(event)
    }
    var inPictureInPicture by mutableStateOf(false)
        private set

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPictureInPicture = isInPictureInPictureMode
    }

    private var pipParamsSent = false
    var pictureInPictureEligible = false
        set(value) {
            // Set after every player recomposition: only a change reaches the system (a binder call).
            if (field == value && pipParamsSent) return
            field = value
            pipParamsSent = true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
                runCatching { setPictureInPictureParams(android.app.PictureInPictureParams.Builder()
                    .setAspectRatio(android.util.Rational(16, 9)).setAutoEnterEnabled(value).build()) }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.streamflixreborn.streamflix.utils.SourceWebSession.attach(this)
        fr.nekotv.torrent.TorrentTrackVerdicts.attach(this)
        RemoteLink.restore(this)
        handlePairing(intent)
        setContent { SamaTheme { TvSamaApp() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handlePairing(intent)
    }

    private fun handlePairing(intent: Intent?) {
        val uri = intent?.data?.takeIf { it.scheme == "tvsama" && it.host == "pair" } ?: return
        setIntent(Intent(intent).setData(null))
        lifecycleScope.launch {
            try {
                RemoteLink.pair(this@MainActivity, uri.toString())
                Toast.makeText(this@MainActivity, "Télévision liée", Toast.LENGTH_LONG).show()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { Toast.makeText(this@MainActivity, "Association impossible : ${e.message}", Toast.LENGTH_LONG).show() }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!pictureInPictureEligible || Build.VERSION.SDK_INT < Build.VERSION_CODES.O || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S || !packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
        val params = android.app.PictureInPictureParams.Builder()
            .setAspectRatio(android.util.Rational(16, 9))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) params.setAutoEnterEnabled(true)
        runCatching { enterPictureInPictureMode(params.build()) }
    }
}

internal fun setPlayerFullscreen(activity: Activity?, fullscreen: Boolean) {
    if (activity == null) return
    activity.window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK))
    @Suppress("DEPRECATION")
    activity.window.statusBarColor = android.graphics.Color.BLACK
    @Suppress("DEPRECATION")
    activity.window.navigationBarColor = android.graphics.Color.BLACK
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        activity.window.isNavigationBarContrastEnforced = !fullscreen
        activity.window.isStatusBarContrastEnforced = !fullscreen
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) activity.window.attributes = activity.window.attributes.apply {
        layoutInDisplayCutoutMode = if (fullscreen) android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            else android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        activity.window.insetsController?.let { controller ->
            controller.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (fullscreen) controller.hide(WindowInsets.Type.systemBars()) else controller.show(WindowInsets.Type.systemBars())
        }
    } else {
        @Suppress("DEPRECATION")
        activity.window.decorView.systemUiVisibility = if (fullscreen) {
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        } else 0
    }
    if (!activity.isTelevision()) activity.requestedOrientation = if (fullscreen) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
}

internal enum class Page(val label: String) { HOME("Accueil"), MIX("Mixer"), SEARCH("Recherche"), FAVORITES("Ma liste"), HISTORY("Reprendre"), DOWNLOADS("Téléchargements"), SOURCES("Sources"), TV("TV"), LIVE("Direct"), SETTINGS("Réglages"), REMOTE("Télécommande"), DETAIL("Fiche"), PLAYER("Lecture") }
internal fun startupPage(value: String?) = when (value) {
    "Reprendre" -> Page.HISTORY
    "Ma liste" -> Page.FAVORITES
    else -> Page.HOME
}

@Composable
private fun TvSamaApp() {
    val context = LocalContext.current
    val compactPosters = CompactPosters.current
    UpdatePrompt()
    val manager = remember { StreamFlixProviderManager.getInstance() }
    val cinema = remember { CinemaSpotlight(context) }
    val cinemaReleases = remember { CinemaReleasesManager(context) }
    var featured by remember { mutableStateOf<List<Anime>>(emptyList()) }
    var cinemaRows by remember { mutableStateOf<List<CinemaRow>>(emptyList()) }
    var showCinemaGrid by rememberSaveable { mutableStateOf(false) }
    val library = remember { LibraryStore(context) }
    // Themed rows (rotating each launch), the mixer and the viewer's local taste profile.
    val tasteStore = remember { TasteProfile(context) }
    var taste by remember { mutableStateOf(Taste.EMPTY) }
    val themedCatalog = remember { ThemedCatalog(context) }
    var themeRows by remember { mutableStateOf<List<ThemedCatalog.Row>>(emptyList()) }
    var themeGridRow by remember { mutableStateOf<ThemedCatalog.Row?>(null) }
    var forYouRow by remember { mutableStateOf<ThemedCatalog.Row?>(null) }
    // First-air years of series the sites list without one (shown under the poster, like films).
    val seriesYears = remember { androidx.compose.runtime.mutableStateMapOf<String, Int>() }
    fun withYear(anime: Anime): Anime = if (SeriesYears.needs(anime)) seriesYears[CatalogIdentity.title(anime.title)]?.let { anime.copy(year = it) } ?: anime else anime
    var forYouPending by remember { mutableStateOf(true) }
    var themeRowsFailed by remember { mutableStateOf(false) }
    fun noteTaste(anime: Anime, signal: TasteProfile.Signal) {
        Thread { runCatching { tasteStore.record(anime, signal) } }.start()
    }
    LaunchedEffect(Unit) {
        taste = withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { tasteStore.snapshot() }.getOrDefault(Taste.EMPTY) }
        if (themedCatalog.available) {
            // "Rien que pour vous" loads beside the themed rows, from what was watched, listed and downloaded.
            launch {
                val profile = taste
                forYouRow = runCatching {
                    ForYouCatalog(context).row(library.history(), library.favorites(), tasteStore.events(), profile)
                }.getOrNull()
                forYouPending = false
            }
            themeRows = runCatching { themedCatalog.rows(taste) }.getOrDefault(emptyList())
        } else forYouPending = false
        if (themeRows.isEmpty()) themeRowsFailed = true
    }
    val scope = rememberCoroutineScope()
    var page by remember { mutableStateOf(if ((context as? Activity)?.intent?.getBooleanExtra("open_live", false) == true) Page.LIVE
        else startupPage(context.getSharedPreferences("tvsama_settings", 0).getString("startup", null))) }
    var returnPage by remember { mutableStateOf(Page.HOME) }
    // Titles opened from a title (similar titles): Back returns to the previous title, then the list.
    val detailHistory = remember { androidx.compose.runtime.mutableStateListOf<Pair<Anime, String?>>() }
    var showWatched by rememberSaveable { mutableStateOf(false) }
    // Backdrops found for the Reprendre cards (a poster cut to 16:9 hides titles and faces).
    val resumeBackdrops = remember { androidx.compose.runtime.mutableStateMapOf<String, String>() }
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("Tous") }
    var language by rememberSaveable { mutableStateOf(library.language()) }
    // Version the user asked for, and the season where it was missing, after an automatic switch.
    var switchedFrom by remember { mutableStateOf<VersionSwitch?>(null) }
    // Réglages decide the version each new title starts with; a choice made on a detail page
    // (or an automatic switch to the other version) only applies to that title.
    var preferredLanguage by rememberSaveable { mutableStateOf(library.language()) }
    var catalog by remember { mutableStateOf<List<Anime>>(emptyList()) }
    var catalogKey by remember { mutableStateOf("Tous|") }
    var loadedCatalogKey by remember { mutableStateOf("") }
    var loadedGeneration by remember { mutableIntStateOf(-1) }
    val homeGridState = rememberLazyGridState()
    val searchGridState = rememberLazyGridState()
    val resumeRowState = rememberLazyListState()
    val catalogueFocus = remember { FocusRequester() }
    var lastHomeFocus by remember { mutableStateOf<String?>(null) }
    var lastMixFocus by remember { mutableStateOf<String?>(null) }
    var lastSearchFocus by remember { mutableStateOf<String?>(null) }
    fun cardKey(anime: Anime) = "${anime.provider}|${anime.tag}|${anime.id}|${anime.tmdbId ?: ""}|${anime.imdbId ?: ""}|${CatalogIdentity.effectiveYear(anime) ?: ""}"
    // A card whose every source is disabled offers no playable stream: it is not displayed.
    fun hasEnabledSource(anime: Anime) = anime.provider.isBlank() || manager.isProviderEnabled(anime.provider) ||
        anime.references.any { manager.isProviderEnabled(it.provider) }
    fun playableCards(cards: List<Anime>) = cards.filter(::hasEnabledSource)
    fun playableHistory(cards: List<SavedPlayback>) = cards.filter { !isOfflineCopy(it.anime) && hasEnabledSource(it.anime) }
    // Each card only observes whether it is the one focus returns to: reading the last focused key
    // directly made every visible poster recompose on each press of the remote. The modifier is kept
    // between frames so an unchanged poster skips recomposition.
    @Composable
    fun cardModifier(anime: Anime): Modifier {
        val key = remember(anime) { cardKey(anime) }
        val returnsHere by remember(key) {
            derivedStateOf { key == when (page) { Page.HOME -> lastHomeFocus; Page.MIX -> lastMixFocus; else -> lastSearchFocus } }
        }
        return remember(key, returnsHere) {
            (if (returnsHere) Modifier.focusRequester(catalogueFocus) else Modifier)
                .onFocusChanged { if (it.isFocused) {
                    when (page) { Page.HOME -> lastHomeFocus = key; Page.MIX -> lastMixFocus = key; Page.SEARCH -> lastSearchFocus = key; else -> {} }
                } }
        }
    }
    val catalogUpdates = remember { kotlinx.coroutines.sync.Mutex() }
    suspend fun appendCatalogue(incoming: List<Anime>, expectedKey: String) = catalogUpdates.withLock {
        if (catalogKey != expectedKey) return@withLock
        val existing = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { catalog }
        val updated = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { CatalogIdentity.appendStable(existing, incoming) }
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { if (catalogKey == expectedKey) catalog = updated }
    }
    var catalogLoading by remember { mutableStateOf(false) }
    var catalogError by remember { mutableStateOf("") }
    val recentCatalogues = remember { LinkedHashMap<String, List<Anime>>() }
    var generation by remember { mutableIntStateOf(0) }
    var cinemaError by remember { mutableStateOf("") }
    var cinemaRevision by remember { mutableIntStateOf(0) }
    // Anonymous usage statistics: time on screen from the lifecycle, a message a minute after, then hourly.
    TrackUsage()
    var lastCinemaRequest by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    LaunchedEffect(generation, cinemaRevision, page == Page.HOME) {
        if (page != Page.HOME) return@LaunchedEffect
        // Decode persisted cinema cards off the first UI frame. Catalogue loading can
        // start in parallel, and each cache is still read only once per revision.
        val (cachedFeatured, cachedRows) = withContext(kotlinx.coroutines.Dispatchers.IO) {
            cinema.cached(manager) to cinemaReleases.cached()
        }
        featured = cachedFeatured
        if (cachedRows.any { it.films.isNotEmpty() }) cinemaRows = cachedRows
        val request = generation to cinemaRevision
        if (cachedRows.any { it.films.isNotEmpty() } && catalogLoading) snapshotFlow { catalogLoading }.first { !it }
        if (cinemaRows.all { it.films.isEmpty() } || !cinemaReleases.isFresh() || lastCinemaRequest != null && lastCinemaRequest != request) {
            runCatching { cinemaReleases.load() }
                .onSuccess { rows -> if (rows.any { it.films.isNotEmpty() }) cinemaRows = rows }
        }
        if (featured.isEmpty() || cinema.needsRefresh() || lastCinemaRequest != null && lastCinemaRequest != request) {
            cinemaError = ""
            try { cinema.refresh(manager) { featured = it }; lastCinemaRequest = request }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (cinemaRows.all { it.films.isEmpty() }) cinemaError = e.message ?: "Sorties cinéma indisponibles" }
        } else {
            lastCinemaRequest = request
        }
    }
    var catalogPage by remember { mutableIntStateOf(1) }
    var browseRoundHadNewCards by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var hasMore by remember { mutableStateOf(true) }
    var pagingError by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Anime?>(null) }
    var episode by remember { mutableStateOf<Episode?>(null) }
    var source by remember { mutableStateOf<VideoSource?>(null) }
    var preferredSource by remember { mutableStateOf<VideoSource?>(null) }
    var sources by remember { mutableStateOf<List<VideoSource>>(emptyList()) }
    var detailLoading by remember { mutableStateOf(false) }
    var streamLoading by remember { mutableStateOf(false) }
    var launching by remember { mutableStateOf(false) }
    var detailError by remember { mutableStateOf("") }
    var playerError by remember { mutableStateOf("") }
    val failedLiveServers = remember(selected?.id) { mutableSetOf<String>() }
    var livePlaybackRevision by remember(selected?.id) { mutableIntStateOf(0) }
    val failedVideos = remember(selected?.id, episode?.id, language) { mutableSetOf<String>() }
    var retryUsed by remember(selected?.id, episode?.id, language) { mutableStateOf(false) }
    var prefetchJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    // Library JSON (favourites, history with episode lists, saved searches) is decoded off the
    // main thread: on a projector with a long history this used to delay the first frame.
    var favorites by remember { mutableStateOf<List<Anime>>(emptyList()) }
    var history by remember { mutableStateOf<List<SavedPlayback>>(emptyList()) }
    var historyBackup by remember { mutableStateOf(false) }
    var recommendationHistory by remember { mutableStateOf<List<SavedPlayback>>(emptyList()) }
    var autoplay by remember { mutableStateOf(library.autoplay()) }
    var subtitlesEnabled by remember { mutableStateOf(context.getSharedPreferences("tvsama_settings", 0).getBoolean("subtitles", true)) }
    DisposableEffect(context) {
        val preferences = context.getSharedPreferences("tvsama_settings", 0)
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == "subtitles") subtitlesEnabled = preferences.getBoolean("subtitles", true)
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    var currentQuality by remember { mutableStateOf("Détection…") }
    var isFullscreen by remember { mutableStateOf(false) }
    var offlineSegments by remember { mutableStateOf<EpisodeSegments?>(null) }
    var offlineItems by remember { mutableStateOf(emptyList<fr.nekotv.downloads.DownloadItem>()) }
    var offlineIndex by remember { mutableIntStateOf(0) }
    var playerControlsVisible by remember { mutableStateOf(true) }
    // Focus dans le bandeau des sources : il reste affiché même quand les commandes se cachent.
    // The strip of sources above the picture: opened and closed by the player's « Sources » button.
    var sourceStripOpen by remember { mutableStateOf(false) }
    val sourcesButtonFocus = remember { FocusRequester() }
    LaunchedEffect(page == Page.PLAYER, selected?.id) {
        val watched = selected
        if (page == Page.PLAYER && watched != null && watched.tag != "Flux personnel") noteTaste(watched, TasteProfile.Signal.WATCH)
    }
    val hostActivity = context as? Activity
    val inPip = (hostActivity as? MainActivity)?.inPictureInPicture == true
    var providerNames by remember { mutableStateOf<List<String>>(emptyList()) }
    var providerRevision by remember { mutableIntStateOf(0) }
    var unavailableSources by remember { mutableStateOf(
        if (context.getSharedPreferences("tvsama_settings", 0).getBoolean("show_unavailable_startup", true))
            context.getSharedPreferences("tvsama_settings", 0).getStringSet("unavailable_sources", emptySet()).orEmpty().filter(manager::isProviderEnabled)
        else emptyList()) }
    var resolveJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var resolveRevision by remember { mutableIntStateOf(0) }
    var pageJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var searchMatches by remember { mutableStateOf<List<Anime>>(emptyList()) }
    var recentSearches by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(Unit) {
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            OfflineDownloads.markInterrupted(context)
            delay(20_000) // after the home catalogue settles
            OfflineDownloads.resumePending(context)
            runCatching { OfflineDownloads.pruneLegacyStreamingBytes(context) }
            OfflineDownloads.reclaimOrphans(context)
        }
        val loaded = withContext(kotlinx.coroutines.Dispatchers.IO) {
            arrayOf(playableCards(library.favorites()), playableHistory(library.continuing()), library.hasHistoryBackup(),
                library.history(), playableCards(library.searchMatches()), library.searches())
        }
        @Suppress("UNCHECKED_CAST") run {
            // Keep anything the user changed during the first frames.
            if (favorites.isEmpty()) favorites = loaded[0] as List<Anime>
            if (history.isEmpty()) history = loaded[1] as List<SavedPlayback>
            historyBackup = historyBackup || loaded[2] as Boolean
            if (recommendationHistory.isEmpty()) recommendationHistory = loaded[3] as List<SavedPlayback>
            if (searchMatches.isEmpty()) searchMatches = loaded[4] as List<Anime>
            if (recentSearches.isEmpty()) recentSearches = loaded[5] as List<String>
        }
    }
    var discoveryCards by remember { mutableStateOf<List<Anime>>(emptyList()) }
    val discoveryCache = remember { HomeDiscoveryCache(context) }
    // Posters are composed by windows of 24 as the viewer scrolls, not the whole feed at once.
    var discoveryLimit by remember { mutableIntStateOf(homeFirstWindow(LowResourceDevice.isLowResource(context))) }
    LaunchedEffect(Unit) {
        // Last session's feed is on screen at once; the providers refresh it in the background.
        if (discoveryCards.isEmpty()) {
            val saved = withContext(kotlinx.coroutines.Dispatchers.IO) {
                playableCards(discoveryCache.load()).filterNot { it.isAnimeTitle() || !SuggestionGate.allows(TitleFacts.apply(context, it), taste) }
            }
            if (discoveryCards.isEmpty() && saved.isNotEmpty()) discoveryCards = saved
        }
    }
    val discoveryCatalogue by rememberUpdatedState(catalog.takeIf { catalogKey == "$category|$query" }.orEmpty() to (catalogLoading || loadingMore))
    LaunchedEffect(page == Page.HOME, category, query, recommendationHistory, favorites, recentSearches, searchMatches) {
        if (page != Page.HOME || query.isNotBlank()) return@LaunchedEffect
        if (discoveryCards.isEmpty()) {
            snapshotFlow { discoveryCatalogue }.first { it.first.isNotEmpty() }
            delay(750)
        }
        snapshotFlow { discoveryCatalogue }.collectLatest { (incoming, loading) ->
            if (incoming.isEmpty() && loading) return@collectLatest
            // A feed is already shown (cache or earlier round): do not reshuffle it on every
            // provider partial; merge once, when the round is complete.
            if (loading && discoveryCards.isNotEmpty()) return@collectLatest
            // Only update if we have new content or if we previously had content that should persist
            val previous = discoveryCards
            if (previous.isNotEmpty() && incoming.isEmpty()) {
                // Keep the previous content if we had something before
                return@collectLatest
            }
            discoveryCards = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                try {
                    // No anime among the suggestions, unless the Animation category was chosen; no TV
                    // broadcasts (talk shows, wrestling, soaps) nor regional catalogues never asked for.
                    // The sites publish neither language nor genre: TMDb's, kept on the device, stand in.
                    if (!loading) withTimeoutOrNull(if (previous.isEmpty()) 2_500 else 6_000) { TitleFacts.fill(context, incoming.take(160), limit = 60) }
                    val known = incoming.map { TitleFacts.apply(context, it) }
                    val suggested = (if (category == "Animation") known else known.filterNot { it.isAnimeTitle() })
                        .filter { SuggestionGate.allows(it, taste) }
                    val allowed = suggested.map(::cardKey).toSet()
                    val ranked = Recommendations.rank(suggested, recommendationHistory, favorites, recentSearches, searchMatches, taste = taste)
                    Recommendations.displayed(suggested, ranked, previous.filter { (category == "Animation" || !it.isAnimeTitle()) &&
                        (cardKey(it) in allowed || SuggestionGate.allows(TitleFacts.apply(context, it), taste)) }, loading).also { feed ->
                        if (!loading && feed.isNotEmpty()) discoveryCache.save(feed)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Fallback to previous if there's an error
                    previous.ifEmpty { incoming }
                }
            }
        }
    }
    // Without a TMDb key the themed rows come from the sites' own catalogue, once it has settled.
    LaunchedEffect(discoveryCards.size >= 40, catalogLoading || loadingMore) {
        if (themedCatalog.available || discoveryCards.size < 40 || catalogLoading || loadingMore) return@LaunchedEffect
        if (themeRows.count { it.theme != null } >= ThemedCatalog.HOME_THEMES) return@LaunchedEffect
        val cards = discoveryCards
        themeRows = withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { themedCatalog.localRows(cards, taste) }.getOrDefault(emptyList()) }
    }
    LaunchedEffect(page) {
        val key = when (page) { Page.HOME -> lastHomeFocus; Page.SEARCH -> lastSearchFocus; Page.MIX -> lastMixFocus; else -> null }
        // Home rows, an opened theme and the mixer keep their titles: the opened poster gets the focus back.
        val cards = when {
            page == Page.MIX -> MixMemory.state.items
            page == Page.HOME && query.isBlank() -> discoveryCards + themeRows.flatMap { it.items } + (themeGridRow?.all.orEmpty()) +
                (if (showCinemaGrid) cinemaRows.flatMap { it.films } else emptyList()) +
                (themeGridRow?.let { ScrollMemory.peekGrid(it.title)?.fetched }.orEmpty())
            else -> catalog
        }
        if (context.isTelevision() && key != null && cards.any { cardKey(it) == key }) {
            withFrameNanos { }
            runCatching { catalogueFocus.requestFocus() }
        }
    }
    var menuExpanded by remember { mutableStateOf(false) }
    var menuHadFocus by remember { mutableStateOf(false) }
    val menuFocus = remember { FocusRequester() }
    val menuButtonFocus = remember { FocusRequester() }
    LaunchedEffect(menuExpanded) {
        if (menuExpanded && context.isTelevision()) {
            withFrameNanos { }
            runCatching { menuFocus.requestFocus() }
        }
    }
    var detailJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var sourceAccess by remember { mutableStateOf<Pair<String, String>?>(null) }
    var sourceAccessRetry by remember { mutableStateOf<(() -> Unit)?>(null) }
    var refreshingSources by remember { mutableStateOf(false) }
    var verifyingSource by remember { mutableStateOf<String?>(null) }
    var verifySourceJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var refreshJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var retryPlayback by remember { mutableStateOf<(() -> Unit)?>(null) }
    if (launching) LoadingDialog("Recherche et chargement de la source…") {
        resolveRevision++; resolveJob?.cancel(); launching = false; streamLoading = false
    }
    fun verifyMedia(name: String?) {
        if (verifyingSource != null || refreshingSources) return
        val names = if (name == null) providerNames.filter { manager.isProviderEnabled(it) && manager.externalSource(it) == null } else listOf(name)
        verifySourceJob = scope.launch {
            try { for (candidate in names) {
                verifyingSource = candidate
                if (manager.verifySourceMedia(candidate)) unavailableSources = unavailableSources - candidate
                providerRevision++
            } }
            finally { verifyingSource = null; providerRevision++ }
        }
    }
    fun loadMore() {
        if (loadingMore || catalogLoading || !hasMore) return
        val key = catalogKey
        loadingMore = true; pagingError = false
        pageJob = scope.launch {
            try {
                val next = manager.searchAllProviders(query, category, catalogPage + 1)
                val filtered = if (query.isNotBlank()) withContext(kotlinx.coroutines.Dispatchers.Default) { next.filter { isCatalogueMatch(it, query) } } else next
                val previousSize = catalog.size
                appendCatalogue(filtered, key)
                if (catalogKey != key) return@launch
                catalogPage++
                val added = catalog.size > previousSize
                if (query.isBlank()) {
                    browseRoundHadNewCards = browseRoundHadNewCards || added
                    val groups = manager.browseFirstRoundPages(category)
                    hasMore = groups > 0 && (catalogPage % groups != 0 || browseRoundHadNewCards)
                    if (groups > 0 && catalogPage % groups == 0) browseRoundHadNewCards = false
                } else hasMore = added
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { pagingError = true; catalogError = "Impossible de charger la suite. Réessayez." }
            finally { loadingMore = false }
        }
    }
    fun refreshSources() {
        if (refreshingSources) return
        refreshingSources = true
        refreshJob = scope.launch {
            try {
                manager.refreshSources()
                unavailableSources = manager.sourceHealth().filterValues { it.startsWith("✕") }.keys.toList()
                context.getSharedPreferences("tvsama_settings", 0).edit().putStringSet("unavailable_sources", unavailableSources.toSet()).apply()
                providerRevision++; generation++
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { catalogError = "Actualisation impossible. Réessayez depuis Sources. ${e.message.orEmpty()}" }
            finally { refreshingSources = false }
        }
    }
    sourceAccess?.let { (name, url) -> SourceAccess(name, url, { sourceAccess = null }, {
        scope.launch {
            try {
                manager.retrySourceAccess(name)
                if (name == "Direct") retryPlayback?.invoke()
                else if (sourceAccessRetry != null) { val retry = sourceAccessRetry; sourceAccessRetry = null; retry?.invoke() }
                else if (manager.externalSource(name) != null) refreshSources()
                else verifyMedia(name)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                detailError = e.message ?: "Validation de l’adresse impossible. Réessayez depuis Sources."
                playerError = detailError
                verifyMedia(name)
            } finally { providerRevision++ }
        }
    }, playback = name == "Direct", onPlay = if (sourceAccessRetry != null && selected != null) { verified ->
        resolveRevision++; resolveJob?.cancel()
        launching = false; streamLoading = false; playerError = ""; detailError = ""
        sources = listOf(verified); source = verified
        selected?.let { manager.rememberSources(it, episode, language, sources) }
        sourceAccessRetry = null; providerRevision++; page = Page.PLAYER
    } else null) }
    LaunchedEffect(Unit) {
        // IMDb ratings: the weekly index is rebuilt long after start-up, when the home has settled.
        delay(90_000)
        if (page != Page.PLAYER) ImdbRatings.refreshIfStale(context)
    }
    LaunchedEffect(Unit) {
        // The sites' addresses are checked quietly: at most every three hours (the date is kept
        // across launches), only once nothing heavy has run for half a minute (no playback, no
        // server search, no catalogue or page loading), and dropped the moment something starts.
        val settings = context.getSharedPreferences("tvsama_settings", 0)
        fun idle(): Boolean {
            val visible = (hostActivity as? androidx.lifecycle.LifecycleOwner)?.lifecycle?.currentState
                ?.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) == true
            return visible && AddressRefresh.quiet(page == Page.PLAYER, launching, streamLoading, refreshingSources,
                verifyingSource != null, sourceAccess != null, catalogLoading, detailLoading, loadingMore)
        }
        var quietFor = 0
        while (true) {
            delay(15_000)
            if (!AddressRefresh.due(settings.getLong(AddressRefresh.CHECKED_AT, 0))) { quietFor = 0; continue }
            quietFor = if (idle()) quietFor + 1 else 0
            if (quietFor < 2) continue
            val sweep = launch {
                try { manager.refreshDirectory(force = false) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { }
                try { manager.maintainTorrentAddons() }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { }
            }
            val watch = launch { while (sweep.isActive) { delay(2_000); if (!idle()) sweep.cancel() } }
            sweep.join(); watch.cancel()
            quietFor = 0
            if (!sweep.isCancelled) { settings.edit().putLong(AddressRefresh.CHECKED_AT, System.currentTimeMillis()).apply(); providerRevision++ }
            else delay(5 * 60_000L) // Interrupted: a later quiet moment, not the next half-minute.
        }
    }

    fun navigate(destination: Page) {
        if (launching) return
        detailJob?.cancel(); resolveJob?.cancel(); pageJob?.cancel()
        resolveRevision++
        detailLoading = false; streamLoading = false; loadingMore = false
        showCinemaGrid = false; themeGridRow = null; ScrollMemory.closeGrid()
        if (destination == Page.HOME) { query = ""; category = "Tous" }
        if (destination == Page.FAVORITES) showWatched = false
        page = destination; favorites = playableCards(library.favorites()); history = playableHistory(library.continuing())
    }
    fun leavePlayer() {
        resolveRevision++; resolveJob?.cancel(); launching = false; streamLoading = false
        isFullscreen = false; setPlayerFullscreen(hostActivity, false)
        // A saved file has no online page to go back to.
        page = if (selected?.tag == "Direct" || selected?.let(::isOfflineCopy) == true) returnPage else Page.DETAIL
        history = playableHistory(library.continuing())
    }

    /** Saves the skip timecodes and external subtitles with the download. */
    fun keepExtrasOffline(anime: Anime, target: Episode?, listed: VideoSource, title: String) {
        val saved = OfflineDownloads.downloadableSource(listed) ?: return
        val movie = anime.tag == "Film"
        val season = if (movie) 0 else target?.introSeason ?: target?.seasonNumber ?: 0
        val number = if (movie) 0 else target?.introNumber ?: target?.number ?: 0
        val lookup = anime.imdbId?.takeIf { it.startsWith("tt") }?.let { OfflineLookup(it, season, number, movie) }
        OfflineExtras.keep(context, OfflineDownloads.downloadId(anime.id, title, saved), anime.title, saved, lookup)
    }

    /** Plays a saved file; [items] are the saved episodes of the title, for previous/next. */
    fun playDownloaded(items: List<fr.nekotv.downloads.DownloadItem>, index: Int) {
        val item = items.getOrNull(index) ?: return
        val job = item.job
        val uri = item.download?.request?.uri?.toString()
            ?: job.localPath?.let { Uri.fromFile(java.io.File(it)).toString() } ?: return
        val groups = fr.nekotv.downloads.DownloadGroups
        offlineItems = items; offlineIndex = index
        selected = Anime(groups.showTitle(job), job.type, emptyList(), job.contentId, provider = "Téléchargement")
        episode = groups.episodeOf(job)?.let { (season, number) ->
            Episode(groups.episodeLabel(job), "", emptyList(), job.id, number, season) }
        playerError = ""; offlineSegments = null
        source = VideoSource("Hors ligne", uri, job.language, job.quality,
            if (item.download == null) "Torrent hors ligne" else "Téléchargement",
            subtitles = OfflineExtras.subtitles(context, job.id), mimeType = item.download?.request?.mimeType)
        sources = listOf(source!!)
        returnPage = Page.DOWNLOADS
        page = Page.PLAYER
        scope.launch {
            val found = OfflineExtras.segments(context, job.id)
            if (offlineItems.getOrNull(offlineIndex)?.job?.id == job.id) offlineSegments = found
        }
    }

    /** Start IntroDB as early as the IMDb id is known, not when playback has already begun. */
    fun warmIntro(media: Anime?, target: Episode?) {
        val anime = media ?: return
        val imdb = anime.imdbId?.takeIf { it.startsWith("tt") } ?: return
        val movie = anime.tag == "Film"
        val season = if (movie) 0 else target?.introSeason ?: target?.seasonNumber ?: 0
        val number = if (movie) 0 else target?.introNumber ?: target?.number ?: 0
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { fetchSegments(imdb, season, number, movie) }
        }
    }

    /** One entry point for every way a source is started: keeps the chosen player,
     *  warms the intro and resolves an embed while the loading screen is shown. */
    fun startPlayback(video: VideoSource, target: Episode? = episode) {
        source = video; preferredSource = video
        currentQuality = "Détection…"; playerError = ""
        warmIntro(selected, target ?: selected?.firstEpisode())
        scope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { prewarmPlaybackSource(video) } }
        page = Page.PLAYER
    }

    lateinit var resolveFromDetails: (Boolean, Episode?) -> Unit
    fun openDetails(anime: Anime, requestedEpisode: String? = null) {
        if (selected?.let { cardKey(it) } != cardKey(anime)) { language = preferredLanguage; switchedFrom = null }
        if (anime.tag == "Flux personnel") {
            selected = anime; episode = null; source = VideoSource(anime.title, anime.id, "VF", "Auto", "Personnel")
            sources = listOf(source!!); preferredSource = null; page = Page.PLAYER; return
        }
        detailJob?.cancel(); resolveJob?.cancel()
        resolveRevision++
        noteTaste(anime, TasteProfile.Signal.CLICK)
        if (page != Page.DETAIL && page != Page.PLAYER) { returnPage = page; detailHistory.clear() }
        val initialEpisode = anime.episodes.firstOrNull { it.id == requestedEpisode }
            ?: library.resumeEpisode(anime)
            ?: if (anime.tag == "Série") Episode("Épisode 1", "", emptyList(), "s1e1", 1, 1, "", "UNKNOWN") else null
        selected = if (anime.tag == "Série" && anime.episodes.isEmpty() && initialEpisode != null)
            anime.copy(episodes = listOf(initialEpisode)) else anime
        episode = initialEpisode; sources = emptyList(); source = null; detailError = ""; playerError = ""
        preferredSource = null
        page = Page.DETAIL; detailLoading = true; streamLoading = false
        if (anime.provider == "TMDB" && anime.tag == "Série") {
            // A series from a themed row: open the catalogue card that has the real episodes.
            detailJob = scope.launch {
                val found = runCatching { manager.findCinemaMovie(anime) }.getOrDefault(anime)
                if (page != Page.DETAIL || selected?.id != anime.id) return@launch
                if (found.provider == "TMDB") { detailLoading = false; detailError = "Cette série n'est disponible sur aucune source pour le moment." }
                else openDetails(found.copy(poster = found.poster.ifBlank { anime.poster }))
            }
            return
        }
        if (anime.provider == "AlloCiné" || anime.provider == "TMDB") {
            // Release feeds publish metadata, not media references. Resolve the matching
            // catalogue film in the normal source flow instead of leaving this card idle.
            detailLoading = false
            resolveFromDetails(false, episode)
            return
        }
        detailJob = scope.launch {
            try {
                val loaded = manager.loadDetails(anime, onPartial = { partial ->
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        if (page == Page.DETAIL) {
                            val current = episode
                            selected = partial
                            episode = partial.episodes.firstOrNull { it.id == current?.id }
                                ?: current?.let { chosen -> partial.episodes.firstOrNull { it.seasonNumber == chosen.seasonNumber && it.number == chosen.number } }
                                ?: partial.episodes.firstOrNull { it.id == requestedEpisode }
                                ?: library.resumeEpisode(partial)
                            warmIntro(partial, episode)
                            detailLoading = false
                        }
                    }
                })
                if (page == Page.DETAIL) {
                    val beforeDetails = selected
                    val current = episode
                    selected = loaded
                    episode = loaded.episodes.firstOrNull { it.id == current?.id }
                        ?: current?.let { chosen -> loaded.episodes.firstOrNull { it.seasonNumber == chosen.seasonNumber && it.number == chosen.number } }
                        ?: loaded.episodes.firstOrNull { it.id == requestedEpisode }
                        ?: library.resumeEpisode(loaded)
                    warmIntro(loaded, episode)
                    if (beforeDetails != null && episodePositionChanged(current, episode)) resolveFromDetails(true, episode)
                } else if (page == Page.PLAYER && selected?.id == anime.id) {
                    val additional = additionalProviderReferences(selected!!, loaded)
                        .filterNot { ref -> sources.any { it.provider == ref.provider } }
                    selected = loaded
                    val playingEpisode = episode
                    if (additional.isNotEmpty() && playingEpisode != null) {
                        resolveJob?.join()
                        if (page == Page.PLAYER && selected?.id == anime.id && episode == playingEpisode) {
                            val extra = manager.resolveSources(loaded.copy(references = additional), playingEpisode, language, refresh = true,
                                onPartial = { partial -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                    if (page == Page.PLAYER && selected?.id == anime.id && episode == playingEpisode)
                                        sources = (sources + partial).distinctBy { it.url }
                                } }, limitedToReferences = true)
                            if (page == Page.PLAYER && selected?.id == anime.id && episode == playingEpisode) {
                                sources = (sources + extra).distinctBy { it.url }
                                manager.rememberSources(loaded, playingEpisode, language, sources)
                            }
                        }
                    }
                }
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { detailError = "Impossible de charger cette fiche. ${e.message.orEmpty()}"
            } catch (_: Error) {
                // Native/WebView failure: keep the basic anime info already on screen.
            } finally { detailLoading = false }

                // Si la série n'a aucun épisode (tous les providers en panne), on en crée
                // un par défaut S1E1 afin que l'EpisodePicker s'affiche et que le bouton
                // « Regarder » puisse toujours déclencher une résolution Torrentio.
                val current = selected
                if (current != null && current.tag == "Série" && current.episodes.isEmpty()) {
                    selected = current.copy(episodes = listOf(
                        Episode("Épisode 1", "", emptyList(), "s1e1", 1, 1, "", "UNKNOWN")))
                    if (episode == null) episode = selected?.episodes?.first()
                }
        }
        resolveFromDetails(false, episode)
    }

    fun resolve(play: Boolean, refresh: Boolean = false, target: Episode? = episode,
        chosenLanguage: String = versionForEpisode(language, switchedFrom, target?.seasonNumber, retry = refresh && !play),
        allowAlternate: Boolean = true) {
        val anime = selected ?: return
        language = chosenLanguage
        Log.d("TvSama", "resolve() pour ${anime.title} tag=${anime.tag} play=$play target=$target")
        // Warm IntroDB while the source is negotiated, so the skip button is ready on the
        // first frames instead of waiting for a network round-trip during playback.
        warmIntro(anime, target)
        retryPlayback = { resolve(true, true, target, chosenLanguage) }
        val revision = ++resolveRevision
        // The same player/server is reused for the next episode (subtitles and quality
        // stay consistent); the ranked list remains the fallback.
        val preferred = preferredSource?.takeIf { it.language == chosenLanguage && it.provider != "Personnel" }
        prefetchJob?.cancel()
        failedVideos.clear(); retryUsed = false
        resolveJob?.cancel(); streamLoading = true; launching = play
        if (play || !refresh) sources = emptyList()
        detailError = ""; playerError = ""
        fun updateSourceList(found: List<VideoSource>, complete: Boolean = false) {
            if (play) {
                sources = found
                return
            }
            fun key(item: VideoSource) = listOf(item.provider, item.url, item.fileIndex, item.language)
            val incoming = found.associateBy(::key).toMutableMap()
            sources = sources.mapNotNull { existing -> incoming.remove(key(existing)) ?: existing.takeUnless { complete } } + incoming.values
        }
        resolveJob = scope.launch {
            try {
                var started = false
                var playbackAnime = anime
                var playbackTarget = target
                var latestPartial = emptyList<VideoSource>()
                var fallbackLaunch: kotlinx.coroutines.Job? = null
                fun startBest(found: List<VideoSource>) {
                    if (started) return
                    val first = choosePlaybackSource(found, preferred, chosenLanguage) ?: return
                    fallbackLaunch?.cancel()
                    launching = false
                    started = true; episode = playbackTarget; source = first; preferredSource = first
                    currentQuality = "Détection…"; page = Page.PLAYER
                }
                val resolved = withTimeoutOrNull(60_000) {
                    if (anime.provider == "AlloCiné" || anime.provider == "TMDB") {
                        playbackAnime = manager.findCinemaMovie(anime)
                        if (revision != resolveRevision) return@withTimeoutOrNull emptyList()
                        selected = playbackAnime; playbackTarget = playbackAnime.firstEpisode()
                        warmIntro(playbackAnime, playbackTarget)
                    }
                    val receiveSources: suspend (List<VideoSource>) -> Unit = { partial ->
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                            if (revision != resolveRevision || partial.isEmpty()) return@withContext
                            latestPartial = partial
                            updateSourceList(partial)
                            if (play && !started) {
                                val first = choosePlaybackSource(partial, preferred, chosenLanguage) ?: return@withContext
                                if (preferred != null || first.quality.contains("1080") || first.quality.contains("720")) startBest(partial)
                                else if (fallbackLaunch == null) fallbackLaunch = launch {
                                    delay(2_500)
                                    startBest(latestPartial)
                                }
                            }
                        }
                    }
                    var found = manager.resolveSources(playbackAnime, playbackTarget, chosenLanguage, refresh, receiveSources)
                    if (!started) {
                        // Detail loading may discover other sites after source resolution begins.
                        val enriched = selected
                        val additional = enriched?.let { additionalProviderReferences(playbackAnime, it) }.orEmpty()
                            .filterNot { ref -> found.any { it.provider == ref.provider } }
                        if (enriched != null && additional.isNotEmpty()) {
                            playbackAnime = enriched
                            val earlier = found
                            val extra = manager.resolveSources(enriched.copy(references = additional), playbackTarget,
                                chosenLanguage, refresh = true, onPartial = { receiveSources(earlier + it) },
                                limitedToReferences = true)
                            found = earlier + extra
                        }
                        if (enriched != null && found.isNotEmpty())
                            manager.rememberSources(enriched, playbackTarget, chosenLanguage, found)
                    }
                    found
                }
                updateSourceList(resolved ?: latestPartial, complete = true)
                if (sources.isEmpty() && allowAlternate && revision == resolveRevision && anime.tag != "Direct" &&
                    PlaybackPrefs.alternateVersion(context)) {
                    // Many anime (Saiki S1/S2…) only exist subtitled, some films only dubbed. Offer the
                    // other version for this title; Réglages keep deciding the next titles. One hop only.
                    val other = otherVersion(chosenLanguage)
                    switchedFrom = VersionSwitch(chosenLanguage, playbackTarget?.seasonNumber)
                    language = other
                    resolve(play, false, target, other, allowAlternate = false)
                    detailError = "Pas de $chosenLanguage trouvée pour cet épisode : version $other proposée."
                    return@launch
                }
                if (sources.isEmpty()) {
                    detailError = "Aucun serveur disponible en $chosenLanguage. Actualisez les sources ou choisissez un autre épisode."
                }
                else if (play && !started) {
                    startBest(sources)
                }
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { detailError = "La source ne répond pas. ${e.message.orEmpty()}"
            } catch (e: Error) {
                // Native failures (WebView renderer, libtorrent linkage, OOM-adjacent) must
                // not take down the whole activity during source resolution.
                crashLog("ResolveSources", "Error native lors de la résolution : ${e.message}", e)
                detailError = "La recherche de source a échoué (erreur système). Réessayez ou choisissez une autre source."
            } finally { if (revision == resolveRevision) { streamLoading = false; launching = false } }
        }
    }
    resolveFromDetails = { refresh, target -> resolve(false, refresh, target) }

    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { query = it; page = Page.SEARCH }
    }
    // Vidrift is an embed: resolve its public API while the viewer is still choosing a
    // server, so the player does not have to spend the whole budget after the tap.
    val prewarmCandidate = sources.firstOrNull { it.mimeType == VIDRIFT_MIME_TYPE }
    LaunchedEffect(prewarmCandidate?.url, page) {
        if (page == Page.DETAIL && prewarmCandidate != null) prewarmPlaybackSource(prewarmCandidate)
    }
    val pairedHost by RemoteLink.target.collectAsState()
    var receivedPlayback by remember { mutableStateOf(false) }
    var remoteError by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        // Health checks are explicitly requested from Sources, not on every startup.
        if (context.isPairingScreen()) runCatching { RemoteLink.start(context) }
        for (command in RemoteLink.commands) {
            if (launching) continue
            try { when (command.action) {
                "key" -> remoteKeyCode(command.query)?.let { code ->
                    // The phone only stops playback: it never drives the TV's navigation.
                    if (command.query == "back") { if (page == Page.PLAYER) leavePlayer() }
                    else if (command.query.startsWith("volume_")) {
                        val audio = context.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
                        audio.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC,
                            if (command.query == "volume_up") android.media.AudioManager.ADJUST_RAISE else android.media.AudioManager.ADJUST_LOWER,
                            android.media.AudioManager.FLAG_SHOW_UI)
                    }
                }
                "toggle", "seek", "seek_by", "sleep" -> if (page == Page.PLAYER) { RemoteLink.playerCommands.trySend(command); Unit } else Unit
                // The label guards against a list that changed since the phone read it.
                "source" -> if (page == Page.PLAYER) sources.take(RemoteLink.MAX_REMOTE_SOURCES).getOrNull(command.position.toInt())
                    ?.takeIf { remoteSourceLabel(it) == command.query && it.url != source?.url }?.let { startPlayback(it) }
                "previous", "next" -> {
                    val entries = selected?.episodes.orEmpty().distinctBy { it.seasonNumber to it.number }
                    val index = entries.indexOfFirst { it.id == episode?.id }
                    val target = entries.getOrNull(index + if (command.action == "next") 1 else -1)
                    target?.let { resolve(true, target = it) }
                }
                // Torrent/offline sources cannot travel over the LAN: the TV resolves the title itself.
                "open" -> command.anime?.let { media ->
                    if (page == Page.PLAYER) leavePlayer()
                    detailJob?.cancel(); resolveJob?.cancel()
                    selected = media; episode = command.episode; language = command.language; switchedFrom = null
                    sources = emptyList(); detailError = ""; page = Page.DETAIL
                    resolve(true, target = command.episode ?: media.firstEpisode())
                }
                // The phone resolved the next episode before this one ends: the TV's own autoplay
                // then finds its sources ready instead of searching every site itself.
                "preload" -> command.anime?.let { manager.rememberSources(it, command.episode, command.language, command.sources) }
                "play" -> {
                    detailJob?.cancel(); resolveJob?.cancel()
                    receivedPlayback = true
                    selected = command.anime; episode = command.episode
                    language = command.language; switchedFrom = null
                    command.anime?.let { manager.rememberSources(it, command.episode, command.language, command.sources) }
                    sources = command.sources; source = sources.firstOrNull()
                    playerError = ""; page = Page.PLAYER
                }
            } } catch (e: CancellationException) { throw e }
            catch (_: Exception) { remoteError = "Commande TV impossible. Choisissez un autre lecteur ou relancez la commande." }
        }
    }
    LaunchedEffect(page) {
        if (page == Page.SOURCES && providerNames.isEmpty()) providerNames = manager.getProviderNames()
    }
    val syncNudge = remember { kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED) }
    DisposableEffect(library) {
        val prefs = context.getSharedPreferences("tvsama_library", 0)
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "history" || key == "hidden_resume" || key == "hidden_resume_times") { history = playableHistory(library.continuing()); recommendationHistory = library.history() }
            if (key == "favorites") favorites = playableCards(library.favorites())
            // A change made on this phone reaches the paired TV within a second or two.
            if (key in setOf("history", "hidden_resume_times", "favorites_at")) syncNudge.trySend(Unit)
            if (key == "search_matches") searchMatches = playableCards(library.searchMatches())
            if (key == "searches") recentSearches = library.searches()
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    // The phone does the work, the TV answers: on the remote page a tiny state poll every 1.5 s,
    // the library only when its fingerprint changed (or this phone changed it); elsewhere once a
    // minute. The TV never reads nor writes its library while nothing changes.
    LaunchedEffect(pairedHost, page == Page.REMOTE) {
        val remotePage = page == Page.REMOTE
        if (pairedHost != null && !context.isPairingScreen()) {
            var lastSync = 0L
            while (true) {
                try {
                    val known = context.getSharedPreferences("tvsama_settings", 0).getLong("remote_known", 0)
                    val state = if (remotePage) RemoteLink.poll(context) else null
                    if (state == null || state.library != known || System.currentTimeMillis() - lastSync > 60_000) {
                        RemoteLink.sync(context); lastSync = System.currentTimeMillis()
                    }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { }
                withTimeoutOrNull(if (remotePage) 1_500 else 60_000) { syncNudge.receive() }
            }
        }
    }
    LaunchedEffect(page, query, catalogLoading, catalog) {
        if (page == Page.SEARCH && query.isNotBlank() && !catalogLoading) {
            library.rememberSearchMatches(query, catalog.filter { item ->
                (listOf(item.title) + item.aliases).any { CatalogIdentity.title(it).contains(CatalogIdentity.title(query)) }
            })
        }
    }
    // Paired phone: only launching travels to the TV, and the user picks where to watch.
    var castTarget by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(page) { if (page != Page.PLAYER) { receivedPlayback = false; castTarget = null } }
    LaunchedEffect(castTarget) {
        if (castTarget != "tv" || page != Page.PLAYER || source == null) return@LaunchedEffect
        val media = selected ?: return@LaunchedEffect
        val chosen = source!!
        fun web(item: VideoSource) = Uri.parse(item.url).scheme in listOf("http", "https")
        // A torrent found first: give the other sites a few seconds, a web stream costs the TV nothing.
        if (streamLoading && sources.none(::web)) withTimeoutOrNull(12_000) {
            snapshotFlow { streamLoading to sources }.first { (loading, found) -> !loading || found.any(::web) }
        }
        val castable = remoteSources(chosen.takeIf(::web) ?: sources.firstOrNull(::web) ?: chosen, sources + chosen)
        try {
            RemoteLink.send(context, if (castable.isNotEmpty())
                RemoteCommand(action = "play", anime = media, episode = episode, sources = castable, language = language)
                else RemoteCommand(action = "open", anime = media, episode = episode, language = language))
            page = Page.REMOTE
            Toast.makeText(context, "Lecture lancée sur la télévision", Toast.LENGTH_SHORT).show()
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            castTarget = null
            page = if (media.tag == "Direct") returnPage else Page.DETAIL
            remoteError = "Lecture non envoyée : vérifiez que TvSama est ouvert sur la télévision (même Wi-Fi)."
        }
    }
    // Phone → TV: this phone finds the sources (it is usually the more powerful device), the TV
    // only plays them. Used by Suivant / Précédent and Reprendre on the remote page.
    var autoTv by remember { mutableStateOf(false) }
    // Phones play in landscape full screen, like any video app: the source strip and the
    // portrait layout left the controls cramped or hidden. A phone that sends the title to the
    // TV stays upright: the "Où regarder ?" choice and the remote are held in the hand.
    LaunchedEffect(page, castTarget, pairedHost) {
        if (context.isPairingScreen()) return@LaunchedEffect
        if (page == Page.PLAYER && !isFullscreen && (pairedHost == null || castTarget == "here")) {
            isFullscreen = true; setPlayerFullscreen(hostActivity, true)
        } else if (page == Page.REMOTE && isFullscreen) {
            isFullscreen = false; setPlayerFullscreen(hostActivity, false)
        }
    }
    // The TV's remote lists the servers of what plays; the phone may switch to one of them.
    LaunchedEffect(sources) { RemoteLink.playerSources = sources }
    var remoteBusy by remember { mutableStateOf("") }
    var prefetched by remember { mutableStateOf<Pair<String, List<VideoSource>>?>(null) }
    var prefetching by remember { mutableStateOf("") }
    var preloadSentAt by remember { mutableLongStateOf(0L) }
    LaunchedEffect(autoTv, page, source) {
        if (autoTv && page == Page.PLAYER && source != null && castTarget == null) { castTarget = "tv"; autoTv = false; remoteBusy = "" }
    }
    LaunchedEffect(autoTv, streamLoading, detailError) {
        if (autoTv && !streamLoading && detailError.isNotBlank()) { remoteBusy = detailError; autoTv = false }
    }
    fun sendToTv(media: Anime, target: Episode?, chosen: String) {
        val key = remoteMediaKey(media, target) + "|" + chosen
        val ready = prefetched?.takeIf { it.first == key }?.second
        if (ready != null) {
            prefetched = null
            scope.launch {
                try { RemoteLink.send(context, RemoteCommand(action = "play", anime = media, episode = target, sources = ready, language = chosen)); remoteBusy = "" }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { remoteBusy = "Télévision injoignable. Vérifiez qu’elle est allumée sur le même Wi-Fi." }
            }
            return
        }
        if (target == null && media.tag != "Film") { openDetails(media); return }
        selected = media; episode = target; language = chosen; switchedFrom = null
        autoTv = true; remoteBusy = "Recherche des serveurs sur ce téléphone…"
        resolve(true, target = target, chosenLanguage = chosen)
    }
    fun remoteEpisode(next: Boolean) {
        val playing = RemoteLink.snapshot.value.playback
        val media = playing.anime
        if (media == null) {
            // An older TV that does not describe its title: it moves on by itself.
            scope.launch { runCatching { RemoteLink.send(context, RemoteCommand(action = if (next) "next" else "previous")) } }
            return
        }
        val entries = media.episodes.distinctBy { it.seasonNumber to it.number }
        val index = entries.indexOfFirst { it.id == playing.episode?.id }
        val target = entries.getOrNull(index + if (next) 1 else -1) ?: return
        sendToTv(media, target, playing.language.ifBlank { language })
    }
    fun resumeOnTv(entry: SavedPlayback) {
        val media = entry.anime
        val target = media.episodes.firstOrNull { it.id == entry.episodeId }
            ?: media.episodes.firstOrNull { it.seasonNumber == entry.season && it.number == entry.number }
            ?: media.firstEpisode()
        sendToTv(media, target, language)
    }
    // Near the end of an episode on the TV, this phone resolves the next one and hands its
    // sources over: the TV's autoplay starts it from them instead of searching every site.
    val remoteSnapshot by RemoteLink.snapshot.collectAsState()
    LaunchedEffect(remoteSnapshot.playback.mediaKey, remoteSnapshot.playback.position / 15_000) {
        val playing = remoteSnapshot.playback
        val media = playing.anime ?: return@LaunchedEffect
        val remaining = playing.duration - playing.position
        if (context.isPairingScreen() || pairedHost == null || !playing.hasNext || playing.duration <= 0 || remaining !in 1..150_000) return@LaunchedEffect
        val entries = media.episodes.distinctBy { it.seasonNumber to it.number }
        val next = entries.getOrNull(entries.indexOfFirst { it.id == playing.episode?.id } + 1) ?: return@LaunchedEffect
        val chosen = playing.language.ifBlank { language }
        val key = remoteMediaKey(media, next) + "|" + chosen
        val ready = prefetched?.takeIf { it.first == key }
        if (ready != null) {
            // The TV keeps them two minutes: refreshed while the episode still runs.
            if (System.currentTimeMillis() - preloadSentAt > 90_000) scope.launch {
                runCatching { RemoteLink.send(context, RemoteCommand(action = "preload", anime = media, episode = next, sources = ready.second, language = chosen)) }
                preloadSentAt = System.currentTimeMillis()
            }
            return@LaunchedEffect
        }
        if (prefetching == key) return@LaunchedEffect
        prefetching = key
        scope.launch {
            try {
                val found = remoteSources(null, manager.resolveSources(media, next, chosen)).take(8)
                if (found.isNotEmpty()) {
                    prefetched = key to found
                    RemoteLink.send(context, RemoteCommand(action = "preload", anime = media, episode = next, sources = found, language = chosen))
                    preloadSentAt = System.currentTimeMillis()
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { }
            finally { if (prefetching == key) prefetching = "" }
        }
    }
    if (page == Page.PLAYER && source != null && pairedHost != null && !receivedPlayback && castTarget == null && !autoTv)
        AlertDialog(onDismissRequest = { castTarget = "here" }, title = { Text("Où regarder ?") },
            confirmButton = { Action("Sur la télévision", primary = true) { castTarget = "tv" } },
            dismissButton = { Action("Sur ce téléphone") { castTarget = "here" } })
    PairRequestPrompt()
    if (remoteError.isNotBlank()) AlertDialog(onDismissRequest = { remoteError = "" },
        title = { Text("Télécommande") }, text = { Text(remoteError) },
        confirmButton = { TextButton(onClick = { remoteError = "" }) { Text("Fermer") } },
        dismissButton = { TextButton(onClick = { RemoteLink.disconnect(context); remoteError = "" }) { Text("Délier") } })

    var searchFieldFocused by remember { mutableStateOf(false) }
    var pendingSearchSave by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(searchFieldFocused, query, catalogLoading, catalog, page) {
        if (page == Page.SEARCH && !searchFieldFocused && SearchHistoryPolicy.isRecordable(query) && !catalogLoading && catalog.isNotEmpty()) {
            val settled = query
            delay(SearchHistoryPolicy.BLUR_SETTLE_MS)
            if (page == Page.SEARCH && !searchFieldFocused && query == settled && catalog.isNotEmpty()) {
                library.rememberSearch(settled, hasResults = true)
                recentSearches = library.searches()
            }
        }
    }

    LaunchedEffect(query, category, generation, page == Page.HOME || page == Page.SEARCH) {
        if (page != Page.HOME && page != Page.SEARCH) return@LaunchedEffect
        val trimmedQuery = query.trim()
        if (page == Page.SEARCH && trimmedQuery.isNotEmpty() && trimmedQuery.length < SearchHistoryPolicy.MIN_QUERY_LENGTH) {
            catalogLoading = false; catalogError = ""
            return@LaunchedEffect
        }
        val key = "$category|$query"
        if (catalogKey == key && loadedCatalogKey == key && loadedGeneration == generation && catalog.isNotEmpty()) return@LaunchedEffect
        pageJob?.cancel(); loadingMore = false
        val rankedSearch = trimmedQuery.isNotEmpty()
        // Homonymous series told apart, cards that cannot say which one they are left out, and the
        // specials put back into their series (see SeriesEditions, SeriesSpecials).
        fun tidySearch(cards: List<Anime>): List<Anime> {
            if (!rankedSearch) return cards
            val (kept, links) = SeriesSpecials.fold(SeriesEditions.tidy(cards), SeriesCanon::cachedFor)
            SeriesSpecials.remember(context, links)
            return kept
        }
        val cached = if (rankedSearch) recentCatalogues[key]?.filter { isCatalogueMatch(it, trimmedQuery) }?.let(::tidySearch) else null
        // shortcut: saved cards are keyed by query only; cache filtered categories when their key is persisted.
        if (!cached.isNullOrEmpty()) { catalog = cached; catalogKey = key }
        else if (rankedSearch && page == Page.SEARCH && category == "Tous") {
            val saved = tidySearch(playableCards(library.cachedSearchMatches(trimmedQuery)).filter { isCatalogueMatch(it, trimmedQuery) })
            if (saved.isNotEmpty()) { catalog = saved; catalogKey = key }
        }
        if (rankedSearch && page == Page.SEARCH) {
            delay(if (LowResourceDevice.isLowResource(context)) StreamFlixProviderManager.SEARCH_DEBOUNCE_LOW_RESOURCE_MS
                else StreamFlixProviderManager.SEARCH_DEBOUNCE_MS)
        }
        if (page == Page.HOME && trimmedQuery.isEmpty() && loadedGeneration == -1) {
            // First home load: the release rows, resume row and cached feed paint first; the
            // provider round starts once the screen settled or as soon as the viewer scrolls.
            withTimeoutOrNull(if (discoveryCards.isNotEmpty()) 2_500L else 700L) {
                snapshotFlow { homeGridState.isScrollInProgress || homeGridState.firstVisibleItemIndex > 1 }.first { it }
            }
        }
        catalogLoading = true; catalogError = ""; catalogPage = 1; hasMore = true; pagingError = false; browseRoundHadNewCards = false
        if (catalogKey != key || !rankedSearch && page == Page.SEARCH) {
            catalog = emptyList()
        }
        catalogKey = key
        var latestPartial = emptyList<Anime>()
        // The official lists of the series named like the query, asked while the sites search: the
        // first results shown can already put each special into its series.
        val searchStarted = System.currentTimeMillis()
        val canonPrefetch = if (rankedSearch && page == Page.SEARCH)
            launch(kotlinx.coroutines.Dispatchers.IO) { SeriesCanon.prefetch(context, trimmedQuery) } else null
        suspend fun shownCards(cards: List<Anime>): List<Anime> {
            canonPrefetch?.takeIf { it.isActive }?.let { job ->
                withTimeoutOrNull((2_500 - (System.currentTimeMillis() - searchStarted)).coerceAtLeast(0)) { job.join() }
            }
            return tidySearch(cards)
        }
        try {
            val result = withTimeoutOrNull(if (rankedSearch) 20_000L else 10_000L) {
                manager.searchAllProviders(query, category, onPartial = { partial ->
                    if (catalogKey != key) return@searchAllProviders
                    // searchAllProviders already merges and ranks each partial catalogue. The gate and
                    // the ranking run off the main thread (they compare every card with the query).
                    val mergedPartial = if (rankedSearch) withContext(kotlinx.coroutines.Dispatchers.Default) {
                        Recommendations.rankSearchResults(shownCards(partial.filter { isCatalogueMatch(it, trimmedQuery) }), trimmedQuery)
                    } else partial
                    if (mergedPartial.isNotEmpty() && catalogKey == key) {
                        latestPartial = mergedPartial
                        if (rankedSearch) appendCatalogue(mergedPartial, key) else catalog = mergedPartial
                    }
                })
            } ?: latestPartial

            val finalRanked = withContext(kotlinx.coroutines.Dispatchers.Default) {
                val finalRelevant = if (rankedSearch) result.filter { isCatalogueMatch(it, trimmedQuery) } else result
                val merged = if (rankedSearch) shownCards(CatalogIdentity.merge(finalRelevant)) else CatalogIdentity.merge(finalRelevant)
                if (rankedSearch) Recommendations.rankSearchResults(merged, trimmedQuery)
                else rankCatalogue(merged, query)
            }
            if (catalogKey != key) return@LaunchedEffect
            if (finalRanked.isNotEmpty()) {
                if (rankedSearch) appendCatalogue(finalRanked, key) else catalog = finalRanked
                if (rankedSearch) {
                    recentCatalogues[key] = finalRanked.take(80)
                    if (recentCatalogues.size > 4) recentCatalogues.remove(recentCatalogues.keys.first())
                }
                loadedCatalogKey = key
                loadedGeneration = generation
                if (pendingSearchSave != null && pendingSearchSave.equals(trimmedQuery, ignoreCase = true)) {
                    library.rememberSearch(trimmedQuery, hasResults = true)
                    recentSearches = library.searches()
                    pendingSearchSave = null
                }
            } else if (latestPartial.isNotEmpty()) {
                catalog = latestPartial
                loadedCatalogKey = key
                loadedGeneration = generation
            } else if (catalogKey == key && catalog.isNotEmpty()) {
                catalogError = "Résultats enregistrés. Actualisez pour réessayer les fournisseurs."
            } else {
                catalog = emptyList()
                catalogError = "Aucun résultat disponible. Vérifiez les fournisseurs activés ou essayez une autre recherche."
            }
            if (!rankedSearch) browseRoundHadNewCards = catalog.isNotEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (catalogKey != key) return@LaunchedEffect
            if (latestPartial.isNotEmpty()) catalog = latestPartial
            else {
                catalog = emptyList()
                catalogError = "Catalogue indisponible. Vérifiez votre connexion puis réessayez."
            }
        } finally {
            if (catalogKey == key) catalogLoading = false
        }
    }
    /** A title opened from another title's page: Back comes back to that page. */
    fun openFromDetail(anime: Anime) {
        selected?.let { current -> if (cardKey(current) != cardKey(anime)) detailHistory.add(current to episode?.id) }
        openDetails(anime)
    }
    fun backFromDetail() {
        detailJob?.cancel(); resolveJob?.cancel()
        val previous = detailHistory.removeLastOrNull()
        if (previous != null) openDetails(previous.first, previous.second) else page = returnPage
    }
    BackHandler(page != Page.HOME || isFullscreen || showCinemaGrid || themeGridRow != null) {
        // Phones open the player directly in full screen: one Back leaves it.
        if (isFullscreen && (page != Page.PLAYER || context.isPairingScreen())) {
            isFullscreen = false
            setPlayerFullscreen(hostActivity, false)
        } else if (page == Page.HOME && themeGridRow != null) {
            themeGridRow = null; ScrollMemory.closeGrid()
        } else if (page == Page.HOME && showCinemaGrid) {
            showCinemaGrid = false; ScrollMemory.closeGrid()
        } else when (page) {
            Page.PLAYER -> leavePlayer()
            Page.DETAIL -> backFromDetail()
            Page.FAVORITES -> if (showWatched) showWatched = false else navigate(Page.HOME)
            Page.HISTORY -> navigate(Page.FAVORITES)
            Page.SOURCES -> navigate(Page.SETTINGS)
            else -> navigate(Page.HOME)
        }
    }
    BackHandler(menuExpanded && page != Page.PLAYER) {
        menuExpanded = false; menuHadFocus = false
        if (context.isTelevision()) scope.launch { withFrameNanos { }; runCatching { menuButtonFocus.requestFocus() } }
    }

    if (unavailableSources.isNotEmpty() && !inPip) AlertDialog(onDismissRequest = { unavailableSources = emptyList() },
        title = { Text("Sources indisponibles") },
        text = { Text(unavailableSources.joinToString("\n")) },
        confirmButton = { TextButton(onClick = { unavailableSources = emptyList(); navigate(Page.SOURCES) }) { Text("Voir les sources") } },
        dismissButton = { TextButton(onClick = { unavailableSources = emptyList() }) { Text("Fermer") } })
    Surface(Modifier.fillMaxSize(), color = if (page == Page.PLAYER) Color.Black else Ink) {
      // Titles follow the preferred version: VF shows French, VOSTFR the original (romanised).
      CompositionLocalProvider(LocalTitleLanguage provides language, ProviderAvailabilityRevision provides providerRevision) {
        if (page == Page.PLAYER && source != null && (pairedHost == null || receivedPlayback || castTarget == "here")) {
            Column(Modifier.fillMaxSize().then(if (inPip) Modifier else Modifier.safeDrawingPadding())) {
                val sourceStripAllowed = !inPip && sources.size > 1
                LaunchedEffect(sourceStripAllowed) { if (!sourceStripAllowed) sourceStripOpen = false }
                val sourceStripShown = sourceStripOpen && sourceStripAllowed
                // The player's « Sources » button: opens the strip above the picture (in full screen
                // too) and closes it; closed, the remote goes back to the button.
                val sourceChoice = remember(sources, source, currentQuality, sourceStripShown) {
                    PlayerSourceChoice(sources, source, currentQuality, shown = sourceStripShown, show = { open ->
                        sourceStripOpen = open
                        if (!open) scope.launch { withFrameNanos { }; runCatching { sourcesButtonFocus.requestFocus() } }
                    }, button = sourcesButtonFocus) { startPlayback(it) }
                }
                PlayerSourcesBar(sourceChoice)
                // Shown in full screen too: phones always play there and only saw a black picture.
                if (!inPip && playerError.isNotBlank()) {
                    Text(playerError, color = Color(0xFFFFB4AB), modifier = Modifier.padding(12.dp))
                    Row(Modifier.wheelHorizontalScroll().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        sources.filter { it.url != source?.url }.forEach { alternative -> Action("${alternative.provider} · ${alternative.name}") { source = alternative; currentQuality = "Détection…"; playerError = "" } }
                        if (selected?.let(::isOfflineCopy) == true) Action("Retour aux téléchargements") { leavePlayer() }
                        else Action("Actualiser") { if (selected?.tag == "Direct") page = returnPage else { page = Page.DETAIL; resolve(false, true) } }
                        Action("Fermer") { playerError = "" }
                    }
                }
                val playingAnime = selected
                val playingEpisode = episode
                val entries = playingAnime?.episodes.orEmpty().distinctBy { it.seasonNumber to it.number }
                val episodeIndex = entries.indexOfFirst { it.number == playingEpisode?.number && it.seasonNumber == playingEpisode?.seasonNumber }
                val offlineJob = offlineItems.getOrNull(offlineIndex)?.job?.takeIf { playingAnime?.let(::isOfflineCopy) == true }
                val offlineNext = if (offlineJob != null && offlineIndex + 1 < offlineItems.size) ({ playDownloaded(offlineItems, offlineIndex + 1) }) else null
                key(livePlaybackRevision) { CompositionLocalProvider(LocalPlayerSources provides sourceChoice) {
                    val playbackSource = source!!
                    TvSamaPlayer(source = playbackSource, anime = playingAnime, episode = playingEpisode, title = "${playingAnime?.title.orEmpty()}${playingEpisode?.title?.let { " · $it" }.orEmpty()}", poster = playingAnime?.poster.orEmpty(),
                    onBack = { leavePlayer() },
                    imdbId = playingAnime?.imdbId,
                    isMovie = playingAnime?.tag == "Film",
                    seasonNumber = if (playingAnime?.tag == "Film") 0 else playingEpisode?.introSeason ?: playingEpisode?.seasonNumber ?: 0,
                    episodeNumber = if (playingAnime?.tag == "Film") 0 else playingEpisode?.introNumber ?: playingEpisode?.number ?: 0,
                    onPrevious = if (offlineJob != null) { if (offlineIndex > 0) ({ playDownloaded(offlineItems, offlineIndex - 1) }) else null }
                        else if (playingAnime?.tag != "Film" && episodeIndex > 0) ({ resolve(true, target = entries[episodeIndex - 1]) }) else null,
                    onNext = if (offlineJob != null) offlineNext else if (playingAnime?.tag != "Film" && episodeIndex >= 0 && episodeIndex + 1 < entries.size) ({ resolve(true, target = entries[episodeIndex + 1]) }) else null,
                    onAutoNext = if (offlineJob != null) offlineNext.takeIf { autoplay } else if (autoplay && playingAnime?.tag !in listOf("Film", "Direct") && episodeIndex >= 0 && episodeIndex + 1 < entries.size)
                        ({ resolve(true, target = entries[episodeIndex + 1]) }) else null,
                    resumeAt = if (offlineJob != null) OfflineExtras.position(context, offlineJob.id) else playingAnime?.takeUnless { it.isLiveContent() }?.let { library.progress(it, playingEpisode) } ?: 0,
                    subtitlesEnabled = subtitlesEnabled,
                    offlineSegments = offlineSegments.takeIf { isOfflinePlayback(playbackSource) },
                    onActualQuality = { currentQuality = it },
                    onPrefetchNext = if (playingAnime?.tag == "Série" && episodeIndex >= 0 && episodeIndex + 1 < entries.size) ({
                        prefetchJob?.cancel()
                        val chosen = preferredSource ?: source
                        prefetchJob = scope.launch {
                            try { withTimeoutOrNull(15_000) {
                                val next = entries[episodeIndex + 1]
                                val candidates = manager.resolveSources(playingAnime, next, language)
                                choosePlaybackSource(candidates, chosen, language)?.let { nextSource ->
                                    // Same season pack: its start comes through the running torrent once
                                    // this episode is well along. Other sources: the first megabytes.
                                    if (nextSource.mimeType == "application/x-bittorrent") fr.nekotv.torrent.TorrentKeeper.planPreload(nextSource.url,
                                        nextSource.fileIndex, fr.nekotv.torrent.StreamQualityPicker.runtimeSeconds(playingAnime?.tag ?: "Série", playingAnime?.genres.orEmpty()),
                                        LowResourceDevice.isLowResource(context)) { DeviceLoad.busy(context) }
                                    else PlaybackCache.prefetch(context, nextSource)
                                }
                            } }
                            catch (e: CancellationException) { throw e }
                            catch (_: Exception) { }
                        }
                    }) else null,
                    isFullscreen = isFullscreen,
                    onControlsVisibleChange = { playerControlsVisible = it },
                    onToggleFullscreen = {
                        isFullscreen = !isFullscreen
                        setPlayerFullscreen(hostActivity, isFullscreen)
                    },
                    onProgress = { position, duration, creditsAt -> if (offlineJob != null) OfflineExtras.savePosition(context, offlineJob.id, position, duration) else playingAnime?.takeUnless { it.isLiveContent() || isOfflineCopy(it) }?.let { library.saveAsync(it, playingEpisode, position, duration, creditsAt) } },
                    modifier = Modifier.weight(1f).fillMaxWidth(), onError = playbackError@ { message ->
                        if (source != playbackSource) return@playbackError
                        crashLog("Lecteur", "${playbackSource.provider} ${playbackSource.language} ${playbackSource.quality} : $message")
                        // Offline copy: no online fallback, no source hunting — say the file itself failed.
                        if (isOfflinePlayback(playbackSource)) {
                            playerError = "Ce fichier téléchargé ne peut pas être lu sur cet appareil. Supprimez-le et téléchargez une autre source."
                            return@playbackError
                        }
                        source?.let { invalidateResolvedStream(it) }
                        playerError = message
                        if (message == SHORT_PROGRAM_ERROR || message == UNKNOWN_PROGRAM_ERROR) {
                            manager.rejectShortStream(playbackSource)
                            sources = sources.filterNot { it.url == playbackSource.url }
                            providerRevision++
                        }
                        if (message == LANGUAGE_MISMATCH_ERROR) {
                            sources = sources.filterNot { it.url == playbackSource.url }
                            providerRevision++
                        }
                        if (message.contains("démarré dans le délai") && playingAnime?.tag != "Direct") {
                            resolveJob?.cancel(); streamLoading = false; launching = false
                            playerError = "Aucun flux natif n’a démarré dans le délai imparti. Choisissez une autre source."
                            leavePlayer()
                            return@playbackError
                        }
                        val failed = playbackSource.url
                        if (playingAnime?.tag == "Direct") {
                            val serverId = source?.serverId?.takeIf { it.isNotBlank() }
                            serverId?.let { failedLiveServers.add(it) }
                            sources = sources.filter { it.url != failed }
                            val alternative = sources.firstOrNull()
                            if (alternative != null) { source = alternative; playerError = "" } else {
                                resolveJob?.cancel()
                                resolveJob = scope.launch {
                                    try {
                                        val next = resolveLiveEvent(context, playingAnime.id, failedLiveServers.toSet())
                                        sources = listOf(next); source = next; livePlaybackRevision++; playerError = ""
                                    } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                                        playerError = "Les lecteurs natifs de ce direct sont indisponibles. Actualisez pour réessayer."
                                    }
                                    catch (e: CancellationException) { throw e }
                                    catch (_: Exception) { playerError = "Les lecteurs natifs de ce direct sont indisponibles. Actualisez pour réessayer." }
                                }
                            }
                        }
                        playingAnime?.takeUnless { it.tag == "Direct" }?.let { animeForRetry ->
                            failed?.let { failedVideos.add(it) }
                            val candidates = sources.filter { it.url !in failedVideos }
                            val alternative = candidates.firstOrNull {
                                it.provider == source?.provider && it.mimeType != "application/x-bittorrent"
                            } ?: candidates.firstOrNull { it.mimeType != "application/x-bittorrent" }
                                ?: candidates.firstOrNull()
                            if (alternative != null) {
                                source = alternative; currentQuality = "Détection…"; playerError = ""
                            } else if (!retryUsed) {
                                retryUsed = true; prefetchJob?.cancel(); resolveJob?.cancel()
                                resolveJob = scope.launch {
                                    try {
                                        val refreshed = manager.resolveSources(animeForRetry, playingEpisode, language, refresh = true)
                                        sources = refreshed.filter { it.url !in failedVideos }
                                        if (sources.isEmpty() && PlaybackPrefs.alternateVersion(context)) {
                                            // Every reader of this version failed (e.g. multi-audio releases without
                                            // French audio): continue in the other version instead of stopping.
                                            val other = otherVersion(language)
                                            val alternate = manager.resolveSources(animeForRetry, playingEpisode, other)
                                                .filter { it.url !in failedVideos }
                                            if (alternate.isNotEmpty()) {
                                                detailError = "Pas de $language pour cet épisode : lecture en $other."
                                                switchedFrom = VersionSwitch(language, playingEpisode?.seasonNumber)
                                                language = other; sources = alternate
                                            }
                                        }
                                        if (sources.isNotEmpty()) { source = choosePlaybackSource(sources, null, language) ?: sources.first(); currentQuality = "Détection…"; playerError = "" }
                                        else playerError = if (message in listOf(SHORT_PROGRAM_ERROR, UNKNOWN_PROGRAM_ERROR, LANGUAGE_MISMATCH_ERROR))
                                            "$message Aucun autre serveur confirmé pour ce contenu." else
                                            "Aucun autre serveur lisible pour cet épisode. Choisissez une autre version ou réessayez plus tard."
                                    } catch (e: CancellationException) { throw e }
                                    catch (_: Exception) { playerError = "Les serveurs ne répondent pas. Réessayez plus tard." }
                                }
                            }
                        }
                    },
                    onEnded = {
                        val entries = selected?.episodes.orEmpty().distinctBy { it.seasonNumber to it.number }
                        val index = entries.indexOfFirst { it.number == episode?.number && it.seasonNumber == episode?.seasonNumber }
                        when (PlaybackEnd.decide(playingAnime?.tag, autoplay, offlineJob != null && offlineNext != null, index, entries.size)) {
                            PlaybackEnd.Next.COPY -> offlineNext?.invoke()
                            PlaybackEnd.Next.EPISODE -> resolve(true, target = entries[index + 1])
                            PlaybackEnd.Next.LEAVE -> leavePlayer()
                            PlaybackEnd.Next.STAY -> Unit
                        }
                    })
                } }
            }
        } else BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            val wide = maxWidth >= 840.dp
            val phone = !context.isTelevision() && androidx.compose.ui.platform.LocalConfiguration.current.smallestScreenWidthDp < 600
            Box(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().padding(horizontal = if (wide) 24.dp else 16.dp)) {
                    Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = if (wide) 16.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        // Menu, Rechercher and éclair: one family of boxes (same height, corners, edge and focus).
                        IconAction(R.drawable.ic_menu, "Menu", Modifier.focusRequester(menuButtonFocus).size(48.dp)) { menuExpanded = !menuExpanded }
                        Spacer(Modifier.width(if (wide) 20.dp else 10.dp))
                        BrandLockup(compact = !wide, modifier = if (wide) Modifier else Modifier.weight(1f))
                        if (wide) Spacer(Modifier.weight(1f))
                        if (phone) {
                            IconAction(R.drawable.ic_search, "Rechercher", Modifier.size(48.dp)) { navigate(Page.SEARCH) }
                        } else if (wide) {
                            IconAction(R.drawable.ic_search, "Rechercher", Modifier.height(48.dp), label = "Rechercher") { navigate(Page.SEARCH) }
                        }
                        Spacer(Modifier.width(8.dp))
                        if (pairedHost != null) IconAction(R.drawable.ic_pairing_bolt, "Ouvrir la télécommande", Modifier.size(48.dp), tint = Accent) { navigate(Page.REMOTE) }
                        else CastRouteButton(Modifier.size(48.dp))
                    }
                    if (!wide && !phone) IconAction(R.drawable.ic_search, "Rechercher", Modifier.fillMaxWidth().height(48.dp),
                        label = "Rechercher") { navigate(Page.SEARCH) }
                    if (!wide && menuExpanded) NavPillRow(page, pairedHost != null, menuFocus) { navigate(it); menuExpanded = false }

                    when (page) {
                        Page.REMOTE -> RemoteControls(onBack = { navigate(Page.HOME) }, resume = history, busy = remoteBusy,
                            onEpisode = ::remoteEpisode, onResume = ::resumeOnTv, onSearch = { remoteBusy = ""; navigate(Page.SEARCH) })
                        Page.HOME, Page.SEARCH -> {
                            val keyboard = LocalSoftwareKeyboardController.current
                            val focusManager = LocalFocusManager.current
                            val displayCinemaRows = remember(cinemaRows, featured, taste) {
                                // One "Au cinéma" row: this week, now showing, a few recent releases and coming soon together, without
                                // the regional releases the viewer never asked for.
                                val selection = cinemaSelection(cinemaRows) { SuggestionGate.allows(it, taste) }
                                if (selection.films.isNotEmpty()) listOf(selection)
                                else if (featured.isNotEmpty()) listOf(CinemaRow("Au cinéma", featured)) else emptyList()
                            }
                            val openedTheme = themeGridRow
                            if (page == Page.HOME && openedTheme != null) {
                                val live = if (openedTheme.title == DISCOVER_TITLE) ThemedCatalog.Row(null, DISCOVER_TITLE, openedTheme.tagline, discoveryCards.take(ThemedCatalog.PRELOADED), discoveryCards) else openedTheme
                                ThemeGridPage(live, themedCatalog, taste, wide, onBack = { themeGridRow = null; ScrollMemory.closeGrid() }, onOpen = { openDetails(it) },
                                    onNearEnd = if (live.title == DISCOVER_TITLE) ({ if (hasMore && !loadingMore) loadMore() }) else null, cardModifier = { cardModifier(it) })
                            } else if (page == Page.HOME && showCinemaGrid && displayCinemaRows.isNotEmpty()) {
                                // Like the other categories: a title opened from here comes back here.
                                ReleaseGridPage(
                                    rows = displayCinemaRows,
                                    wide = wide,
                                    onBack = { showCinemaGrid = false; ScrollMemory.closeGrid() },
                                    onOpen = { openDetails(it) },
                                    cardModifier = { cardModifier(it) }
                                )
                            } else {
                            val recentFocus = remember { FocusRequester() }
                            val categoryFocus = remember { FocusRequester() }
                            // Phone in landscape (~360 dp tall): the stacked header left no room for results.
                            val shortScreen = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 480
                            if (page == Page.SEARCH) {
                                val searchFocus = remember { FocusRequester() }
                                LaunchedEffect(Unit) { searchFocus.requestFocus(); keyboard?.show() }
                                // Compact search header: a small inline title (not the 34sp SectionTitle)
                                // so at least two rows of content cards stay visible above the fold.
                                if (!shortScreen) Text("Qu’allez-vous regarder ?", style = MaterialTheme.typography.titleMedium,
                                    color = Color.White, modifier = Modifier.padding(top = 4.dp, bottom = 2.dp))
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = query,
                                        onValueChange = { query = it },
                                        modifier = Modifier
                                            .weight(1f)
                                            .focusRequester(searchFocus)
                                            .onPreviewKeyEvent { event ->
                                                if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                                                    keyboard?.hide()
                                                    (if (recentSearches.isNotEmpty()) recentFocus else categoryFocus).requestFocus()
                                                    true
                                                } else false
                                            }
                                            .onFocusChanged { searchFieldFocused = it.isFocused },
                                        placeholder = { Text("Film, série, animation…") },
                                        singleLine = true,
                                        trailingIcon = if (query.isNotEmpty()) {
                                            { TextButton(onClick = { query = ""; catalogError = "" }) { Text("✕") } }
                                        } else null,
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                        keyboardActions = KeyboardActions(onSearch = {
                                            keyboard?.hide()
                                            focusManager.clearFocus()
                                            if (SearchHistoryPolicy.isRecordable(query)) {
                                                if (!catalogLoading && catalog.isNotEmpty()) {
                                                    library.rememberSearch(query, hasResults = true)
                                                    recentSearches = library.searches()
                                                } else {
                                                    pendingSearchSave = query.trim()
                                                }
                                            }
                                        })
                                    )
                                    Action("Micro") {
                                        try { voice.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fr-FR")) }
                                        catch (_: Exception) { catalogError = "La recherche vocale n’est pas disponible sur cet appareil." }
                                    }
                                }
                            }
                            if (page == Page.SEARCH && recentSearches.isNotEmpty() && (!shortScreen || query.isBlank())) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("Recherches récentes", color = Muted, fontSize = 11.sp)
                                        TextButton(onClick = { library.clearSearches(); recentSearches = emptyList() }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Tout effacer", fontSize = 11.sp) }
                                    }
                                    // Une seule rangée compacte pour laisser deux lignes de cartes visibles.
                                    recentSearches.chunked(6).take(1).forEach { row ->
                                        WheelLazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { items(row) { text ->
                                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clip(MaterialTheme.shapes.small).background(Color(0xFF1E1E1E))) {
                                                TextButton(modifier = if (text == row.first()) Modifier.focusRequester(recentFocus) else Modifier, onClick = {
                                                    query = text
                                                    library.rememberSearch(text, hasResults = true)
                                                    recentSearches = library.searches()
                                                    keyboard?.hide()
                                                    focusManager.clearFocus()
                                                }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text(text, maxLines = 1, fontSize = 12.sp) }
                                                TextButton(onClick = {
                                                    library.removeSearch(text)
                                                    recentSearches = library.searches()
                                                }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("×", color = Muted, fontSize = 12.sp) }
                                            }
                                        } }
                                    }
                                }
                            }
                            if (context.isTelevision() && catalog.isEmpty() && query.isBlank()) {
                                Text("Scannez le QR avec votre téléphone.", color = Muted)
                                Action("Parcourir le catalogue sur la TV") { generation++ }
                            }
                            val categories: @Composable () -> Unit = {
                                CategoryRail(category, firstItemFocus = if (page == Page.SEARCH) categoryFocus else null) {
                                    keyboard?.hide(); focusManager.clearFocus()
                                    when (it) { "TV" -> navigate(Page.TV); "Diffusions en direct" -> navigate(Page.LIVE); else -> category = it }
                                }
                            }
                            // Short screens: the category row scrolls away with the results (first grid item).
                            val compactCategories: @Composable () -> Unit = {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(Modifier.weight(1f)) { categories() }
                                    Action(if (catalogLoading) "…" else "↻", enabled = !catalogLoading) { generation++ }
                                }
                            }
                            // "Actualiser" sits on the filter line: one row less above the content.
                            if (!shortScreen) Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Box(Modifier.weight(1f)) { categories() }
                                Action(if (catalogLoading) "Chargement…" else "↻ Actualiser", enabled = !catalogLoading) { generation++ }
                            }
                            // A background refresh behind a feed already on screen stays silent (the
                            // "Actualiser" button reads "Chargement…"); the bar is only for empty screens.
                            if ((catalogLoading && !(page == Page.HOME && query.isBlank() && discoveryCards.isNotEmpty())) ||
                                (page == Page.HOME && query.isBlank() && catalog.isNotEmpty() && discoveryCards.isEmpty()))
                                BusyBar(Modifier.fillMaxWidth(), color = Color.White)
                            if (catalogError.isNotBlank() && catalog.isEmpty()) Text(catalogError, color = Muted, modifier = Modifier.padding(vertical = 14.dp))
                            val visibleCatalog = catalog.takeIf { catalogKey == "$category|$query" }.orEmpty()
                            val displayedCards = if (page == Page.HOME && query.isBlank()) {
                                if (discoveryCards.isNotEmpty()) discoveryCards else visibleCatalog
                            } else visibleCatalog
                            // Home ("Tous"): fixed rows, two or three themes drawn at each launch, then the endless "À découvrir" grid.
                            val homeRows = page == Page.HOME && query.isBlank() && category == "Tous"
                            val homeFeed = page == Page.HOME && query.isBlank()
                            val allCards = remember(displayedCards) { displayedCards.distinctBy(::cardKey) }
                            val uniqueCards = remember(allCards, homeFeed, discoveryLimit) { if (homeFeed) allCards.take(discoveryLimit) else allCards }
                            val homonyms = remember(uniqueCards, page) { if (page == Page.SEARCH) SeriesEditions.homonyms(uniqueCards) else emptySet() }
                            // Years of the series about to be shown, looked up quietly in the background.
                            LaunchedEffect(uniqueCards.size, page) {
                                val missing = uniqueCards.filter { SeriesYears.needs(it) && CatalogIdentity.title(it.title) !in seriesYears }.map { it.title }.take(48)
                                if (missing.isNotEmpty()) runCatching { SeriesYears.fill(context, missing) { key, year -> seriesYears[key] = year } }
                            }
                            if (homeFeed) LaunchedEffect(homeGridState, allCards.size) {
                                snapshotFlow {
                                    val info = homeGridState.layoutInfo
                                    (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 6
                                }.distinctUntilChanged().collect { nearEnd ->
                                    if (nearEnd && discoveryLimit < allCards.size) discoveryLimit += HOME_NEXT_WINDOW
                                }
                            }
                            LazyVerticalGrid(columns = GridCells.Adaptive(if (compactPosters) { if (wide) 125.dp else 110.dp } else { if (wide) 175.dp else 130.dp }), state = if (page == Page.HOME) homeGridState else searchGridState,
                                // Reaches into the margins (the rows inside slide under the page's edges), its sections on the edges.
                                modifier = Modifier.weight(1f).bleed(),
                                horizontalArrangement = Arrangement.spacedBy(14.dp + PosterInset * 2), verticalArrangement = Arrangement.spacedBy(18.dp),
                                contentPadding = PaddingValues(start = PosterBleed, end = PosterBleed, bottom = 32.dp)) {
                                if (shortScreen) item(key = "section:categories", contentType = "categories", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { compactCategories() }
                                if (page == Page.HOME) {
                                    // Films in cinemas: under « Tous » and « Films » only, not at the top of Séries or Animation.
                                    if (displayCinemaRows.isNotEmpty() && category in CINEMA_CATEGORIES) {
                                        displayCinemaRows.forEach { row ->
                                            item(key = "section:cinema:${row.title}", contentType = "cinema-row", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                                                ReleaseCarousel(row.title, row.films, wide, onOpen = { openDetails(it) }, onSeeAll = { showCinemaGrid = true },
                                                    badges = row.badges, tagline = cinemaTagline(row))
                                            }
                                        }
                                    } else {
                                        item(key = "section:featured", contentType = "featured", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                                            Box(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                                                if (cinemaError.isNotBlank()) Column(Modifier.background(Ink.copy(alpha = .94f)).padding(8.dp)) {
                                                    Text(cinemaError, color = Coral)
                                                    Action("Réessayer les sorties cinéma") { cinemaRevision++ }
                                                } else {
                                                    ReleaseRowSkeleton()
                                                }
                                            }
                                        }
                                    }
                                }
                                if (page == Page.HOME && history.isNotEmpty()) item(key = "section:resume", contentType = "resume", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                                    LaunchedEffect(history.size) {
                                        ResumeBackdrops.fill(context, history.take(12).map { it.anime }) { key, url -> resumeBackdrops[key] = url }
                                    }
                                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        RowHeading("Reprendre", if (history.size == 1) "1 titre en cours" else "${history.size} titres en cours")
                                        WheelLazyRow(state = resumeRowState, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                            items(history, key = { cardKey(it.anime) }) { entry -> ResumeCard(entry, backdrop = resumeBackdrops[ResumeBackdrops.key(entry.anime)] ?: ResumeBackdrops.known(context, entry.anime), onRemove = { library.hideResume(entry.anime); history = playableHistory(library.continuing()) }) { openDetails(entry.anime, entry.episodeId) } }
                                        }
                                    }
                                }
                                if (homeRows) {
                                    val tonight = themeRows.firstOrNull()?.takeIf { it.theme == null }
                                    // Two or three themes, drawn anew at each launch (the session order is already random).
                                    val drawn = themeRows.filter { it.theme != null }.take(if (ThemedCatalog.launchSeed % 2 == 0L) 2 else 3)
                                    fun skeleton(slot: String, title: String?) =
                                        item(key = "section:skeleton:$slot", contentType = "theme-row", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { ThemeRowSkeleton(title) }
                                    fun row(row: ThemedCatalog.Row) =
                                        item(key = "section:theme:${row.title}", contentType = "theme-row", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                                            ThemeCarousel(row, onOpen = { openDetails(it) }, onMore = { themeGridRow = row }, cardModifier = { cardModifier(it) })
                                        }
                                    // Rows still loading keep their place as skeletons: nothing moves when they arrive.
                                    val rowsLoading = themeRows.isEmpty() && !themeRowsFailed && themedCatalog.available
                                    when {
                                        forYouRow != null -> row(forYouRow!!)
                                        forYouPending && (recommendationHistory.isNotEmpty() || favorites.isNotEmpty()) -> skeleton("foryou", ForYou.TITLE)
                                    }
                                    if (tonight != null) row(tonight) else if (rowsLoading) skeleton("tonight", ThemedCatalog.TONIGHT_TITLE)
                                    if (drawn.isNotEmpty()) drawn.forEach { row(it) }
                                    else if (rowsLoading) { skeleton("theme1", null); skeleton("theme2", null) }
                                }
                                item(key = "section:discover", contentType = "section-header", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                                    Box(Modifier.fillMaxWidth().padding(top = if (page == Page.SEARCH) 4.dp else 12.dp, bottom = 2.dp)) {
                                        if (page == Page.SEARCH) Text("${visibleCatalog.size} titres", color = Muted, fontSize = 12.sp)
                                        else Text("À découvrir", style = MaterialTheme.typography.titleLarge)
                                    }
                                }
                                items(uniqueCards, key = ::cardKey, contentType = { "poster" }) { anime ->
                                    // One copy per card and year, not one per frame (a new object defeats skipping).
                                    val year = if (SeriesYears.needs(anime)) seriesYears[CatalogIdentity.title(anime.title)] else null
                                    val card = remember(anime, year) { if (year != null) withYear(anime) else anime }
                                    PosterCard(card, Modifier.bleed(PosterInset).then(cardModifier(anime)), query = if (page == Page.SEARCH) query else "",
                                        homonym = SeriesCanon.name(anime.title) in homonyms) {
                                        keyboard?.hide(); focusManager.clearFocus()
                                        if (page == Page.SEARCH && SearchHistoryPolicy.isRecordable(query)) {
                                            val recordedQuery = query.ifBlank { anime.displayTitle(language) }
                                            library.rememberSearch(recordedQuery, hasResults = true)
                                            recentSearches = library.searches()
                                        }
                                        openDetails(anime)
                                    }
                                }
                                if (hasMore && (!homeFeed || uniqueCards.size >= allCards.size) && (visibleCatalog.isNotEmpty() || query.isBlank() && !catalogLoading)) item(key = "section:more", contentType = "more", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                                    Action(if (loadingMore) "Chargement…" else if (pagingError) "Réessayer le chargement" else "Afficher davantage", enabled = !loadingMore) {
                                        loadMore()
                                    }
                                }
                            }
                            }
                        }
                        Page.DETAIL -> selected?.let { anime ->
                            val shownTitle = anime.displayTitle(language)
                            val resumePosition = remember(anime, episode, history) { library.progress(anime, episode) }
                            val inMyList = remember(anime, favorites) { favorites.any { LibraryStore.sameFavorite(it, anime) } }
                            val overview = remember(anime) {
                                try { SynopsisResolver.resolveOverview(anime) }
                                catch (e: Exception) { SynopsisResolver.ResolvedOverview("", "none") }
                                catch (e: Error) { SynopsisResolver.ResolvedOverview("", "none") }
                            }
                            // Only French text is shown: an English/Japanese provider synopsis is
                            // replaced by TMDb's public French one, or left out.
                            var frenchSynopsis by remember(anime.id) { mutableStateOf(FrenchSynopsis.cached(anime)) }
                            var similar by remember(anime.id) { mutableStateOf(DetailMemory.similar[anime.id]) }
                            var similarLoading by remember(anime.id) { mutableStateOf(false) }
                            var similarGrid by remember(anime.id) { mutableStateOf<ThemedCatalog.Row?>(null) }
                            var synopsisPending by remember(anime.id) { mutableStateOf(frenchSynopsis == null && !anime.isLiveContent()) }
                            LaunchedEffect(anime.id, overview.source) {
                                if (overview.source != "native" && frenchSynopsis == null && !anime.isLiveContent())
                                    frenchSynopsis = FrenchSynopsis.find(anime)
                                synopsisPending = false
                            }
                            val synopsis = if (overview.source == "native") overview.text else frenchSynopsis.orEmpty()
                            var showDownloadDialog by remember { mutableStateOf(false) }
                            var downloadEpisode by remember { mutableStateOf<Episode?>(null) }
                            var downloadState by remember(anime.id) { mutableStateOf<String?>(null) }
                            var seasonDownload by remember(anime.id) { mutableStateOf("") }
                            var downloadedEpisodes by remember(anime.id) { mutableStateOf<Map<String, String>>(emptyMap()) }
                            LaunchedEffect(anime.id, downloadState, seasonDownload) {
                                downloadedEpisodes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    OfflineDownloads.episodeStates(context, anime.id)
                                }
                            }
                            /**
                             * "Source automatique": resolves the episodes a few at a time, prefers a season
                             * pack shared by several of them (one torrent for all), then best quality and
                             * speed per episode. Also used without the option for whole seasons.
                             */
                            fun autoDownload(targets: List<Episode?>) {
                                if (seasonDownload.endsWith("…")) return
                                val version = versionForEpisode(language, switchedFrom, targets.firstOrNull()?.seasonNumber, retry = false)
                                val low = LowResourceDevice.isLowResource(context)
                                scope.launch {
                                    seasonDownload = if (targets.size > 1) "Recherche des sources de ${targets.size} épisodes…" else "Recherche de la meilleure source…"
                                    val gate = kotlinx.coroutines.sync.Semaphore(if (low) 2 else 4)
                                    var searched = 0
                                    val found = kotlinx.coroutines.coroutineScope {
                                        targets.map { chosen -> async<List<VideoSource>>(kotlinx.coroutines.Dispatchers.IO) {
                                            gate.acquire()
                                            try { manager.resolveSources(anime, chosen, version) }
                                            catch (e: CancellationException) { throw e }
                                            catch (_: Exception) { emptyList() }
                                            finally {
                                                gate.release()
                                                if (targets.size > 1) seasonDownload = "Recherche des sources : ${++searched}/${targets.size}…"
                                            }
                                        } }.awaitAll()
                                    }
                                    val packs = OfflineDownloads.seasonPacks(found)
                                    var queued = 0; var missing = 0
                                    targets.zip(found).forEach { (chosen, list) ->
                                        val best = OfflineDownloads.chooseAutoDownloadSource(list, version, low, packs)
                                        if (best == null) { missing++; return@forEach }
                                        val ep = chosen?.takeIf { anime.tag != "Film" }
                                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                            OfflineDownloads.download(context, best, downloadTitleFor(anime, ep, version), anime.id, anime.tag, downloadMetaFor(anime, ep, version))
                                        }.onSuccess { queued++; keepExtrasOffline(anime, ep, best, downloadTitleFor(anime, ep, version)); if (queued == 1) noteTaste(anime, TasteProfile.Signal.DOWNLOAD) }.onFailure { missing++ }
                                    }
                                    seasonDownload = when {
                                        queued == 0 -> "Aucune source $version téléchargeable."
                                        targets.size == 1 -> "Téléchargement lancé."
                                        else -> "$queued épisode(s) en téléchargement" + (if (missing > 0) " · $missing sans source $version" else "")
                                    }
                                    downloadState = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                        OfflineDownloads.contentDownloadState(context, anime.id)
                                    }
                                }
                            }
                            LaunchedEffect(anime.id) {
                                val savedState = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    OfflineDownloads.contentDownloadState(context, anime.id)
                                }
                                if (downloadState == null) downloadState = savedState
                            }
                            // "Voir plus" of a similar row: its endless grid in place of the page, Back returns here.
                            val openSimilar = similarGrid
                            BackHandler(openSimilar != null) { similarGrid = null; ScrollMemory.closeGrid() }
                            if (openSimilar != null) Box(Modifier.fillMaxWidth().weight(1f)) {
                                ThemeGridPage(openSimilar, themedCatalog, taste, wide, onBack = { similarGrid = null; ScrollMemory.closeGrid() },
                                    onOpen = { similarGrid = null; ScrollMemory.closeGrid(); openFromDetail(it) })
                            } else
                            LazyColumn(Modifier.weight(1f), state = remember(anime.id) { DetailMemory.list(anime.id) },
                                verticalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(bottom = 40.dp)) {
                                item { Action("‹ " + (detailHistory.lastOrNull()?.first?.displayTitle(language)
                                    ?: if (returnPage == Page.FAVORITES && showWatched) "Contenu visionné" else returnPage.label)) { backFromDetail() } }
                                if (!wide) item {
                                    Artwork(anime.poster.ifBlank { anime.banner }, shownTitle,
                                        Modifier.fillMaxWidth().height(170.dp), crop = false)
                                }
                                item {
                                    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                                        if (wide) Artwork(anime.poster, shownTitle, Modifier.width(175.dp).height(260.dp))
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                            Text(anime.tag.uppercase(), color = Accent, fontSize = 12.sp, letterSpacing = 2.sp)
                                            SectionTitle(shownTitle)
                                            // The year/genre line keeps its height while it loads: the buttons below never move.
                                            Box(Modifier.heightIn(min = 22.dp), contentAlignment = Alignment.CenterStart) {
                                                val period = ReleaseInfoFormatter.detailPeriod(anime)
                                                // Genres known on the device (TMDb facts of the card) show before the sites answer.
                                                val genres = remember(anime) { ReleaseInfoFormatter.detailGenres(TitleFacts.apply(context, anime)) }
                                                // The rating found from the card stays when the sites' details replace it:
                                                // they may bring another year or no ids at all.
                                                var imdb by remember(anime.tag, anime.id) { mutableStateOf<ImdbRatings.Rating?>(null) }
                                                LaunchedEffect(anime.imdbId, anime.tmdbId, anime.id, CatalogIdentity.effectiveYear(anime)) {
                                                    val imdbId = ImdbRatings.imdbIdFor(context, anime)
                                                    var found = withContext(kotlinx.coroutines.Dispatchers.IO) { ImdbRatings.lookup(context, imdbId) }
                                                    // First use: the index is built in the background, then the rating appears.
                                                    if (found == null && ImdbRatings.number(imdbId) != null && !ImdbRatings.available(context)) {
                                                        ImdbRatings.refreshIfStale(context)
                                                        found = withContext(kotlinx.coroutines.Dispatchers.IO) { ImdbRatings.lookup(context, imdbId) }
                                                    }
                                                    if (found != null) imdb = found
                                                }
                                                if (period != null || genres.isNotEmpty() || imdb != null)
                                                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                                        period?.let { Text(it, color = Muted, maxLines = 1) }
                                                        if (genres.isNotEmpty()) Text(genres.joinToString(" · "), color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.weight(1f, fill = false))
                                                        imdb?.let { ImdbScore(it) }
                                                    }
                                                else if (detailLoading) SkeletonBar(Modifier.width(200.dp).height(14.dp))
                                            }
                                            if (anime.metadataUrl?.contains("tvmaze") == true) Text("Données TVmaze · CC BY-SA", color = Muted, fontSize = 11.sp)
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                listOf("VF", "VOSTFR").forEach { version ->
                                                    Action(version, selected = language == version) {
                                                        language = version; switchedFrom = null
                                                        sources = emptyList(); detailError = ""
                                                        resolve(false, refresh = true, chosenLanguage = version, allowAlternate = false)
                                                    }
                                                }
                                            }
                                            Row(Modifier.wheelHorizontalScroll(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                // Fixed width: "Recherche des serveurs…" → "Regarder" must not slide "+ Ma liste" under the finger.
                                                Action(if (streamLoading && sources.isEmpty()) "Recherche des serveurs…" else if (anime.provider == "AlloCiné") "Rechercher une source" else if (resumePosition > 0) "Reprendre" else "Regarder",
                                                    Modifier.width(250.dp), primary = true, enabled = !streamLoading || sources.isNotEmpty()) {
                                                    if (sources.isNotEmpty()) { retryPlayback = { resolve(true, true) }
                                                        choosePlaybackSource(sources, preferredSource, language)?.let(::startPlayback)
                                                    }
                                                    else resolve(true, target = episode ?: library.resumeEpisode(anime))
                                                }
                                                Action(if (inMyList) "✓ Retirer de ma liste" else "+ Ma liste") {
                                                    if (!inMyList) noteTaste(anime, TasteProfile.Signal.FAVORITE)
                                                    library.setFavorite(anime, !inMyList)
                                                    favorites = playableCards(library.favorites())
                                                }
                                                if (anime.provider != "AlloCiné" && anime.tag == "Film") {
                                                    Action(when (downloadState) {
                                                        null -> "↓ Télécharger"
                                                        "Terminé" -> "✓ Téléchargé"
                                                        else -> "↓ $downloadState"
                                                    }, enabled = !detailLoading) {
                                                        if (PlaybackPrefs.autoDownloadSource(context)) autoDownload(listOf(episode ?: anime.episodes.firstOrNull()))
                                                        else if (sources.isNotEmpty()) showDownloadDialog = true
                                                        else resolve(false, target = episode ?: library.resumeEpisode(anime)).also { showDownloadDialog = true }
                                                    }
                                                }
                                            }
                                            // Synopsis after the buttons (as on Netflix): when it arrives late it pushes nothing.
                                            if (synopsis.isNotBlank()) {
                                                // Narrow screens: a long synopsis pushed the play button off screen.
                                                var expanded by remember(anime.id) { mutableStateOf(false) }
                                                var cut by remember(anime.id) { mutableStateOf(false) }
                                                Column(if (wide || !(cut || expanded)) Modifier else Modifier.clickable { expanded = !expanded }) {
                                                    Text(synopsis, color = Color(0xFFE0E0E0), maxLines = if (wide || expanded) Int.MAX_VALUE else 4,
                                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                                        onTextLayout = { if (!expanded) cut = it.hasVisualOverflow })
                                                    if (!wide && (cut || expanded)) Text(if (expanded) "Réduire" else "Lire la suite", color = Accent, fontSize = 13.sp)
                                                }
                                            }
                                            else if (synopsisPending || detailLoading) TextSkeleton(3)
                                            if (showDownloadDialog && sources.isNotEmpty()) {
                                                fr.nekotv.downloads.DownloadOptionsDialog(
                                                    sources = sources, language = language,
                                                    contentTitle = anime.displayTitle(language),
                                                    onConfirm = { selectedSource ->
                                                        val epForDownload = (downloadEpisode ?: episode)?.takeIf { anime.tag != "Film" }
                                                        val downloadTitle = downloadTitleFor(anime, epForDownload, language)
                                                        showDownloadDialog = false
                                                        downloadEpisode = null
                                                        downloadState = "En file"
                                                        scope.launch {
                                                            val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                                                OfflineDownloads.download(context, selectedSource, downloadTitle, anime.id, anime.tag, downloadMetaFor(anime, epForDownload, language))
                                                            }
                                                            if (selected?.id == anime.id) {
                                                                result.onFailure {
                                                                    detailError = "Téléchargement impossible : ${it.message.orEmpty()}"
                                                                    downloadState = null
                                                                }.onSuccess {
                                                                    noteTaste(anime, TasteProfile.Signal.DOWNLOAD)
                                                                    keepExtrasOffline(anime, epForDownload, selectedSource, downloadTitle)
                                                                    downloadState = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                                                        OfflineDownloads.contentDownloadState(context, anime.id)
                                                                    } ?: "En file"
                                                                }
                                                            }
                                                        }
                                                    },
                                                    onDismiss = { showDownloadDialog = false; downloadEpisode = null }
                                                )
                                            }
                                        }
                                    }
                                }
                                if (detailError.startsWith("Pas de ")) item { Text(detailError, color = Muted, fontSize = 13.sp) }
                                else if (detailError.isNotBlank()) item { Text(detailError, color = Color(0xFFFFB4AB)); Action("Réessayer") { if (detailLoading || anime.episodes.isEmpty() && anime.tag != "Film") openDetails(anime) else resolve(true, true) } }
                                // Episodes still loading: a skeleton of the list, not one episode growing into fifty.
                                if (anime.tag != "Film" && detailLoading && anime.episodes.size <= 1) item(key = "detail:episodes-skeleton") { ButtonsSkeleton(4) }
                                else if (anime.tag != "Film" && anime.episodes.isNotEmpty()) item {
                                    EpisodePicker(anime, library, episode,
                                        onSelect = { chosen -> episode = chosen; sources = emptyList(); detailError = ""; resolve(true, target = chosen) },
                                        onChoose = { chosen ->
                                            if (episode?.id != chosen.id || sources.isEmpty()) {
                                                episode = chosen; sources = emptyList(); detailError = ""
                                                resolve(false, refresh = true, target = chosen)
                                            }
                                        },
                                        onDownload = { chosen ->
                                            if (PlaybackPrefs.autoDownloadSource(context)) autoDownload(listOf(chosen))
                                            else {
                                                downloadEpisode = chosen
                                                resolve(false, target = chosen)
                                                showDownloadDialog = true
                                            }
                                        },
                                        onDownloadSeason = { number ->
                                            autoDownload(anime.episodes.filter { it.seasonNumber == number }.distinctBy { it.number }.sortedBy { it.number })
                                        },
                                        downloaded = downloadedEpisodes
                                    )
                                    if (seasonDownload.isNotBlank()) Text(seasonDownload, color = Muted, fontSize = 13.sp)
                                }
                                item {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Text("Versions et serveurs" + (episode?.takeIf { anime.tag == "Série" }
                                            ?.let { " · S${it.seasonNumber}E${it.number}" } ?: ""), style = MaterialTheme.typography.titleLarge,
                                            modifier = Modifier.weight(1f))
                                        Action(if (streamLoading) "Recherche…" else if (sources.isEmpty()) "Chercher" else "↻ Actualiser",
                                            enabled = !streamLoading) { resolve(false, true) }
                                    }
                                }
                                if (sources.isEmpty() && streamLoading && !launching) item(key = "detail:sources-skeleton") { ButtonsSkeleton(3) }
                                // A film still in cinemas: say why its copies look bad rather than let it seem random.
                                cinemaCopyNotice(FilmFacts.complete(anime), sources)?.takeIf { sources.isNotEmpty() }?.let { notice ->
                                    item(key = "detail:cinema-copies") { Text(notice, color = Muted, fontSize = 13.sp) }
                                }
                                items(sources, key = { video -> "${video.provider}|${video.url}|${video.fileIndex}|${video.language}" }) { video ->
                                    Action(sourceLabel(video, language, anime.displayTitle(language) +
                                        (episode?.takeIf { anime.tag == "Série" }?.let { " S${it.seasonNumber}E${it.number}" } ?: "")),
                                        Modifier.fillMaxWidth()) { startPlayback(video) }
                                }
                                // Similar titles on request (no cost until asked): saga, director, lead actor, "same spirit".
                                // Shown once a server is listed (not under the source skeletons); with the remote, focus stays put.
                                if (!anime.isLiveContent() && tmdbToken().isNotBlank() && (sources.isNotEmpty() || !streamLoading || similar != null)) {
                                    when (val state = similar) {
                                        null -> item(key = "detail:similar-button") {
                                            SimilarTitlesButton(Modifier.padding(top = 8.dp)) {
                                                similar = emptyList(); similarLoading = true
                                                scope.launch {
                                                    similar = runCatching { SimilarTitles(context).rows(anime) }.getOrDefault(emptyList())
                                                        .also { rows -> if (rows.isNotEmpty()) DetailMemory.similar[anime.id] = rows }
                                                    similarLoading = false
                                                }
                                            }
                                        }
                                        else -> {
                                            if (similarLoading) {
                                                item(key = "detail:similar-skeleton1") { ThemeRowSkeleton("Titres similaires") }
                                                item(key = "detail:similar-skeleton2") { ThemeRowSkeleton() }
                                            } else if (state.isEmpty()) item(key = "detail:similar-none") {
                                                Text("Aucun titre similaire trouvé.", color = Muted, fontSize = 13.sp)
                                            }
                                            state.forEach { row ->
                                                item(key = "detail:similar:${row.title}") {
                                                    ThemeCarousel(row, onOpen = { openFromDetail(it) }, onMore = { similarGrid = row }, showMore = row.more != null)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        Page.FAVORITES -> {
                            if (showWatched) {
                                val watched = remember(history) { library.completedContent() }
                                // Same place and arrow as on Reprendre and Sources: above the title.
                                Action("‹ Ma liste") { showWatched = false }
                                SectionTitle("Contenu visionné")
                                if (watched.isEmpty()) EmptyState("Aucun contenu terminé", "Les films et séries terminés apparaîtront ici.")
                                LazyVerticalGrid(GridCells.Adaptive(if (compactPosters) 125.dp else 175.dp), Modifier.weight(1f).bleed(),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp + PosterInset * 2), verticalArrangement = Arrangement.spacedBy(18.dp),
                                    contentPadding = PaddingValues(horizontal = PosterBleed)) {
                                    items(watched, key = { cardKey(it) }) { anime -> PosterCard(anime, Modifier.bleed(PosterInset)) { openDetails(anime) } }
                                }
                            } else {
                                // Title on the left, Reprendre and Contenu visionné on the right.
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.weight(1f)) { SectionTitle("Ma liste") }
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Action(if (history.isEmpty()) "Reprendre" else "Reprendre · ${history.size}", primary = history.isNotEmpty()) { navigate(Page.HISTORY) }
                                        Action("Contenu visionné") { showWatched = true }
                                    }
                                }
                                if (favorites.isEmpty()) EmptyState("Votre collection commence ici", "Ouvrez une fiche puis sélectionnez « + Ma liste ».")
                                LazyVerticalGrid(GridCells.Adaptive(if (compactPosters) 125.dp else 175.dp), Modifier.weight(1f).bleed(), horizontalArrangement = Arrangement.spacedBy(14.dp + PosterInset * 2), verticalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(horizontal = PosterBleed)) { items(favorites) { anime ->
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        PosterCard(anime, Modifier.bleed(PosterInset)) { openDetails(anime) }
                                        Action("Retirer", Modifier.fillMaxWidth()) {
                                            library.setFavorite(anime, false)
                                            favorites = playableCards(library.favorites())
                                        }
                                    }
                                } }
                            }
                        }
                        Page.HISTORY -> {
                            LaunchedEffect(history.size) {
                                ResumeBackdrops.fill(context, history.map { it.anime }) { key, url -> resumeBackdrops[key] = url }
                            }
                            Action("‹ Ma liste") { navigate(Page.FAVORITES) }
                            SectionTitle("Reprendre")
                            if (history.isEmpty()) EmptyState("Rien en cours pour le moment", "Vos lectures apparaîtront ici automatiquement.")
                            // Large cards, like the posters elsewhere: four or five per row on a TV.
                            LazyVerticalGrid(if (wide) GridCells.Adaptive(290.dp) else GridCells.Fixed(2), Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(22.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                                items(history, key = { cardKey(it.anime) }) { entry ->
                                    ResumeCard(entry, modifier = Modifier.fillMaxWidth(), large = wide,
                                        backdrop = resumeBackdrops[ResumeBackdrops.key(entry.anime)] ?: ResumeBackdrops.known(context, entry.anime), onRemove = { library.hideResume(entry.anime); history = playableHistory(library.continuing()) }) { openDetails(entry.anime, entry.episodeId) }
                                }
                            }
                        }
                        Page.TV, Page.LIVE -> Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                          // TV and live sport in one place, two tabs.
                          SegmentedTabs(listOf("Chaînes TV", "Sport en direct"), if (page == Page.TV) 0 else 1) { navigate(if (it == 0) Page.TV else Page.LIVE) }
                          key(page) { LiveScreen(tvOnly = page == Page.TV, modifier = Modifier.fillMaxWidth().weight(1f)) { event, videos ->
                            retryPlayback = {
                                resolveJob?.cancel()
                                launching = true
                                resolveJob = scope.launch {
                                    try {
                                        val next = resolveLiveEvent(context, event.url)
                                        sources = listOf(next); source = next; livePlaybackRevision++; page = Page.PLAYER
                                    } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                                        playerError = "Le flux direct n’a pas pu être résolu dans le lecteur TvSama."
                                    }
                                    catch (e: CancellationException) { throw e }
                                    catch (_: Exception) {
                                        playerError = "Le flux direct n’a pas pu être résolu dans le lecteur TvSama."
                                    }
                                    finally { launching = false }
                                }
                            }
                            selected = Anime(event.title, "Direct", emptyList(), id = event.url, provider = if (FrenchLiveTv.owns(event.url)) "TVradioZap" else "Streamed")
                            episode = null; sources = videos; source = videos.first(); returnPage = page; page = Page.PLAYER
                        } } }
                        Page.SOURCES -> Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Action("‹ Réglages") { navigate(Page.SETTINGS) }
                            SectionTitle("Sources")
                            Action(if (refreshingSources) "Actualisation…" else "↻ Actualiser adresses et catalogues", enabled = !refreshingSources && verifyingSource == null) { refreshSources() }
                            Action("Tester les lecteurs des sources activées", enabled = !refreshingSources && verifyingSource == null) { verifyMedia(null) }
                            if (refreshingSources) { BusyBar(Modifier.fillMaxWidth()); Action("Annuler") { refreshJob?.cancel(); refreshingSources = false } }
                            if (verifyingSource != null) {
                                Text("Test de $verifyingSource…", color = Muted)
                                Action("Annuler le test") { verifySourceJob?.cancel() }
                            }
                            providerNames.forEach { name ->
                                val external = manager.externalSource(name)
                                val enabled = remember(name, providerRevision) { manager.isProviderEnabled(name) }
                                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Column {
                                        val state = manager.sourceHealth()[name]
                                        val verified = enabled && state?.startsWith("✓") == true
                                        Text(name, fontWeight = FontWeight.SemiBold, color = if (verified) SourceGreen else Color.White)
                                        Text(if (!enabled) "Désactivée" else state ?: if (name == "Vidrift") "○ Lecteur officiel intégré · vérifié au lancement" else if (external != null) "○ Site web uniquement · pas de lecteur intégré" else "○ Pas encore testée · choisissez « Tester un lecteur »",
                                            color = when {
                                                !enabled -> Muted
                                                state?.startsWith("✕") == true -> Coral
                                                state?.startsWith("⚠") == true -> Color(0xFFFFC857)
                                                state?.startsWith("✓") == true -> SourceGreen
                                                else -> Muted
                                            },
                                            fontWeight = FontWeight.SemiBold)
                                        SourceAddressLines(name, providerRevision)
                                        external?.let {
                                            Text(it.limitation, color = Muted, fontSize = 12.sp, maxLines = 2)
                                        }
                                    }
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Action(if (enabled) "Activé" else "Désactivé", selected = enabled) { manager.setProviderEnabled(name, !enabled); unavailableSources = unavailableSources.filter(manager::isProviderEnabled); providerRevision++; generation++ }
                                        // Addresses: use the one found, open the site (validation, web catalogue), or type one's own.
                                        SourceAddressActions(name, providerRevision,
                                            openLabel = if (name == "Vidrift") "À propos" else if (external != null) "Catalogue web" else "Ouvrir le site",
                                            onChanged = { providerRevision++; generation++ }) { url -> sourceAccessRetry = null; sourceAccess = name to url }
                                        if (external == null && enabled) Action(if (verifyingSource == name) "Test du lecteur…" else "Tester un lecteur",
                                            enabled = verifyingSource == null && !refreshingSources) { verifyMedia(name) }
                                    }
                                }
                                HorizontalDivider(color = Line)
                            }
                            SourceDirectoryUi { providerRevision++; generation++ }
                            PersonalSources { custom -> selected = Anime(custom.name, "Flux personnel", emptyList(), id = custom.url); episode = null; source = custom; sources = listOf(custom); page = Page.PLAYER }
                            Spacer(Modifier.height(24.dp))
                        }
                        Page.SETTINGS -> TvSettings(preferredLanguage, { preferredLanguage = it; language = it; switchedFrom = null; library.setLanguage(it) }, autoplay, { autoplay = it; library.setAutoplay(it) },
                            historyBackup,
                            { library.clearHistory(); history = playableHistory(library.continuing()); recommendationHistory = library.history(); historyBackup = library.hasHistoryBackup() },
                            { library.restoreHistory(); history = playableHistory(library.continuing()); recommendationHistory = library.history(); historyBackup = library.hasHistoryBackup() },
                            onOpenSources = { navigate(Page.SOURCES) })
                        Page.DOWNLOADS -> fr.nekotv.downloads.DownloadsScreen(context, onPlayDownloaded = ::playDownloaded)
                        Page.MIX -> Box(Modifier.fillMaxWidth().weight(1f)) { MixPage(themedCatalog, taste, wide, discoveryCards, cardModifier = { cardModifier(it) }) { openDetails(it) } }
                        else -> Unit
                    }
                }
                if (wide && menuExpanded) {
                    // The page dims behind the panel; a tap outside closes it (not focusable: the remote stays in the menu).
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .55f))
                        .pointerInput(Unit) { detectTapGestures { menuExpanded = false } })
                    NavSidePanel(page, pairedHost != null, menuFocus,
                        Modifier.align(Alignment.CenterStart).width(264.dp).fillMaxHeight().background(Ink)
                            .drawBehind { drawLine(Line, androidx.compose.ui.geometry.Offset(size.width, 0f), androidx.compose.ui.geometry.Offset(size.width, size.height), 1.dp.toPx()) }
                            .onFocusChanged {
                                if (it.hasFocus) menuHadFocus = true else if (menuHadFocus) { menuExpanded = false; menuHadFocus = false }
                            }.focusGroup().verticalScroll(rememberScrollState()),
                        header = { BrandLockup() }) { navigate(it); menuExpanded = false }
                }
            }
        }
      }
    }
}

@Composable
private fun FeaturedCarousel(titles: List<Anime>, wide: Boolean, onOpen: (Anime) -> Unit) {
    if (titles.isEmpty()) return
    val pager = rememberPagerState(pageCount = { titles.size })
    val scope = rememberCoroutineScope()
    val motion = MotionEnabled.current
    var moveJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun move(direction: Int) {
        if (titles.size > 1) {
            val next = (pager.targetPage + direction + titles.size) % titles.size
            moveJob?.cancel()
            moveJob = scope.launch {
                if (motion) pager.animateScrollToPage(next, animationSpec = tween(350))
                else pager.scrollToPage(next)
            }
        }
    }
    Column {
        HorizontalPager(state = pager, key = { "${titles[it].provider}|${titles[it].id}" },
            modifier = Modifier.fillMaxWidth().horizontalPageWheel { move(it) }) { index ->
            Box(Modifier.graphicsLayer {
                val distance = kotlin.math.abs((pager.currentPage - index) + pager.currentPageOffsetFraction).coerceIn(0f, 1f)
                alpha = 1f - distance * 0.12f
            }) {
                Hero(titles[index], wide, active = index == pager.currentPage && !pager.isScrollInProgress) { onOpen(titles[index]) }
            }
        }
        if (titles.size > 1) Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                titles.indices.forEach { index ->
                    Box(Modifier.size(width = if (index == pager.currentPage) 18.dp else 6.dp, height = 3.dp)
                        .background(if (index == pager.currentPage) Accent else Line))
                }
            }
            Text("${pager.currentPage + 1} / ${titles.size}", color = Muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun Hero(anime: Anime, wide: Boolean, active: Boolean = true, onClick: () -> Unit) {
    val shown = anime.displayTitle(LocalTitleLanguage.current)
    Box(Modifier.fillMaxWidth().height(if (wide) 380.dp else 330.dp)) {
        Artwork(anime.banner.ifBlank { anime.poster }, shown, Modifier.fillMaxSize(), isBanner = true)
        // Keep the artwork readable: darken slightly the left side and the bottom.
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
            0f to Ink.copy(alpha = .45f),
            0.25f to Ink.copy(alpha = .20f),
            0.5f to Color.Transparent
        )))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to Color.Transparent,
            0.65f to Color.Transparent,
            1f to Ink.copy(alpha = .55f)
        )))
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth(.64f).padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // A solid badge stays crisp on top of the artwork instead of a tiny spaced-out
            // label that pixelates and disappears into the banner.
            Box(Modifier.background(Accent, androidx.compose.foundation.shape.RoundedCornerShape(4.dp))
                .padding(horizontal = 10.dp, vertical = 5.dp)) {
                Text("SORTIE CINÉMA", color = Ink, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
            }
            Text(shown, color = Color.White, fontSize = if (wide) 46.sp else 34.sp, lineHeight = if (wide) 50.sp else 38.sp,
                fontWeight = FontWeight.Black, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text((listOfNotNull(CatalogIdentity.effectiveYear(anime)?.toString(), anime.firstAired?.take(4)) + anime.genres.take(3)).distinct().joinToString(" · "),
                color = Color(0xFFE8E8E8), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Action("Découvrir  →", primary = true, enabled = active, onClick = onClick)
        }
    }
}

@Composable
private fun EpisodePicker(anime: Anime, library: LibraryStore, selected: Episode?, onSelect: (Episode) -> Unit,
    onChoose: (Episode) -> Unit,
    onDownload: ((Episode) -> Unit)? = null, onDownloadSeason: ((Int) -> Unit)? = null, reverseLayout: Boolean = false,
    /** "season|number" → "✓" when saved, or a short progress text. */
    downloaded: Map<String, String> = emptyMap()) {
    val episodes = anime.episodes
    val fallbackPoster = anime.poster
    val visibleEpisodes = episodes.distinctBy { "${it.seasonNumber}|${it.number}" }
    val seasons = visibleEpisodes.map { it.seasonNumber }.distinct().sortedWith(compareBy<Int> { it == 0 }.thenBy { it })
    var season by remember(episodes, selected?.seasonNumber) { mutableStateOf(selected?.seasonNumber?.takeIf { it in seasons } ?: seasons.firstOrNull()) }
    val listState = rememberLazyListState()
    val seasonEntries = visibleEpisodes.filter { it.seasonNumber == season }.sortedBy { it.number }
    LaunchedEffect(season, selected?.id) {
        // Another season opens on its first episode; the playing season on the current one.
        val index = if (selected?.seasonNumber == season) seasonEntries.indexOfFirst { it.number == selected?.number } else 0
        listState.scrollToItem(index.coerceAtLeast(0))
    }
    val context = LocalContext.current
    // Each episode's still, whichever copy (site, version) brought it.
    val stills = remember(episodes) { episodeStills(episodes) }
    // « Flouter l'aperçu » is chosen for this series only, on its page.
    var blurStills by remember(anime.imdbId, anime.title, anime.year) { mutableStateOf(StillBlur.isOn(context, anime)) }
    // When each season came out, from TMDb (one request per series, kept a week).
    val seasonDates by produceState(emptyMap<Int, String>(), anime.tmdbId, anime.id, anime.imdbId) {
        if (anime.tag != "Série") return@produceState
        // The official list (Cinemeta) first: it is the numbering of the episodes shown, and needs no key.
        SeriesCanon.cachedFor(anime)?.seasonDates?.takeIf { it.isNotEmpty() }?.let { value = it }
        TitleFacts.tmdbId(context, anime)?.let { id -> SeasonDates.of(context, id).takeIf { it.isNotEmpty() }?.let { value = it + value } }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Épisodes", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (stills.isNotEmpty()) {
                Text("Flouter l’aperçu", color = Muted, fontSize = 14.sp)
                CompositionLocalProvider(LocalCompactSettings provides true) {
                    SettingToggle(blurStills) { blurStills = it; StillBlur.set(context, anime, it) }
                }
            }
        }
        // On its own line, above the seasons: the season row keeps the whole width.
        val current = season
        if (onDownloadSeason != null && current != null) Action(if (current == 0) "↓ Tous les spéciaux" else "↓ Toute la saison $current") { onDownloadSeason(current) }
        WheelLazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(seasons, key = { it }) { number -> Action(SeasonDates.chip(number, seasonDates[number]), selected = season == number) { season = number } } }
        SeasonDates.upcoming(season?.let { seasonDates[it] })?.let { Text(it, color = Muted, fontSize = 13.sp) }
        WheelLazyRow(state = listState, horizontalArrangement = Arrangement.spacedBy(12.dp), reverseLayout = reverseLayout) {
            items(seasonEntries, key = { "${it.seasonNumber}|${it.number}" }) { entry ->
                var focused by remember(entry.id) { mutableStateOf(false) }
                Column(Modifier.width(260.dp).clip(RoundedCornerShape(8.dp))
                    .onFocusChanged { focused = it.isFocused }
                    .border(if (focused) 2.dp else 1.dp, if (focused) Color.White else if (selected?.id == entry.id) Accent else Line, RoundedCornerShape(8.dp))
                    .onPreviewKeyEvent { event ->
                        if (focused && event.key in listOf(Key.DirectionCenter, Key.Enter)) {
                            if (event.type == KeyEventType.KeyUp) onSelect(entry)
                            true
                        } else false
                    }
                    .clickable { onChoose(entry) }.padding(4.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Box(Modifier.fillMaxWidth().height(120.dp)) {
                        val still = stills["${entry.seasonNumber}|${entry.number}"]
                        Artwork(still ?: fallbackPoster, entry.title, Modifier.fillMaxSize(), isBanner = still != null,
                            blurred = blurStills && still != null && library.fraction(anime, entry) < 1f)
                    }
                    Text(if (entry.seasonNumber == 0) "Spécial ${entry.number}" else "S${entry.seasonNumber} · Épisode ${entry.number}", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text(episodeDisplayTitle(entry), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val progress = library.fraction(anime, entry)
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(), color = Accent)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Action("Voir", modifier = Modifier.weight(1f), selected = selected?.id == entry.id) { onSelect(entry) }
                        if (onDownload != null) {
                            val saved = downloaded["${entry.seasonNumber}|${entry.number}"]
                            Action(saved ?: "↓", modifier = Modifier.width(if (saved == null || saved == "✓") 48.dp else 72.dp).semantics {
                                contentDescription = if (saved == "✓") "Téléchargé" else "Télécharger ${entry.title}"
                            }, selected = saved == "✓") { if (saved == null) onDownload(entry) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonalSources(onPlay: (VideoSource) -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("sources", 0) }
    var entries by remember { mutableStateOf(prefs.getString("items", "").orEmpty().lines().filter { it.contains("|") }) }
    var showAdd by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    Text("Flux personnels", style = MaterialTheme.typography.titleLarge)
    Action("+ Ajouter un lien vidéo") { showAdd = true }
    entries.forEach { line ->
        val parts = line.split("|", limit = 2)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Action(parts[0], Modifier.weight(1f)) { onPlay(VideoSource(parts[0], parts[1], "VF", "Auto", "Personnel")) }
            Action("Retirer") { entries = entries - line; prefs.edit().putString("items", entries.joinToString("\n")).apply() }
        }
    }
    if (showAdd) AlertDialog(onDismissRequest = { showAdd = false }, title = { Text("Ajouter un flux") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(name, { name = it }, label = { Text("Nom") }, singleLine = true)
            OutlinedTextField(url, { url = it }, label = { Text("Lien HTTPS du média") }, singleLine = true)
            if (error.isNotBlank()) Text(error)
        }
    }, confirmButton = { TextButton(onClick = {
        val parsed = android.net.Uri.parse(url.trim())
        if (name.isBlank() || name.contains("|") || name.contains("\n") || parsed.scheme != "https" || parsed.host.isNullOrBlank() || url.contains("\n")) error = "Indiquez un nom et une adresse HTTPS valide."
        else { entries = entries + "${name.trim()}|${url.trim()}"; prefs.edit().putString("items", entries.joinToString("\n")).apply(); showAdd = false; name = ""; url = ""; error = "" }
    }) { Text("Ajouter") } }, dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Annuler") } })
}

/** Home categories that show the « Au cinéma » row. */
internal val CINEMA_CATEGORIES = setOf("Tous", "Films")

/** "season|number" → the first still any copy of that episode carries. */
internal fun episodeStills(episodes: List<Episode>): Map<String, String> =
    episodes.filter { it.poster.isNotBlank() }.groupBy { "${it.seasonNumber}|${it.number}" }.mapValues { it.value.first().poster }

/** Home poster windows: enough for the first screens, then 24 more each time the end nears. */
internal const val HOME_FIRST_WINDOW = 30
internal fun homeFirstWindow(lowResource: Boolean) = if (lowResource) 18 else HOME_FIRST_WINDOW
internal const val HOME_NEXT_WINDOW = 24

/** Downloaded copies play from Téléchargements; they never enter « Reprendre ». */
internal fun isOfflineCopy(anime: Anime) = anime.provider == "Téléchargement"

internal fun downloadTitleFor(anime: Anime, episode: Episode?, language: String) =
    anime.displayTitle(language) + (episode?.let { " · S${it.seasonNumber}E${it.number} ${it.title}" } ?: "")

internal fun downloadMetaFor(anime: Anime, episode: Episode?, language: String) =
    DownloadMeta(anime.displayTitle(language), anime.poster.ifBlank { anime.banner }, episode?.seasonNumber ?: 0, episode?.number ?: 0)

private val versionSuffix = Regex("""(?i)[\s·\-–(\[]*\b(VOSTFR|VOST|VF|VO|MULTI)\b[)\]]*\s*$""")

/**
 * Episode title without the version some catalogues glue to it ("Épisode 4 VOSTFR"): the version
 * actually played is chosen on the page and may differ. A bare "Épisode N" stays as is.
 */
internal fun episodeDisplayTitle(episode: Episode): String {
    var title = episode.title.trim()
    while (versionSuffix.containsMatchIn(title)) title = title.replace(versionSuffix, "").trim()
    // "Series name - 01 VOSTFR - 01" is a file name, not a title.
    if (fileNumberTitle.containsMatchIn(title)) return "Épisode ${episode.number}"
    return title.ifBlank { "Épisode ${episode.number}" }
}
private val fileNumberTitle = Regex("(?i)\\s-\\s*\\d{1,3}\\s*(?:vostfr|vf)\\s*-\\s*\\d{1,3}$")

internal const val DISCOVER_TITLE = "À découvrir"
