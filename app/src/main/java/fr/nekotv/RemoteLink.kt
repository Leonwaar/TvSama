package fr.nekotv

import android.content.Context
import android.net.Uri
import com.google.gson.GsonBuilder
import com.google.gson.InstanceCreator
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID

internal data class RemoteCommand(val token: String = "", val action: String = "", val query: String = "",
    val category: String = "Tous", val anime: Anime? = null, val episode: Episode? = null,
    val sources: List<VideoSource> = emptyList(), val language: String = "VF", val position: Long = 0,
    val history: List<SavedPlayback> = emptyList(), val hidden: Map<String, Long> = emptyMap(),
    // Sync by difference: the TV library fingerprint the phone already holds; Ma liste, only when it changed.
    val known: Long = 0, val favorites: List<Anime>? = null, val favoritesAt: Long = 0,
    /** The TV's server list the phone already holds (its [RemotePlayback.sourcesKey]). */
    val knownSources: String = "")
/** [SLEEP_OFF] turns the TV's sleep timer off; older phones send no position and get 30 min. */
internal fun RemoteCommand.sleepMinutes() = if (position == SLEEP_OFF) 0 else position.toInt().takeIf { it in SleepTimer.options } ?: 30
internal const val SLEEP_OFF = -1L

internal data class RemotePlayback(val title: String = "", val position: Long = 0, val duration: Long = 0,
    val playing: Boolean = false, val hasPrevious: Boolean = false, val hasNext: Boolean = false,
    val anime: Anime? = null, val episode: Episode? = null, val language: String = "", val mediaKey: String = "",
    /** Time left before the TV's sleep timer stops playback; 0 when it is off. */
    val sleepLeft: Long = 0,
    /** The TV's servers for what plays, as labels; null when the phone already holds this list. */
    val sources: List<String>? = null, val sourcesKey: String = "", val sourceIndex: Int = -1)

/** "Purstream · 1080p · VF", "Torrentio · 1080p · VF · 45 pairs": a server as the phone lists it. */
internal fun remoteSourceLabel(source: VideoSource): String =
    (listOf(source.provider.ifBlank { source.name }, source.quality, source.language).filter { it.isNotBlank() } +
        listOfNotNull(source.seeders.takeIf { source.mimeType == "application/x-bittorrent" && it >= 0 }?.let { "$it pairs" }))
        .joinToString(" · ").take(80)
/** [library] fingerprints the TV library; [unchanged] means the phone already holds it, so nothing else is sent. */
internal data class RemoteSnapshot(val playback: RemotePlayback = RemotePlayback(), val history: List<SavedPlayback> = emptyList(),
    val hidden: Map<String, Long> = emptyMap(), val library: Long = 0, val unchanged: Boolean = false,
    val favorites: List<Anime>? = null, val favoritesAt: Long = 0)

/**
 * What may travel to the TV: a web stream, or a torrent's magnet link (the TV then streams it
 * itself, without searching the sites again). Local files never leave the phone.
 */
internal fun remoteTransportable(source: VideoSource): Boolean = Uri.parse(source.url).scheme in listOf("http", "https") ||
    source.mimeType == "application/x-bittorrent" && source.url.startsWith("magnet:?", ignoreCase = true)

/** Web streams first, which cost the TV nothing to start; torrents only after them. */
internal fun remoteSources(chosen: VideoSource?, all: List<VideoSource>): List<VideoSource> {
    val ordered = (listOfNotNull(chosen) + all.filter { it.url != chosen?.url }).filter(::remoteTransportable)
    return ordered.filter { it.mimeType != "application/x-bittorrent" } + ordered.filter { it.mimeType == "application/x-bittorrent" }
}

/** What identifies the title and episode playing, so the phone receives their details only once. */
internal fun remoteMediaKey(anime: Anime?, episode: Episode?): String =
    if (anime == null) "" else "${anime.provider}|${anime.tag}|${anime.id}|${episode?.id.orEmpty()}"

/** A TvSama device that answered the Wi-Fi scan: its name only, never its pairing token. */
internal data class LanDevice(val name: String, val host: String, val kind: String)

/** A phone found this device on the Wi-Fi and asks to pair; [code] is shown on both screens. */
internal data class PairRequest(val name: String, val code: Int, val host: String)

/** Authenticated LAN commands. No cloud account or Cast receiver is required. */
internal object RemoteLink {
    private const val PORT = 28743
    private const val MAX_FRAME = 1024 * 1024
    private val gson = GsonBuilder()
        .registerTypeAdapter(Anime::class.java, InstanceCreator { Anime("", "", emptyList()) })
        .registerTypeAdapter(Episode::class.java, InstanceCreator { Episode("", "", emptyList()) })
        .registerTypeAdapter(VideoSource::class.java, InstanceCreator { VideoSource("", "", "UNKNOWN", "Auto", "") })
        .create()

