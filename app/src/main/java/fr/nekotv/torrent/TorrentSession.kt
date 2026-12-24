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

        /** Open public trackers: a magnet that relies on the DHT alone can take a minute to find peers. */
        internal val publicTrackers = listOf(
            "udp://tracker.opentrackr.org:1337/announce", "udp://open.stealth.si:80/announce",
            "udp://tracker.torrent.eu.org:451/announce", "udp://exodus.desync.com:6969/announce",
            "udp://open.demonii.com:1337/announce", "udp://tracker.openbittorrent.com:6969/announce",
            "udp://explodie.org:6969/announce", "udp://tracker.dler.org:6969/announce")

        internal fun withPublicTrackers(magnet: String): String {
            if (!magnet.startsWith("magnet:?")) return magnet
            val present = Regex("[?&]tr=([^&]+)").findAll(magnet).map { java.net.URLDecoder.decode(it.groupValues[1], "UTF-8") }.toSet()
            return magnet + publicTrackers.filter { it !in present }.joinToString("") { "&tr=" + java.net.URLEncoder.encode(it, "UTF-8") }
        }

        /** Pieces to request ahead of the playhead: about 24 MB, at least 8 pieces, at most 64. */
        internal fun readAheadWindow(piece: Int, pieceSize: Int, total: Int): IntRange {
            val count = (24L * 1024 * 1024 / pieceSize.coerceAtLeast(16 * 1024)).toInt().coerceIn(8, 64)
            return piece until minOf(total, piece + count)
        }
    }
    @Volatile private var lastReadPiece = -1
    private val counted = java.util.concurrent.atomic.AtomicBoolean(false)
    // Never the main thread: every libtorrent call waits for the session's lock, which a busy
    // download holds for seconds; on the main thread that froze the whole app (opening a title).
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val context: Context

    val state = MutableStateFlow<TorrentState>(TorrentState.Idle)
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

    fun startSession() {
        if (!initialized.isLocked) return
        state.value = TorrentState.Idle
        if (background) downloading.value = true
        else if (counted.compareAndSet(false, true)) watching.update { it + 1 }
        job = scope.launch {
            withContext(Dispatchers.IO) {
                try {
                    if (!background) withTimeoutOrNull(5_000) { downloading.first { !it } }
                    sessionManager = SessionManager()
                    // libtorrent 2 maps whole files into memory (mmap) by default: a season pack being
                    // downloaded counted as 2.7 GB of the app's RAM, enough for Android to kill it on a
                    // projector. POSIX file I/O writes through small buffers and keeps memory flat.
                    sessionManager?.start(org.libtorrent4j.SessionParams().apply { setPosixDiskIO() })
                    sessionHandle = SessionHandle(sessionManager!!.swig())

                    // Configuration complète : pairs, DHT, LSD, limites
                    val settings = org.libtorrent4j.SettingsPack()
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
        requireFirstPiece: Boolean = true): String? = withContext(Dispatchers.IO) {
        initialized.withLock { }
        // Already downloading this magnet: reuse its local URL instead of failing.
        val cacheKey = "$magnetUri#$preferredFileIndex"
        localUrls[cacheKey]?.let { return@withContext it }
        // Same season pack, another episode: re-prioritise the running torrent instead of failing.
        if (magnetUri in activeTorrents && preferredFileIndex >= 0) {
            val th = torrentHandle ?: return@withContext null
            val count = _availableFiles.value.size
            if (preferredFileIndex < count) try {
                th.prioritizeFiles(Array(count) { if (it == preferredFileIndex) Priority.TOP_PRIORITY else Priority.IGNORE })
                servedFileIndex = preferredFileIndex
                pieceFor(preferredFileIndex, 0L)?.let { requestStart(th, preferredFileIndex, it) }
                return@withContext "http://127.0.0.1:${streamServer?.listeningPort ?: 8080}/$preferredFileIndex".also { localUrls[cacheKey] = it }
            } catch (e: Exception) { }
        }
        if (magnetUri in activeTorrents || sessionHandle == null) return@withContext null
        activeTorrents.add(magnetUri)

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
            val metaDeadline = System.currentTimeMillis() + if (requireFirstPiece) 12_000 else 90_000
            while (System.currentTimeMillis() < metaDeadline && state.value == TorrentState.Downloading) {
                if (_availableFiles.value.isNotEmpty()) break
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
            val dataDeadline = System.currentTimeMillis() + 18_000
            while (System.currentTimeMillis() < dataDeadline && state.value == TorrentState.Downloading) {
                val haveFirst = try { torrentHandle?.havePiece(firstPiece) == true } catch (e: Exception) { false }
                if (haveFirst) break
                kotlinx.coroutines.delay(500)
            }
            Log.d("TvSamaTorrent", "First piece: ready=${th0.havePiece(firstPiece)} peers=${th0.status().numPeers()} seeds=${th0.status().numSeeds()} rate=${th0.status().downloadRate()}")
            check(th0.havePiece(firstPiece)) { "Les pairs n’ont pas envoyé le début de la vidéo" }
            url.also { localUrls[cacheKey] = it }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            state.value = TorrentState.Error
            throw e
        }
    }

    @Volatile var servedFileIndex: Int = 0

    /** The header, then the file's last pieces: MP4 « moov » and Matroska cues often sit at the end,
     *  and the player reads them before the first frame. */
    private fun requestStart(th: org.libtorrent4j.TorrentHandle, fileIndex: Int, firstPiece: Int) = try {
        val file = _availableFiles.value.firstOrNull { it.index == fileIndex }
        val last = file?.let { pieceFor(fileIndex, (it.size - 1).coerceAtLeast(0)) }
        th.setPieceDeadline(firstPiece, 0)
        last?.let { for (piece in maxOf(firstPiece + 1, it - 1)..it) th.setPieceDeadline(piece, 400) }
        for (piece in firstPiece + 1 until minOf(firstPiece + 4, (last ?: firstPiece + 3) + 1)) th.setPieceDeadline(piece, 800)
    } catch (_: Exception) { }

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

    /** Leaves the current torrent but keeps the session (DHT, peers) warm for the next one. */
    fun dropTorrent() {
        val th = torrentHandle ?: return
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
        activeTorrents.clear()
        localUrls.clear()
        torrentHandle = null
        job?.cancel()
        state.value = TorrentState.Stopped
        _availableFiles.value = emptyList()
        try { streamServer?.stop() } catch (_: Exception) { }
        streamServer = null
        try { sessionManager?.stop() } catch (_: Exception) { }
        sessionManager = null
        sessionHandle = null
        if (!background && downloadDirCreated()) deleteInBackground(listOf(downloadDir))
        if (background) downloading.value = false
        else if (counted.compareAndSet(true, false)) watching.update { it - 1 }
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
