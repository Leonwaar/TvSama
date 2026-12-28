package fr.nekotv.torrent

import android.content.Context
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.libtorrent4j.AddTorrentParams
import org.libtorrent4j.ErrorCode
import org.libtorrent4j.FileStorage
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionHandle
import org.libtorrent4j.SessionManager
import org.libtorrent4j.swig.add_torrent_params
import org.libtorrent4j.swig.error_code
import org.libtorrent4j.swig.libtorrent
import java.io.File

/**
 * Gère la session libtorrent : création, vérification et arrêt.
 * Le câblage libtorrent4j permet la lecture de torrents en temps réel
 * en local, sans passer par un serveur distant.
 *
 * Singleton : une seule session libtorrent est partagée entre toutes les lectures torrent
 * afin de ne pas saturer le CPU ni ouvrir plusieurs sockets natifs. Le nombre maximal de
 * connexions peers est limité (peerLimit) pour rester dans le budget d'un appareil
 * à ressources réduites.
 */
class TorrentSession(context: Context, private val peerLimit: Int,
    private val storageDir: File = File(context.cacheDir, "torrents"),
    /** The download queue: it gives way to anything the user is watching. */
    private val background: Boolean = false) {
    companion object {
        /** Sessions opened to watch something. Only one native session may run at a time: the
         *  bundled OpenSSL is not thread-safe (see startSession), and playback needs the bandwidth. */
        val watching = MutableStateFlow(0)
        /** True while the download queue holds a native session. */
        val downloading = MutableStateFlow(false)
        /** Native stops still running on [STOPPER]: a new session waits for them (one native session at a time). */
        val stopping = MutableStateFlow(0)
        /** The slow native stops, one after the other, off the interface thread. */
        private val STOPPER = java.util.concurrent.Executors.newSingleThreadExecutor { task ->
            Thread(task, "torrent-stop").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
        }

        /** Open public trackers: a magnet that relies on the DHT alone can take a minute to find peers.
         *  Renewed in the background (TrackerList): trackers close over the years. */
        internal val publicTrackers get() = TrackerList.all()

        internal fun withPublicTrackers(magnet: String): String {
            if (!magnet.startsWith("magnet:?")) return magnet
            val present = Regex("[?&]tr=([^&]+)").findAll(magnet).map { java.net.URLDecoder.decode(it.groupValues[1], "UTF-8") }.toSet()
            return magnet + publicTrackers.filter { it !in present }.joinToString("") { "&tr=" + java.net.URLEncoder.encode(it, "UTF-8") }
        }

        /** Settings of every session (watching and downloads): peers, DHT, trackers, streaming timeouts. */
        internal fun streamingSettings(peerLimit: Int): org.libtorrent4j.SettingsPack {
            val settings = org.libtorrent4j.SettingsPack()
            // Configuration complète : pairs, DHT, LSD, limites
            if (peerLimit > 0) {
                settings.connectionsLimit(peerLimit)
            }
            // Activer DHT (découverte décentralisée) et LSD (détection locale)
            settings.setEnableDht(true)
            settings.setEnableLsd(true)
            // Nœuds de bootstrap DHT connus (réseau BitTorrent principal)
            settings.setDhtBootstrapNodes(
                "router.bittorrent.com:6881,dht.transmissionbt.com:6881,router.utorrent.com:6881"
            )
            // Limites actives (DHT, LSD, trackers)
            settings.activeDhtLimit(50)
            settings.activeLsdLimit(30)
            settings.activeTrackerLimit(10)
            // libtorrent4j 2.1.0-39 bundles an OpenSSL built without thread safety: hashing
            // pieces on several threads corrupts memory and kills the app. Zero disk and
            // hash threads make libtorrent do that work on its single network thread.
            settings.setInteger(org.libtorrent4j.swig.settings_pack.int_types.aio_threads.swigValue(), 0)
            settings.setInteger(org.libtorrent4j.swig.settings_pack.int_types.hashing_threads.swigValue(), 0)
            // Streaming: give up on a stalled peer quickly and ask every tracker at once.
            settings.setInteger(org.libtorrent4j.swig.settings_pack.int_types.request_timeout.swigValue(), 10)
            settings.setInteger(org.libtorrent4j.swig.settings_pack.int_types.piece_timeout.swigValue(), 8)
            settings.setInteger(org.libtorrent4j.swig.settings_pack.int_types.peer_connect_timeout.swigValue(), 7)
            settings.setBoolean(org.libtorrent4j.swig.settings_pack.bool_types.announce_to_all_trackers.swigValue(), true)
            settings.setBoolean(org.libtorrent4j.swig.settings_pack.bool_types.announce_to_all_tiers.swigValue(), true)
            settings.setBoolean(org.libtorrent4j.swig.settings_pack.bool_types.strict_end_game_mode.swigValue(), false)
            // A peer that could send a whole piece within 20 s (libtorrent's default) got all its
            // blocks: 8 blocks for a 6 KB/s peer is a 20 s wait for the piece the player needs.
            settings.setInteger(org.libtorrent4j.swig.settings_pack.int_types.whole_pieces_threshold.swigValue(), 2)
            return settings
        }

        /**
         * Whether to keep waiting for the file's first piece. Past the usual 18 s, a torrent whose
         * data flows fast enough to bring a whole piece within ~15 s gets up to 45 s: large releases
         * use 8–32 MB pieces, which a fixed wait abandoned at 14 MB/s with 42 seeds.
         */
        internal fun keepWaitingForStart(elapsedMs: Long, rateBytesPerSecond: Long, pieceBytes: Int): Boolean = when {
            elapsedMs < 18_000 -> true
            elapsedMs >= 45_000 -> false
            else -> rateBytesPerSecond >= maxOf(64 * 1024L, pieceBytes / 15L)
        }

        /** Whether to keep waiting for the metadata: 12 s, or 20 s while peers are connected. */
        internal fun keepWaitingForMetadata(elapsedMs: Long, peers: Int, longWait: Boolean): Boolean = when {
            longWait -> elapsedMs < 90_000
            elapsedMs < 12_000 -> true
            else -> peers > 0 && elapsedMs < 20_000
        }

        /** A connected peer as seen by [tricklers]: address, payload rate (bytes/s), blocks (16 KB) we wait for. */
        internal data class PeerRate(val address: String, val rate: Int, val queued: Int)

        /**
         * Peers to drop while watching, checked every second. libtorrent leaves a block with a peer
         * as long as that peer sends anything: on Sintel (40 peers, 1.5 MB/s) the last block of the
         * piece the player needed stayed 13 to 34 s with peers sending 1 to 4 KB/s, and the first
         * image came after 30 to 37 s. A peer holding our requests is dropped when, three seconds in
         * a row, it sends less than 1/40 of the torrent's rate (at least 8 KB/s) or would need more
         * than 6 s to send what we asked (a fast peer that slowed down with a long queue), while
         * three other peers deliver; at most a quarter of the peers at once, and never below eight
         * peers, so a small swarm keeps every peer it has. With this: 14 to 23 s.
         */
        internal fun tricklers(peers: List<PeerRate>, strikes: MutableMap<String, Int>): List<String> {
            val total = peers.sumOf { it.rate.toLong() }
            val slow = maxOf(8 * 1024L, total / 40)
            val room = minOf(peers.size / 4, peers.size - 8)
            if (room <= 0 || peers.count { it.rate >= slow } < 3) { strikes.clear(); return emptyList() }
            val holding = peers.filter { it.queued > 0 && (it.rate < slow || it.queued * 16_384L > it.rate * 6L) }.map { it.address }.toSet()
            strikes.keys.retainAll(holding)
            holding.forEach { strikes.merge(it, 1, Int::plus) }
            return holding.filter { (strikes[it] ?: 0) >= 3 }.take(room).onEach(strikes::remove)
        }

        /**
         * Pieces asked for as soon as the metadata is known, besides the first one: about 1 MB of the
         * head (players read ahead before seeking), and the tail where the index lives. An MP4 keeps
         * its index (moov, 0.5 % of a film) at the end and plays nothing without it: 1 % of the file,
         * 1 to 8 MB. Other containers only need their last pieces.
         */
        internal fun startPieces(firstPiece: Int, lastPiece: Int, pieceSize: Int, fileSize: Long, mp4: Boolean): Pair<IntRange, IntRange> {
            val piece = pieceSize.coerceAtLeast(16 * 1024).toLong()
            val head = (1024L * 1024 / piece).toInt().coerceIn(2, 8)
            val tailBytes = if (mp4) (fileSize / 100).coerceIn(1024L * 1024, 8L * 1024 * 1024) else 2 * piece
            val tail = ((tailBytes + piece - 1) / piece).toInt().coerceAtLeast(2)
            val headRange = firstPiece + 1..minOf(lastPiece, firstPiece + head - 1)
            val tailRange = maxOf(headRange.last + 1, lastPiece - tail + 1)..lastPiece
            return headRange to tailRange
        }

        /**
         * Bytes from the start of the file to hold before the player opens it: a few seconds of
         * video when the swarm is fast, more when it barely keeps up (fewer stalls later). The
         * bitrate is the file's size over its expected running time.
         */
        internal fun startBuffer(fileSize: Long, runtimeSeconds: Int, rateBytesPerSecond: Long): Long {
            val bitrate = fileSize / runtimeSeconds.coerceAtLeast(600)
            val seconds = when {
                rateBytesPerSecond >= bitrate * 3 / 2 -> 6
                rateBytesPerSecond >= bitrate -> 15
                else -> 30
            }
            return (bitrate * seconds).coerceIn(1L shl 20, 48L shl 20).coerceAtMost(fileSize)
        }

        /** Longest wait for that buffer once the first piece is there: past it, playback starts anyway. */
        internal const val BUFFER_WAIT_MS = 40_000L

        /** Pieces to request ahead of the playhead: about 24 MB, at least 8 pieces, at most 64. */
        /** The current file is far enough along to start fetching the next one. */
        internal fun preloadReady(downloaded: Long, size: Long, threshold: Float): Boolean =
            size > 0 && downloaded.toDouble() / size >= threshold

        /** The next file's start buffer and tail, minus the pieces shared with the file being watched. */
        internal fun preloadPieces(first: Int, bufferEnd: Int, head: IntRange, tail: IntRange, current: IntRange): List<Int> =
            ((first..maxOf(bufferEnd, head.last)) + tail).distinct().filter { it !in current }

        internal fun readAheadWindow(piece: Int, pieceSize: Int, total: Int): IntRange {
            val count = (24L * 1024 * 1024 / pieceSize.coerceAtLeast(16 * 1024)).toInt().coerceIn(8, 64)
            return piece until minOf(total, piece + count)
        }
    }
    @Volatile private var lastReadPiece = -1
    /** Best smoothed download rate seen while watching, learnt by TorrentBandwidth at the end. */
    @Volatile private var peakRate = 0L
    private val counted = java.util.concurrent.atomic.AtomicBoolean(false)
    // Never the main thread: every libtorrent call waits for the session's lock, which a busy
    // download holds for seconds; on the main thread that froze the whole app (opening a title).
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val context: Context

    val state = MutableStateFlow<TorrentState>(TorrentState.Idle)

    /** What the loading screen shows: the step, how much of the start is there, the speed and peers. */
    data class StartProgress(val step: Step = Step.Peers, val fraction: Float = 0f, val rate: Long = 0, val peers: Int = 0) {
        enum class Step { Peers, Start, Buffer }
    }
    val startProgress = MutableStateFlow(StartProgress())
    /** Most peers connected at once while watching: a swarm too small says nothing about the connection. */
    @Volatile private var peakPeers = 0
    private val _availableFiles = MutableStateFlow<List<TorrentFile>>(emptyList())
    val availableFiles: StateFlow<List<TorrentFile>> = _availableFiles.asStateFlow()

    private var sessionManager: SessionManager? = null
    private var sessionHandle: SessionHandle? = null
    private var torrentHandle: org.libtorrent4j.TorrentHandle? = null
    private val activeTorrents = mutableSetOf<String>()
    /** Local stream URL per active magnet, so a re-resolution of the same torrent reuses it. */
    private val localUrls = java.util.concurrent.ConcurrentHashMap<String, String>()
    private var streamServer: TorrentStreamServer? = null

    /**
     * Watching: a folder of its own, deleted when playback ends (a film can weigh several GB and
     * Android only clears the cache when storage is nearly full). Leftovers of a session killed
     * before its clean-up are removed when the next one starts. The download queue keeps its folder.
     */
    private val downloadDirLazy = lazy {
        if (background) storageDir.apply { mkdirs() }
        else File(storageDir, "watch-${System.currentTimeMillis()}").also { current ->
            storageDir.listFiles()?.filter { it != current }?.let(::deleteInBackground)
            current.mkdirs()
        }
    }
    val downloadDir: File by downloadDirLazy
    private fun downloadDirCreated() = downloadDirLazy.isInitialized()

    private fun deleteInBackground(files: List<File>) {
        if (files.isEmpty()) return
        // Deleting gigabytes takes time: never on the main thread (stopSession runs from onDispose).
        Thread({ files.forEach { runCatching { it.deleteRecursively() } } }, "torrent-cleanup").apply { priority = Thread.MIN_PRIORITY }.start()
    }

    private val initialized = Mutex(locked = true)

    init {
        this.context = context
    }

    init { TrackerList.ensureLoaded(context.getSharedPreferences("tvsama_settings", Context.MODE_PRIVATE)) }

    fun startSession() {
        if (!initialized.isLocked) return
        state.value = TorrentState.Idle
        if (background) downloading.value = true
        else if (counted.compareAndSet(false, true)) watching.update { it + 1 }
        job = scope.launch {
            withContext(Dispatchers.IO) {
                try {
                    // The previous session may still be closing on its own thread.
                    withTimeoutOrNull(10_000) { stopping.first { it == 0 } }
                    if (!background) withTimeoutOrNull(5_000) { downloading.first { !it } }
                    sessionManager = SessionManager()
                    // libtorrent 2 maps whole files into memory (mmap) by default: a season pack being
                    // downloaded counted as 2.7 GB of the app's RAM, enough for Android to kill it on a
                    // projector. POSIX file I/O writes through small buffers and keeps memory flat.
                    sessionManager?.start(org.libtorrent4j.SessionParams().apply { setPosixDiskIO() })
                    sessionHandle = SessionHandle(sessionManager!!.swig())

                    val settings = streamingSettings(peerLimit)
                    sessionHandle?.applySettings(settings)

                    streamServer = TorrentStreamServer(this@TorrentSession).apply { start() }

                    state.value = TorrentState.Idle
                    // Ajouter les nœuds bootstrap après que la session soit prête
                    sessionHandle?.addDhtNode(org.libtorrent4j.Pair("router.bittorrent.com", 6881))
                    sessionHandle?.addDhtNode(org.libtorrent4j.Pair("dht.transmissionbt.com", 6881))
                    sessionHandle?.addDhtNode(org.libtorrent4j.Pair("router.utorrent.com", 6881))

                } catch (e: Throwable) {
                    // UnsatisfiedLinkError compris : la bibliothèque native absente ne doit pas fermer l'app.
                    state.value = TorrentState.Error
                    fr.nekotv.crashLog("Torrent", "Session torrent impossible : $e", e)
                } finally {
                    initialized.unlock()
                }
            }
        }
    }

    suspend fun addTorrent(magnetUri: String, preferredFileIndex: Int = -1,
        requireFirstPiece: Boolean = true,
        /** Expected running time of the video, for the start buffer (see [startBuffer]). */
        runtimeSeconds: Int = 45 * 60): String? = withContext(Dispatchers.IO) {
        initialized.withLock { }
        // The torrent's hash, not the link: two episodes of a pack can differ by their trackers.
        val torrentKey = TorrentKeeper.infoHash(magnetUri) ?: magnetUri
        // Already downloading this magnet: reuse its local URL instead of failing.
        val cacheKey = "$torrentKey#$preferredFileIndex"
        localUrls[cacheKey]?.let { return@withContext it }
        // Same season pack, another episode (the session kept by TorrentKeeper): re-prioritise the
        // running torrent, then wait for its start like a new one; a preloaded start is already there.
        if (torrentKey in activeTorrents && preferredFileIndex >= 0) {
            val th = torrentHandle ?: return@withContext null
            val count = _availableFiles.value.size
            if (preferredFileIndex < count) try {
                preloadJob?.cancel(); preloadJob = null
                startProgress.value = StartProgress(StartProgress.Step.Buffer, 0f, downloadRate(), peakPeersNow(th))
                // Coming back to an earlier file goes through here again: it is ignored once left.
                localUrls.keys.removeAll { it.startsWith("$torrentKey#") }
                // The old playhead's deadlines would compete with the new episode's start.
                th.clearPieceDeadlines()
                lastReadPiece = -1
                th.prioritizeFiles(Array(count) { if (it == preferredFileIndex) Priority.TOP_PRIORITY else Priority.IGNORE })
                servedFileIndex = preferredFileIndex
                val url = "http://127.0.0.1:${streamServer?.listeningPort ?: 8080}/$preferredFileIndex"
                val firstPiece = pieceFor(preferredFileIndex, 0L)
                if (firstPiece != null) {
                    requestStart(th, preferredFileIndex, firstPiece)
                    if (requireFirstPiece) awaitStartBuffer(th, preferredFileIndex, firstPiece, runtimeSeconds)
                }
                Log.d("TvSamaTorrent", "Same torrent, file $preferredFileIndex: session reused")
                return@withContext url.also { localUrls[cacheKey] = it }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { }
        }
        if (torrentKey in activeTorrents || sessionHandle == null) return@withContext null
        activeTorrents.add(torrentKey)

        try {
            val ec = error_code()
            val nativeParams = libtorrent.parse_magnet_uri(withPublicTrackers(magnetUri), ec)
            if (ec.value() != 0) {
                state.value = TorrentState.Error
                return@withContext null
            }
            nativeParams.setStorage_mode(org.libtorrent4j.swig.storage_mode_t.storage_mode_sparse)
            nativeParams.setSave_path(downloadDir.absolutePath)

            val jEc = ErrorCode(ec)
            val handle = sessionHandle?.addTorrent(AddTorrentParams(nativeParams), jEc)
            torrentHandle = handle

            if (handle == null || !handle.isValid()) {
                state.value = TorrentState.Error
                return@withContext null
            }

            state.value = TorrentState.Downloading
            if (!background) scope.launch { watchPeers(handle) }
            // Start looking for peers while we still need the magnet's metadata.
            sessionHandle?.dhtAnnounce(handle.infoHash())

            // Monitor file readiness in a guarded loop. The torrent metadata may not be
            // available yet (torrentFile() returns null until the first metadata exchange),
            // so every native call is null-checked and the whole loop is crash-protected:
            // a torrent problem must never take down the activity.
            job = scope.launch {
                while (state.value == TorrentState.Downloading && torrentHandle != null) {
                    try {
                        val th = torrentHandle ?: break
                        val info = th.torrentFile()
                        val storage: FileStorage? = info?.files()
                        val numFiles = storage?.numFiles() ?: 0

                        val readyFiles = mutableListOf<TorrentFile>()
                        for (i in 0 until numFiles) {
                            val path = storage!!.filePath(i)
                            val size = storage.fileSize(i)
                            val priority = th.filePriority(i)
                            val isReady = priority != Priority.IGNORE
                            readyFiles.add(TorrentFile(path, size, i, isReady))
                        }
                        if (readyFiles != _availableFiles.value) _availableFiles.value = readyFiles
                        if (!background && numFiles > 0) { peakRate = maxOf(peakRate, th.status().downloadRate().toLong()); notePeers(th) }
                    } catch (e: Exception) {
                        // Metadata not ready yet or a transient native error: retry next tick.
                    }
                    // Once the files are known they rarely change: poll far less (weak projectors).
                    kotlinx.coroutines.delay(if (_availableFiles.value.isEmpty()) 1_000 else 5_000)
                }
            }

            // Wait (bounded) for metadata so file priority can be applied before streaming.
            // Without this ExoPlayer would receive an incomplete container and fail with
            // PARSING_CONTAINER_UNSUPPORTED.
            // A download can wait for slow peers; someone watching the loading screen cannot.
            val metaStart = System.currentTimeMillis()
            while (state.value == TorrentState.Downloading && _availableFiles.value.isEmpty()) {
                val peers = try { handle.status().numPeers() } catch (_: Exception) { 0 }
                startProgress.value = StartProgress(StartProgress.Step.Peers, 0f, 0, peers)
                if (!keepWaitingForMetadata(System.currentTimeMillis() - metaStart, peers, !requireFirstPiece)) break
                kotlinx.coroutines.delay(400)
            }
            Log.d("TvSamaTorrent", "Metadata: files=${_availableFiles.value.size} peers=${handle.status().numPeers()} seeds=${handle.status().numSeeds()}")
            // Pick the real video (largest media file), never a .nfo/.txt sitting at index 0.
            val th0 = torrentHandle ?: return@withContext null
            val files = _availableFiles.value
            val videoExt = Regex("(?i)\\.(mkv|mp4|m4v|avi|webm|mov|ts)$")
            // Season packs: Torrentio publishes the episode's file index (fileIdx); honour it.
            check(files.isNotEmpty()) { "Métadonnées du torrent indisponibles" }
            val fileIndex = if (preferredFileIndex >= 0) {
                files.firstOrNull { it.index == preferredFileIndex && videoExt.containsMatchIn(it.path) }?.index
            } else files.filter { videoExt.containsMatchIn(it.path) }.maxByOrNull { it.size }?.index
            checkNotNull(fileIndex) { "Fichier vidéo introuvable dans le torrent" }
            servedFileIndex = fileIndex
            try {
                // Only the chosen file; range requests set deadlines around the playhead.
                val count = files.size
                if (count > 0) th0.prioritizeFiles(Array(count) { if (it == fileIndex) Priority.TOP_PRIORITY else Priority.IGNORE })
                else th0.filePriority(fileIndex, Priority.TOP_PRIORITY)
            } catch (e: Exception) { }
            val url = "http://127.0.0.1:${streamServer?.listeningPort ?: 8080}/$fileIndex"
            if (!requireFirstPiece) return@withContext url.also { localUrls[cacheKey] = it }
            // Wait (bounded) for the file's first piece: it holds the container header.
            val firstPiece = checkNotNull(pieceFor(fileIndex, 0L))
            requestStart(th0, fileIndex, firstPiece)
            val dataStart = System.currentTimeMillis()
            val pieceBytes = try { th0.torrentFile()?.pieceLength() ?: 0 } catch (_: Exception) { 0 }
            while (state.value == TorrentState.Downloading) {
                val haveFirst = try { torrentHandle?.havePiece(firstPiece) == true } catch (e: Exception) { false }
                if (haveFirst) break
                val rate = try { th0.status().downloadRate().toLong() } catch (_: Exception) { 0L }
                peakRate = maxOf(peakRate, rate)
                notePeers(th0)
                startProgress.value = StartProgress(StartProgress.Step.Start, 0f, rate, peakPeersNow(th0))
                if (!keepWaitingForStart(System.currentTimeMillis() - dataStart, rate, pieceBytes)) break
                kotlinx.coroutines.delay(500)
            }
            Log.d("TvSamaTorrent", "First piece: ready=${th0.havePiece(firstPiece)} peers=${th0.status().numPeers()} seeds=${th0.status().numSeeds()} rate=${th0.status().downloadRate()}")
            check(th0.havePiece(firstPiece)) { "Les pairs n’ont pas envoyé le début de la vidéo" }
            awaitStartBuffer(th0, fileIndex, firstPiece, runtimeSeconds)
            url.also { localUrls[cacheKey] = it }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            state.value = TorrentState.Error
            throw e
        }
    }

    @Volatile var servedFileIndex: Int = 0

    @Volatile private var preloadJob: Job? = null
    @Volatile private var preloadedFile = -1

    /**
     * Prochain épisode du même pack : dès que l'épisode en cours est téléchargé à [threshold] et que
     * l'appareil n'est pas chargé ([busy]), le début de [fileIndex] (en-tête, fin du fichier, quelques
     * secondes) est demandé en priorité basse. Le fichier en cours garde la priorité haute : le
     * préchargement ne prend que la bande passante qui reste.
     */
    fun preloadWhenReady(fileIndex: Int, runtimeSeconds: Int, threshold: Float, busy: () -> Boolean) {
        if (background || fileIndex == preloadedFile || fileIndex == servedFileIndex) return
        if (preloadJob?.isActive == true) return
        preloadJob = scope.launch {
            while (state.value == TorrentState.Downloading && torrentHandle != null) {
                val (have, size) = fileProgress(servedFileIndex) ?: (0L to 0L)
                if (preloadReady(have, size, threshold) && !runCatching(busy).getOrDefault(true)) {
                    if (preload(fileIndex, runtimeSeconds)) preloadedFile = fileIndex
                    break
                }
                kotlinx.coroutines.delay(5_000)
            }
        }
    }

    private fun preload(fileIndex: Int, runtimeSeconds: Int): Boolean = try {
        val th = torrentHandle
        val file = _availableFiles.value.firstOrNull { it.index == fileIndex }
        val current = _availableFiles.value.firstOrNull { it.index == servedFileIndex }
        val info = th?.torrentFile()
        if (th == null || file == null || current == null || info == null || file.size <= 0) false
        else {
            val first = pieceFor(fileIndex, 0L)
            val last = pieceFor(fileIndex, file.size - 1)
            val currentFirst = pieceFor(servedFileIndex, 0L)
            val currentLast = pieceFor(servedFileIndex, (current.size - 1).coerceAtLeast(0))
            if (first == null || last == null || currentFirst == null || currentLast == null) false
            else {
                val mp4 = Regex("(?i)\\.(mp4|m4v|mov)$").containsMatchIn(file.path)
                val bufferEnd = pieceFor(fileIndex, startBuffer(file.size, runtimeSeconds, peakRate) - 1) ?: first
                val (head, tail) = startPieces(first, last, info.pieceLength(), file.size, mp4)
                val pieces = preloadPieces(first, bufferEnd, head, tail, currentFirst..currentLast).filterNot(th::havePiece)
                for (piece in pieces) th.piecePriority(piece, Priority.LOW)
                Log.d("TvSamaTorrent", "Préchargement du fichier $fileIndex : ${pieces.size} morceaux en priorité basse")
                true
            }
        }
    } catch (_: Exception) { false }

    private fun peakPeersNow(th: org.libtorrent4j.TorrentHandle): Int = try { th.status().numPeers() } catch (_: Exception) { 0 }
    private fun notePeers(th: org.libtorrent4j.TorrentHandle) { peakPeers = maxOf(peakPeers, peakPeersNow(th)) }

    /**
     * Holds the loading screen until the player can really start: the head of the file, its last
     * pieces (index, cues) and a few seconds of video (see [startBuffer]). Before, the screen
     * closed on the first piece and the player then waited, black, for the rest.
     */
    private suspend fun awaitStartBuffer(th: org.libtorrent4j.TorrentHandle, fileIndex: Int, firstPiece: Int, runtimeSeconds: Int) {
        try {
            val file = _availableFiles.value.firstOrNull { it.index == fileIndex } ?: return
            val last = pieceFor(fileIndex, (file.size - 1).coerceAtLeast(0)) ?: return
            val pieceSize = th.torrentFile()?.pieceLength() ?: return
            val mp4 = Regex("(?i)\\.(mp4|m4v|mov)$").containsMatchIn(file.path)
            val rate = th.status().downloadRate().toLong()
            val bufferEnd = pieceFor(fileIndex, startBuffer(file.size, runtimeSeconds, rate) - 1) ?: firstPiece
            val (head, tail) = startPieces(firstPiece, last, pieceSize, file.size, mp4)
            val wanted = ((firstPiece..maxOf(bufferEnd, head.last)) + tail).distinct()
            // The buffer after the head, in order, behind the head and the tail already asked for.
            wanted.filter { it > head.last && it !in tail }.forEachIndexed { i, piece -> th.setPieceDeadline(piece, 1_500 + i * 150) }
            val started = System.currentTimeMillis()
            while (state.value == TorrentState.Downloading && torrentHandle === th) {
                val have = wanted.count { th.havePiece(it) }
                val now = th.status().downloadRate().toLong()
                peakRate = maxOf(peakRate, now)
                notePeers(th)
                startProgress.value = StartProgress(StartProgress.Step.Buffer, have.toFloat() / wanted.size, now, peakPeersNow(th))
                if (have == wanted.size || System.currentTimeMillis() - started >= BUFFER_WAIT_MS) break
                kotlinx.coroutines.delay(400)
            }
            Log.d("TvSamaTorrent", "Start buffer: ${wanted.count { th.havePiece(it) }}/${wanted.size} pieces in ${System.currentTimeMillis() - started} ms")
        } catch (e: CancellationException) { throw e } catch (_: Exception) { }
    }

    /** The header, then the file's last pieces: MP4 « moov » and Matroska cues often sit at the end,
     *  and the player reads them before the first frame (see [startPieces]). */
    private fun requestStart(th: org.libtorrent4j.TorrentHandle, fileIndex: Int, firstPiece: Int) {
      try {
        th.setPieceDeadline(firstPiece, 0)
        val file = _availableFiles.value.firstOrNull { it.index == fileIndex }
        val last = file?.let { pieceFor(fileIndex, (it.size - 1).coerceAtLeast(0)) }
        val pieceSize = th.torrentFile()?.pieceLength() ?: 0
        if (file != null && last != null && last > firstPiece) {
            val mp4 = Regex("(?i)\\.(mp4|m4v|mov)$").containsMatchIn(file.path)
            val (head, tail) = startPieces(firstPiece, last, pieceSize, file.size, mp4)
            // The very end first (MP4 index, Matroska cues), then the head, all before the playhead window.
            for (piece in tail) th.setPieceDeadline(piece, 200 + (last - piece) * 60)
            for (piece in head) th.setPieceDeadline(piece, 400 + (piece - firstPiece) * 120)
        }
      } catch (_: Exception) { }
    }

    /** While watching: drops the peers that hold requested blocks but barely send (see [tricklers]). */
    private suspend fun watchPeers(th: org.libtorrent4j.TorrentHandle) {
        val strikes = HashMap<String, Int>()
        val banned = LinkedHashSet<String>()
        try { watchPeers(th, strikes, banned) } finally {
            // The next torrent of this session starts with every peer allowed again.
            if (banned.isNotEmpty()) try { sessionHandle?.swig()?.set_ip_filter(org.libtorrent4j.swig.ip_filter()) } catch (_: Exception) { }
        }
    }

    private suspend fun watchPeers(th: org.libtorrent4j.TorrentHandle, strikes: MutableMap<String, Int>, banned: MutableSet<String>) {
        while (torrentHandle === th && state.value == TorrentState.Downloading) {
            kotlinx.coroutines.delay(1_000)
            try {
                if (th.status().isFinished) break
                val vector = org.libtorrent4j.swig.peer_info_vector()
                th.swig().get_peer_info(vector)
                val peers = vector.map { PeerRate(it.remote_endpoint().address().to_string(), it.payload_down_speed, it.download_queue_length) }
                val drop = tricklers(peers, strikes).filter(banned::add)
                if (drop.isEmpty()) continue
                val filter = org.libtorrent4j.swig.ip_filter()
                for (address in banned) {
                    val ec = error_code()
                    val ip = org.libtorrent4j.swig.address.from_string(address, ec)
                    if (ec.value() == 0) filter.add_rule(ip, ip, 1)
                }
                // Filtered peers are disconnected at once; their blocks go back to the fast peers.
                sessionHandle?.swig()?.set_ip_filter(filter)
                Log.d("TvSamaTorrent", "Pairs trop lents écartés : ${drop.size} (${banned.size} au total)")
            } catch (_: Exception) { }
        }
    }

    fun fileProgress(fileIndex: Int): Pair<Long, Long>? {
        return try {
            val file = _availableFiles.value.firstOrNull { it.index == fileIndex } ?: return null
            val bytes = torrentHandle?.fileProgress()?.getOrNull(fileIndex) ?: return null
            bytes to file.size
        } catch (_: Exception) { null }
    }

    /** Torrent piece holding [offset] of file [fileIndex], or null before metadata. */
    fun pieceFor(fileIndex: Int, offset: Long): Int? = try {
        torrentHandle?.torrentFile()?.mapFile(fileIndex, offset, 1)?.piece()
    } catch (e: Exception) { null }

    /** Bytes remaining in the piece holding [offset] (including it), or null before metadata. */
    fun bytesLeftInPiece(fileIndex: Int, offset: Long): Long? = try {
        val info = torrentHandle?.torrentFile()
        val req = info?.mapFile(fileIndex, offset, 1)
        if (info == null || req == null) null else (info.pieceSize(req.piece()) - req.start()).toLong()
    } catch (e: Exception) { null }

    /** Blocks (bounded) until [piece] is downloaded, asking libtorrent for it first. */
    fun awaitPiece(piece: Int, timeoutMs: Long = 60_000): Boolean {
        val th = torrentHandle ?: return false
        try {
            val info = th.torrentFile() ?: return false
            val total = info.numPieces()
            if (piece !in 0 until total) return false
            val window = readAheadWindow(piece, info.pieceLength(), total)
            // After a seek the deadlines left around the old playhead would compete with the new one.
            if (lastReadPiece >= 0 && piece !in lastReadPiece - 1..lastReadPiece + window.count()) th.clearPieceDeadlines()
            lastReadPiece = piece
            for (next in window) if (!th.havePiece(next)) th.setPieceDeadline(next, (next - piece) * 250)
            if (th.havePiece(piece)) return true
        } catch (e: Exception) { return false }
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline && torrentHandle === th) {
            if (try { th.havePiece(piece) } catch (e: Exception) { false }) return true
            Thread.sleep(200)
        }
        return false
    }

    /** Downloads only these files of the current torrent (a season pack shared by several jobs). */
    fun downloadOnly(indices: Collection<Int>) {
        val th = torrentHandle ?: return
        val count = _availableFiles.value.size
        if (count == 0) return
        try { th.prioritizeFiles(Array(count) { if (it in indices) Priority.DEFAULT else Priority.IGNORE }) } catch (_: Exception) { }
    }

    /** Teaches TorrentBandwidth what this connection reached, once per torrent watched. */
    private fun learnRate() {
        val peak = peakRate
        val peers = peakPeers
        peakRate = 0; peakPeers = 0
        if (background || peak <= 0) return
        runCatching { TorrentBandwidth.record(context.getSharedPreferences("tvsama_settings", Context.MODE_PRIVATE), peak, peers) }
    }

    /** Leaves the current torrent but keeps the session (DHT, peers) warm for the next one. */
    fun dropTorrent() {
        val th = torrentHandle ?: return
        learnRate()
        torrentHandle = null
        activeTorrents.clear()
        localUrls.clear()
        _availableFiles.value = emptyList()
        state.value = TorrentState.Idle
        try { sessionHandle?.removeTorrent(th) } catch (_: Exception) { }
    }

    /** Download rate of the current torrent in bytes/s, or 0. */
    fun downloadRate(): Long = try { torrentHandle?.status()?.downloadRate()?.toLong() ?: 0L } catch (_: Exception) { 0L }

    fun stopSession() {
        preloadJob?.cancel(); preloadJob = null
        learnRate()
        activeTorrents.clear()
        localUrls.clear()
        torrentHandle = null
        job?.cancel()
        state.value = TorrentState.Stopped
        _availableFiles.value = emptyList()
        val server = streamServer; streamServer = null
        val manager = sessionManager; sessionManager = null
        sessionHandle = null
        val leftovers = if (!background && downloadDirCreated()) listOf(downloadDir) else emptyList()
        if (!background && counted.compareAndSet(true, false)) watching.update { it - 1 }
        // libtorrent waits for its trackers and peers before returning (1.7 s measured): stopSession
        // runs from onDispose, on the interface thread. The native stop, then the deletion of what was
        // downloaded (files closed only once it is stopped), go to their own thread, in order; the
        // next session starts once this one is closed ([stopping]).
        stopping.update { it + 1 }
        val queue = background
        STOPPER.execute {
            try {
                try { server?.stop() } catch (_: Exception) { }
                try { manager?.stop() } catch (_: Exception) { }
            } finally {
                if (queue) downloading.value = false
                stopping.update { it - 1 }
            }
            leftovers.forEach { runCatching { it.deleteRecursively() } }
        }
    }
}

enum class TorrentState {
    Idle,
    Downloading,
    Seeding,
    Stopped,
    Error
}

data class TorrentFile(
    val path: String,
    val size: Long,
    val index: Int,
    val isReady: Boolean
)