    internal fun decodeCommand(raw: String): RemoteCommand = gson.fromJson(raw, RemoteCommand::class.java).also { command ->
        requireNotNull(command); requireNotNull(command.token); requireNotNull(command.action)
        requireNotNull(command.query); requireNotNull(command.category); requireNotNull(command.language)
        requireNotNull(command.sources).forEach(::validateSource)
        requireNotNull(command.history).forEach(::validateHistory)
        requireNotNull(command.hidden).forEach { (key, value) -> requireNotNull(key); requireNotNull(value) }
        command.favorites?.forEach(::validateAnime)
        command.anime?.let(::validateAnime); command.episode?.let(::validateEpisode)
        require(command.action !in listOf("play", "preload") || command.anime != null && command.sources.isNotEmpty())
        require(command.action != "open" || command.anime != null)
    }
    internal fun decodeSnapshot(raw: String): RemoteSnapshot = gson.fromJson(raw, RemoteSnapshot::class.java).also { state ->
        requireNotNull(state)
        val playback = requireNotNull(state.playback)
        requireNotNull(playback.title); playback.anime?.let(::validateAnime); playback.episode?.let(::validateEpisode)
        playback.sources?.forEach { requireNotNull(it) }; requireNotNull(playback.sourcesKey)
        requireNotNull(state.history).forEach(::validateHistory)
        requireNotNull(state.hidden).forEach { (key, value) -> requireNotNull(key); requireNotNull(value) }
        state.favorites?.forEach(::validateAnime)
    }
    private fun validateHistory(entry: SavedPlayback) {
        requireNotNull(entry); validateAnime(requireNotNull(entry.anime))
        requireNotNull(entry.episodeId); requireNotNull(entry.episodeTitle)
        require(entry.position >= 0 && entry.duration > 0)
    }
    private fun validateAnime(anime: Anime) {
        requireNotNull(anime.title); requireNotNull(anime.tag); requireNotNull(anime.id)
        requireNotNull(anime.poster); requireNotNull(anime.banner); requireNotNull(anime.provider); requireNotNull(anime.description)
        requireNotNull(anime.episodes).forEach(::validateEpisode)
        requireNotNull(anime.aliases).forEach { requireNotNull(it) }
        requireNotNull(anime.genres).forEach { requireNotNull(it) }
        requireNotNull(anime.references).forEach { requireNotNull(it); requireNotNull(it.id); requireNotNull(it.provider); requireNotNull(it.tag) }
    }
    private fun validateEpisode(episode: Episode) {
        requireNotNull(episode); requireNotNull(episode.id); requireNotNull(episode.title)
        requireNotNull(episode.description); requireNotNull(episode.poster); requireNotNull(episode.language)
        requireNotNull(episode.sources).forEach(::validateSource)
    }
    private fun validateSource(source: VideoSource) {
        requireNotNull(source); requireNotNull(source.name); requireNotNull(source.provider)
        requireNotNull(source.language); requireNotNull(source.quality); requireNotNull(source.serverId)
        requireNotNull(source.url)
        require(remoteTransportable(source))
        requireNotNull(source.headers).forEach { (key, value) -> requireNotNull(key); requireNotNull(value) }
        requireNotNull(source.subtitles).forEach { subtitle ->
            requireNotNull(subtitle); requireNotNull(subtitle.url); requireNotNull(subtitle.language)
            requireNotNull(subtitle.label); requireNotNull(subtitle.mimeType)
        }
    }
    private fun compact(anime: Anime) = anime.copy(description = SynopsisResolver.resolveOverview(anime).text.take(2000), episodes = anime.episodes.map {
        it.copy(description = "", sources = emptyList())
    })
    /** History and Ma liste travel without episodes and with a short synopsis: the other side reloads details. */
    private fun card(anime: Anime) = anime.copy(episodes = emptyList(), description = anime.description.take(600))
    private fun entry(saved: SavedPlayback) = saved.copy(anime = card(saved.anime))
    /** The TV's playback for the phone; the title's details only when the phone does not hold them yet. */
    private fun playbackFor(known: String, knownSources: String): RemotePlayback = playback.let { now ->
        val key = remoteMediaKey(now.anime, now.episode)
        val servers = if (now.title.isBlank()) emptyList() else playerSources.take(MAX_REMOTE_SOURCES)
        val labels = servers.map(::remoteSourceLabel)
        val sourcesKey = if (labels.isEmpty()) "" else Integer.toHexString(labels.hashCode())
        now.copy(mediaKey = key, anime = now.anime?.takeIf { key != known }?.let(::compact), episode = now.episode?.takeIf { key != known },
            sources = labels.takeIf { sourcesKey != knownSources }, sourcesKey = sourcesKey,
            sourceIndex = servers.indexOfFirst { it.url == playingUrl })
    }
    /** The TV's servers for the title playing, and the one in use: the phone may switch between them. */
    @Volatile var playerSources: List<VideoSource> = emptyList()
    @Volatile var playingUrl: String = ""
    const val MAX_REMOTE_SOURCES = 20
    private val reachableState = MutableStateFlow<Boolean?>(null)
    /** Last exchange with the TV: true answered, false unreachable, null not tried yet. */
    val reachable = reachableState.asStateFlow()
    private val pairRequestState = MutableStateFlow<PairRequest?>(null)
    /** A phone waiting for this screen's "Autoriser" (Wi-Fi scan pairing), or null. */
    val pairRequest = pairRequestState.asStateFlow()
    @Volatile private var pairAnswer: CompletableDeferred<Boolean>? = null
    @Volatile private var lastPairRequest = 0L
    fun answerPairRequest(accept: Boolean) { pairAnswer?.complete(accept) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val startMutex = Mutex()
    @Volatile private var server: ServerSocket? = null
    @Volatile private var discovery: java.net.DatagramSocket? = null
    @Volatile private var multicast: android.net.wifi.WifiManager.MulticastLock? = null
    private val activeSocket = java.util.concurrent.atomic.AtomicReference<Socket?>()
    val commands = Channel<RemoteCommand>(16)
    val playerCommands = Channel<RemoteCommand>(16)
    @Volatile var playback = RemotePlayback()
    private val remoteState = MutableStateFlow(RemoteSnapshot())
    val snapshot = remoteState.asStateFlow()
    private val targetState = MutableStateFlow<String?>(null)
    val target = targetState.asStateFlow()
    private fun prefs(context: Context) = context.getSharedPreferences("tvsama_settings", 0)
    fun token(context: Context): String = prefs(context).let { p ->
        p.getString("pairing_token", null) ?: UUID.randomUUID().toString().replace("-", "").also {
            p.edit().putString("pairing_token", it).apply()
        }
    }
    fun restore(context: Context) { targetState.value = prefs(context).getString("paired_tv_host", null) }
    fun disconnect(context: Context) {
        prefs(context).edit().remove("paired_tv_host").remove("paired_tv_token")
            .remove("remote_known").remove("remote_pushed").remove("remote_pushed_favorites").apply()
        targetState.value = null
        reachableState.value = null
        remoteState.value = RemoteSnapshot()
    }
    suspend fun start(context: Context): String = withContext(Dispatchers.IO) { startMutex.withLock {
        val application = context.applicationContext
        val host = lanAddress(NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback && !it.isVirtual }
            .flatMap { nic -> nic.inetAddresses.toList().filterIsInstance<Inet4Address>().filter { it.isSiteLocalAddress }.map { nic.name to it.hostAddress.orEmpty() } })
            ?: error("Connectez cet appareil au Wi-Fi local.")
        val secret = token(application)
        if (discovery == null) runCatching {
            // Answers the phone's "who has this pairing?" on the Wi-Fi, so a new address needs no new QR.
            val socket = java.net.DatagramSocket(null).apply { reuseAddress = true; broadcast = true; bind(InetSocketAddress(PORT)) }
            discovery = socket
            multicast = runCatching {
                (application.getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager)
                    .createMulticastLock("tvsama-remote").apply { setReferenceCounted(false); acquire() }
            }.getOrNull()
            scope.launch {
                val buffer = ByteArray(64)
                while (!socket.isClosed) {
                    val packet = java.net.DatagramPacket(buffer, buffer.size)
                    try { socket.receive(packet) } catch (_: Exception) { break }
                    val question = String(packet.data, 0, packet.length, Charsets.US_ASCII)
                    val answer = when {
                        // Wi-Fi scan: any TvSama asks who is there; the answer is this device's name only.
                        question == SCAN_QUESTION && packet.address.let { it.isSiteLocalAddress || it.isLoopbackAddress } ->
                            scanAnswer(android.os.Build.MODEL, deviceKind(application))
                        discoveryAnswer(question, token(application)) -> "TVSAMA!"
                        else -> null
                    }
                    if (answer != null) runCatching {
                        val bytes = answer.toByteArray(Charsets.UTF_8)
                        socket.send(java.net.DatagramPacket(bytes, bytes.size, packet.address, packet.port))
                    }
                }
            }
        }
        if (server == null) {
            val listener = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(PORT)) }
            server = listener
            scope.launch {
                while (!listener.isClosed) {
                    val socket = try { listener.accept() } catch (_: Exception) { break }
                    activeSocket.set(socket)
                    // Process sequentially to bound memory and preserve command order. A pairing
                    // request waits for a person on this screen: it is answered on its own.
                    var detached = false
                    try { socket.let {
                        runCatching {
                            it.soTimeout = 3000
                            // A phone's ordinary camera opens the QR as a web address: answer it with a
                            // page that hands the pairing to TvSama. App frames start with a zero byte.
                            val input = java.io.BufferedInputStream(it.getInputStream())
                            input.mark(4); val first = input.read(); input.reset()
                            if (first == 'G'.code) {
                                val request = readHttpHead(input)
                                val page = pairingPage(request, secret, it.localAddress.hostAddress.orEmpty(), application.packageName)
                                writeHttp(it, page)
                                return@runCatching
                            }
                            val command = decodeCommand(readFrame(input))
                            if (command.action == PAIR_REQUEST) {
                                detached = true
                                scope.launch { it.use { s -> runCatching { answerPairRequest(s, command, secret) } } }
                                return@runCatching
                            }
                            startMutex.withLock {
                                require(server === listener && command.token == secret)
                                require(command.action in listOf("pair", "play", "preload", "open", "sync", "state", "key", "toggle", "seek", "seek_by", "previous", "next", "sleep", "source"))
                                if (command.action == "key") require(command.query in listOf("back", "volume_up", "volume_down"))
                                if (command.action == "seek_by") require(command.position in -120_000..120_000)
                                if (command.action == "source") require(command.position in 0 until MAX_REMOTE_SOURCES)
                                if (command.action in listOf("play", "preload")) require(command.sources.isNotEmpty() && command.sources.all(::remoteTransportable))
                                if (command.action == "state") {
                                    // Polled every second or two by the phone's remote: no disk, no parsing.
                                    writeFrame(it, gson.toJson(RemoteSnapshot(playbackFor(command.query, command.knownSources), library = LibraryStore(application).libraryHash())))
                                } else if (command.action == "sync") {
                                    val library = LibraryStore(application)
                                    // Each merge writes only what is new; an unchanged push costs nothing.
                                    library.mergeHistory(command.history.take(200))
                                    library.mergeHiddenResume(command.hidden)
                                    command.favorites?.let { list -> library.mergeFavorites(list.take(300), command.favoritesAt) }
                                    val hash = library.libraryHash()
                                    writeFrame(it, gson.toJson(if (hash == command.known) RemoteSnapshot(playbackFor(command.query, command.knownSources), library = hash, unchanged = true)
                                        else RemoteSnapshot(playbackFor(command.query, command.knownSources), library.history().take(100).map(::entry), library.hiddenResumeTimes(),
                                            hash, favorites = library.favorites().take(300).map(::card), favoritesAt = library.favoritesAt())))
                                } else {
                                    val accepted = command.action == "pair" || commands.trySend(command).isSuccess
                                    writeFrame(it, if (accepted) "OK" else "BUSY")
                                }
                            }
                        }
                    } } finally { if (!detached) runCatching { socket.close() } }
                    activeSocket.compareAndSet(socket, null)
                }
            }
        }
        pairingUrl(host, secret, android.os.Build.MODEL)
    }
    }
    /** Wi-Fi/Ethernet first: VPN, hotspot-bridge or container interfaces are unreachable from the phone. */
    internal fun lanAddress(candidates: List<Pair<String, String>>): String? = candidates
        .filter { (name, address) -> address.isNotBlank() && !Regex("(?i)^(tun|ppp|rmnet|ccmni|docker|veth|br-|virbr|dummy)").containsMatchIn(name) }
        .sortedBy { (name, address) -> when {
            Regex("(?i)^(wlan|wifi|eth|en)").containsMatchIn(name) && address.startsWith("192.168.") -> 0
            Regex("(?i)^(wlan|wifi|eth|en)").containsMatchIn(name) -> 1
            address.startsWith("192.168.") -> 2
            else -> 3
        } }.firstOrNull()?.second

    fun stop() {
        val listener = server; server = null; listener?.close(); activeSocket.getAndSet(null)?.close()
        discovery?.close(); discovery = null
        runCatching { multicast?.release() }; multicast = null
    }
    suspend fun resetPreferences(context: Context) {
        withContext(Dispatchers.IO) { startMutex.withLock {
            stop()
            // Explicit defaults also notify observers on Android versions before R.
            // Animations return to what the hardware supports (off on a weak projector), not always on.
            check(prefs(context).edit().clear().putBoolean("oled", false)
                .putBoolean("motion", !LowResourceDevice.detected(context.applicationContext))
                .putString("density", "Confort").putBoolean("subtitles", true).commit()) { "Réinitialisation impossible" }
            LowResourceDevice.setMode(context.applicationContext, "Auto")
            targetState.value = null
            remoteState.value = RemoteSnapshot()
            while (commands.tryReceive().isSuccess) { }
            while (playerCommands.tryReceive().isSuccess) { }
            token(context)
        } }
        try { start(context) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { /* Pairing can restart the listener when Wi-Fi returns. */ }
    }
    /**
     * The QR code: a plain web address of the TV itself, so any camera app opens it (the page then
     * opens TvSama); TvSama's own scanner reads it directly. tvsama://pair links stay accepted.
     */
    internal fun pairingUrl(host: String, secret: String, device: String): String =
        Uri.Builder().scheme("http").encodedAuthority("$host:$PORT").path("/pair")
            .appendQueryParameter("token", secret).appendQueryParameter("device", device).build().toString()

    /** The web page for an outside scanner: a button (and an automatic try) that opens TvSama. */
    internal fun pairingPage(requestLine: String, secret: String, host: String, packageName: String): String? {
        val target = requestLine.split(' ').getOrNull(1) ?: return null
        val uri = Uri.parse("http://$host$target")
        if (uri.path != "/pair" || uri.getQueryParameter("token") != secret || !host.matches(Regex("[0-9.]{7,15}"))) return null
        val device = uri.getQueryParameter("device").orEmpty().take(60)
        val deepLink = "pair?host=$host&token=$secret&device=${Uri.encode(device)}"
        val intent = "intent://$deepLink#Intent;scheme=tvsama;package=$packageName;end"
        // Chrome and Samsung Internet open intent:// links; WebView browsers (LineageOS Jelly…)
        // and Firefox reject them but open tvsama:// directly.
        val direct = "tvsama://$deepLink"
        return """<!doctype html><html lang="fr"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>TvSama</title><style>body{margin:0;background:#0e0e0e;color:#fff;font-family:system-ui,sans-serif;text-align:center;padding:56px 22px}
h1{font-size:28px;margin:0 0 8px}p{color:#b8b8b8;line-height:1.5}a.b{display:inline-block;margin:26px 0;background:#c8f36b;color:#000;padding:16px 30px;border-radius:14px;font-weight:700;font-size:18px;text-decoration:none}</style></head>
<body><h1>TvSama</h1><p>Associer ce téléphone à la télévision.</p><a class="b" id="open" href="$intent">Ouvrir dans TvSama</a>
<p>Rien ne s’ouvre ? Essayez le <a id="direct" href="$direct" style="color:#c8f36b">lien direct</a>, ou installez TvSama sur ce téléphone, puis scannez à nouveau.<br>Le téléphone doit être sur le même Wi‑Fi que la TV.</p>
<script>var a=document.getElementById('open'),u=navigator.userAgent;
if(!/Chrome\/\d/.test(u)||/Version\/\d|; wv\)/.test(u))a.href=document.getElementById('direct').href;
setTimeout(function(){location.href=a.href},150)</script></body></html>"""
    }

    private fun readHttpHead(input: java.io.InputStream): String {
        val head = StringBuilder()
        var lines = 0; var line = StringBuilder()
        while (head.length < 8192) {
            val c = input.read(); if (c < 0) break
            if (c == '\n'.code) { if (line.isBlank()) break; if (lines++ == 0) head.append(line.trim()); line = StringBuilder() }
            else line.append(c.toChar())
        }
        return head.toString()
    }

    private fun writeHttp(socket: Socket, page: String?) {
        val body = (page ?: "Introuvable").toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 ${if (page != null) "200 OK" else "404 Not Found"}\r\nContent-Type: text/${if (page != null) "html" else "plain"}; charset=utf-8\r\n" +
            "Content-Length: ${body.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n"
        socket.getOutputStream().apply { write(head.toByteArray(Charsets.US_ASCII)); write(body); flush() }
    }

    private suspend fun answerPairRequest(socket: Socket, command: RemoteCommand, secret: String) {
        val now = System.currentTimeMillis()
        val code = command.position.toInt()
        val host = socket.inetAddress?.takeIf { it.isSiteLocalAddress }?.hostAddress
        if (host == null || code !in 1000..9999 || pairRequestState.value != null || now - lastPairRequest < 3000) {
            writeFrame(socket, "BUSY"); return
        }
        lastPairRequest = now
        val answer = CompletableDeferred<Boolean>()
        pairAnswer = answer
        pairRequestState.value = PairRequest(pairingName(command.query), code, host)
        val accepted = try { withTimeoutOrNull(PAIR_WAIT_MS) { answer.await() } ?: false }
            finally { pairRequestState.value = null; pairAnswer = null }
        writeFrame(socket, if (accepted) "TOKEN $secret" else "REFUSED")
    }

    /** Asks every TvSama on the Wi-Fi who is there (broadcast, then this /24 one by one). */
    suspend fun scan(waitMs: Long = 1800): List<LanDevice> = withContext(Dispatchers.IO) {
        val own = runCatching { NetworkInterface.getNetworkInterfaces().toList().flatMap { nic -> nic.inetAddresses.toList() }
            .mapNotNull { it.hostAddress } }.getOrDefault(emptyList()).toSet()
        val lan = runCatching { NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback && !it.isVirtual }
            .flatMap { nic -> nic.inetAddresses.toList().filterIsInstance<Inet4Address>().filter { it.isSiteLocalAddress }.map { nic.name to it.hostAddress.orEmpty() } }
        }.getOrDefault(emptyList())
        val found = linkedMapOf<String, LanDevice>()
        runCatching {
            java.net.DatagramSocket().use { socket ->
                socket.broadcast = true; socket.soTimeout = 250
                val message = SCAN_QUESTION.toByteArray(Charsets.US_ASCII)
                // Some routers drop broadcasts between Wi-Fi clients: each neighbour is also asked directly.
                val targets = broadcastTargets() + subnetNeighbours(lanAddress(lan)).map(java.net.InetAddress::getByName)
                targets.forEach { address -> runCatching { socket.send(java.net.DatagramPacket(message, message.size, address, PORT)) } }
                val end = System.currentTimeMillis() + waitMs
                val buffer = ByteArray(256)
                while (System.currentTimeMillis() < end) {
                    val packet = java.net.DatagramPacket(buffer, buffer.size)
                    try { socket.receive(packet) } catch (_: java.net.SocketTimeoutException) { continue }
                    val address = packet.address.takeIf { it.isSiteLocalAddress }?.hostAddress ?: continue
                    if (address in own) continue
                    parseScanAnswer(String(packet.data, 0, packet.length, Charsets.UTF_8), address)?.let { found[address] = it }
                }
            }
        }
        found.values.sortedWith(compareBy({ it.kind != "tv" }, { it.name }))
    }

    /** Pairs with a device found by [scan]; its screen shows [code] and asks to allow this phone. */
    suspend fun requestPairing(context: Context, device: LanDevice, code: Int) {
        require(device.host.matches(Regex("[0-9.]{7,15}")) && java.net.InetAddress.getByName(device.host).isSiteLocalAddress) { "Adresse locale invalide." }
        val reply = withContext(Dispatchers.IO) {
            runCatching {
                Socket().use {
                    it.connect(InetSocketAddress(device.host, PORT), 3000); it.soTimeout = (PAIR_WAIT_MS + 5_000).toInt()
                    writeFrame(it, gson.toJson(RemoteCommand("", PAIR_REQUEST, query = android.os.Build.MODEL, position = code.toLong())))
                    readFrame(it.getInputStream())
                }
            }.getOrElse { throw IllegalStateException("${device.name} ne répond pas. Ouvrez TvSama dessus (version à jour).") }
        }
        val secret = pairingToken(reply) ?: error(if (reply == "BUSY") "Une autre demande est en cours sur ${device.name}." else "Refusé sur ${device.name}.")
        remember(context, device.host, secret)
    }

    private fun remember(context: Context, host: String, secret: String) {
        prefs(context).edit().putString("paired_tv_host", host).putString("paired_tv_token", secret)
            .remove("remote_known").remove("remote_pushed").remove("remote_pushed_favorites").apply()
        targetState.value = host
        reachableState.value = true
    }

    internal const val SCAN_QUESTION = "TVSAMA-SCAN"
    private const val SCAN_ANSWER = "TVSAMA-HERE "
    internal const val PAIR_REQUEST = "pair_request"
    private const val PAIR_WAIT_MS = 45_000L

    internal fun deviceKind(context: Context): String = when {
        android.os.Build.DEVICE == "desktop" -> "pc"
        context.isTelevision() -> "tv"
        else -> "screen"
    }
    internal fun pairingName(raw: String): String = raw.replace(Regex("\\p{Cntrl}"), "").trim().take(40).ifBlank { "Un téléphone" }
    internal fun scanAnswer(name: String, kind: String): String = SCAN_ANSWER + kind + " " + pairingName(name)
    internal fun parseScanAnswer(text: String, host: String): LanDevice? {
        if (!text.startsWith(SCAN_ANSWER)) return null
        val kind = text.removePrefix(SCAN_ANSWER).substringBefore(' ')
        if (kind !in listOf("tv", "pc", "screen")) return null
        return LanDevice(pairingName(text.removePrefix(SCAN_ANSWER).substringAfter(' ', "")), host, kind)
    }
    internal fun pairingToken(reply: String): String? =
        reply.removePrefix("TOKEN ").takeIf { reply.startsWith("TOKEN ") && it.matches(Regex("[a-zA-Z0-9]{12,64}")) }
    /** The other addresses of this device's /24 (a home Wi-Fi), for routers that drop broadcasts. */
    internal fun subnetNeighbours(address: String?): List<String> {
        val parts = address?.split('.')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 4 } ?: return emptyList()
        val prefix = parts.take(3).joinToString(".")
        return (1..254).filter { it != parts[3] }.map { "$prefix.$it" }
    }

    suspend fun pair(context: Context, raw: String) {
        val uri = Uri.parse(raw)
        val web = uri.scheme == "http" && uri.port == PORT && uri.path == "/pair"
        val host = if (web) uri.host.orEmpty() else uri.getQueryParameter("host").orEmpty()
        val secret = uri.getQueryParameter("token").orEmpty()
        require((web || uri.scheme == "tvsama" && uri.host == "pair") && secret.matches(Regex("[a-zA-Z0-9]{12,64}"))) { "QR code TvSama invalide." }
        require(host.matches(Regex("[0-9.]{7,15}")) && java.net.InetAddress.getByName(host).isSiteLocalAddress) { "Ce QR code doit être renouvelé sur la télévision." }
        exchange(host, RemoteCommand(secret, "pair"))
        remember(context, host, secret)
    }
    suspend fun send(context: Context, command: RemoteCommand) {
        withTarget(context) { host -> exchange(host, command.copy(token = prefs(context).getString("paired_tv_token", "").orEmpty())) }
    }

    /** The TV's playback, for the remote screen: a few hundred bytes, nothing read or written on the TV. */
    suspend fun poll(context: Context): RemoteSnapshot = withContext(Dispatchers.IO) {
        val previous = remoteState.value
        val reply = withTarget(context) { host ->
            exchange(host, RemoteCommand(token = prefs(context).getString("paired_tv_token", "").orEmpty(),
                action = "state", query = previous.playback.mediaKey, knownSources = knownSources(previous)))
        }
        keepMedia(previous, decodeSnapshot(reply)).also { remoteState.value = it }
    }

    /**
     * History, hidden resumes and Ma liste, both ways, by difference: the phone pushes only what
     * it changed since the last exchange, the TV answers "unchanged" when the phone already holds
     * its library. The TV thus does no work at all while nothing changes.
     */
    suspend fun sync(context: Context) = withContext(Dispatchers.IO) {
        if (target.value == null) return@withContext
        val library = LibraryStore(context)
        val settings = prefs(context)
        val pushHistory = settings.getLong("remote_pushed", 0) != library.localChangeHash()
        val favoritesAt = library.favoritesAt()
        val pushFavorites = settings.getLong("remote_pushed_favorites", -1) != favoritesAt
        val previous = remoteState.value
        val reply = withTarget(context) { host ->
            exchange(host, RemoteCommand(token = settings.getString("paired_tv_token", "").orEmpty(), action = "sync",
                query = previous.playback.mediaKey, knownSources = knownSources(previous),
                history = if (pushHistory) library.history().take(100).map(::entry) else emptyList(),
                hidden = if (pushHistory) library.hiddenResumeTimes() else emptyMap(),
                known = settings.getLong("remote_known", 0),
                favorites = if (pushFavorites) library.favorites().take(300).map(::card) else null, favoritesAt = favoritesAt))
        }
        val state = decodeSnapshot(reply)
        if (!state.unchanged) {
            library.mergeHistory(state.history)
            library.mergeHiddenResume(state.hidden)
            state.favorites?.let { library.mergeFavorites(it, state.favoritesAt) }
        }
        // What the phone now holds came from, or went to, the TV: neither is sent again.
        settings.edit().putLong("remote_known", state.library).putLong("remote_pushed", library.localChangeHash())
            .putLong("remote_pushed_favorites", library.favoritesAt()).apply()
        remoteState.value = keepMedia(previous, state.copy(history = emptyList(), hidden = emptyMap(), favorites = null))
    }

    /** The TV leaves out the title's details the phone already holds: keep them. */
    private fun keepMedia(previous: RemoteSnapshot, next: RemoteSnapshot): RemoteSnapshot {
        var playback = next.playback
        val before = previous.playback
        if (playback.anime == null && playback.mediaKey.isNotBlank() && playback.mediaKey == before.mediaKey)
            playback = playback.copy(anime = before.anime, episode = before.episode)
        if (playback.sources == null && playback.sourcesKey.isNotBlank() && playback.sourcesKey == before.sourcesKey)
            playback = playback.copy(sources = before.sources)
        return next.copy(playback = playback)
    }
    private fun knownSources(previous: RemoteSnapshot) = previous.playback.sourcesKey.takeIf { previous.playback.sources != null }.orEmpty()

    /**
     * Runs [block] on the paired TV. If the TV no longer answers at its address (the box restarted
     * and got another one), it is looked for on the Wi-Fi once, by its pairing fingerprint, and
     * the new address replaces the old one: no new QR code to scan.
     */
    private suspend fun <T> withTarget(context: Context, block: suspend (String) -> T): T {
        val host = target.value ?: error("Aucun appareil associé.")
        return try { block(host).also { reachableState.value = true } }
        catch (e: CancellationException) { throw e }
        catch (e: java.io.IOException) {
            val found = rediscover(context)?.takeIf { it != host }
            if (found == null) { reachableState.value = false; throw e }
            prefs(context).edit().putString("paired_tv_host", found).apply()
            targetState.value = found
            try { block(found).also { reachableState.value = true } }
            catch (again: java.io.IOException) { reachableState.value = false; throw again }
        }
    }

    /** First eight bytes of the token's SHA-256: names the TV on the Wi-Fi without revealing its token. */
    internal fun fingerprint(secret: String): String = java.security.MessageDigest.getInstance("SHA-256")
        .digest(secret.toByteArray(Charsets.UTF_8)).take(8).joinToString("") { "%02x".format(it) }
    internal fun discoveryAnswer(packet: String, secret: String): Boolean = packet == "TVSAMA?" + fingerprint(secret)

    @Volatile private var lastDiscovery = 0L
    /** Broadcasts "who has this pairing?" and returns the address that answers, at most once every 20 s. */
    internal suspend fun rediscover(context: Context, targets: List<java.net.InetAddress> = broadcastTargets()): String? = withContext(Dispatchers.IO) {
        val secret = prefs(context).getString("paired_tv_token", null) ?: return@withContext null
        val now = System.currentTimeMillis()
        if (now - lastDiscovery < 20_000) return@withContext null
        lastDiscovery = now
        runCatching {
            java.net.DatagramSocket().use { socket ->
                socket.broadcast = true; socket.soTimeout = 1500
                val message = ("TVSAMA?" + fingerprint(secret)).toByteArray(Charsets.US_ASCII)
                targets.forEach { address -> runCatching { socket.send(java.net.DatagramPacket(message, message.size, address, PORT)) } }
                val buffer = ByteArray(16)
                val packet = java.net.DatagramPacket(buffer, buffer.size)
                socket.receive(packet)
                packet.address.takeIf { String(packet.data, 0, packet.length, Charsets.US_ASCII) == "TVSAMA!" &&
                    (it.isSiteLocalAddress || it.isLoopbackAddress) }?.hostAddress
            }
        }.getOrNull()
    }
    internal fun resetDiscoveryPace() { lastDiscovery = 0 }
    private fun broadcastTargets(): List<java.net.InetAddress> = (runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { nic -> nic.interfaceAddresses.mapNotNull { it.broadcast } }
    }.getOrDefault(emptyList()) + java.net.InetAddress.getByName("255.255.255.255")).distinct()
    private suspend fun exchange(host: String, command: RemoteCommand) = withContext(Dispatchers.IO) {
        Socket().use {
            it.connect(InetSocketAddress(host, PORT), 3000); it.soTimeout = 4000
            writeFrame(it, gson.toJson(command.copy(anime = command.anime?.let(::compact))))
            val reply = readFrame(it.getInputStream())
            if (command.action !in listOf("sync", "state")) check(reply == "OK") { "La télévision est occupée. Réessayez." }
            reply
        }
    }
    private fun readFrame(stream: java.io.InputStream): String {
        val input = DataInputStream(stream)
        val size = input.readInt(); require(size in 1..MAX_FRAME)
        return ByteArray(size).also { input.readFully(it) }.toString(Charsets.UTF_8)
    }
    private fun writeFrame(socket: Socket, value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8); require(bytes.size in 1..MAX_FRAME)
        DataOutputStream(socket.getOutputStream()).apply { writeInt(bytes.size); write(bytes); flush() }
    }
}

internal fun remoteKeyCode(key: String): Int? = when (key) {
    "up" -> android.view.KeyEvent.KEYCODE_DPAD_UP
    "down" -> android.view.KeyEvent.KEYCODE_DPAD_DOWN
    "left" -> android.view.KeyEvent.KEYCODE_DPAD_LEFT
    "right" -> android.view.KeyEvent.KEYCODE_DPAD_RIGHT
    "ok" -> android.view.KeyEvent.KEYCODE_DPAD_CENTER
    "back" -> android.view.KeyEvent.KEYCODE_BACK
    "home" -> android.view.KeyEvent.KEYCODE_HOME
    "volume_up" -> android.view.KeyEvent.KEYCODE_VOLUME_UP
    "volume_down" -> android.view.KeyEvent.KEYCODE_VOLUME_DOWN
    else -> null
}
