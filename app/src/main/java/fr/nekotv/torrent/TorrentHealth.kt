package fr.nekotv.torrent

import fr.nekotv.VideoSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap

/**
 * État réel des torrents, demandé aux trackers publics juste avant de les proposer.
 *
 * Les extensions publient un nombre de sources relevé lors de leur indexation, parfois des mois
 * plus tôt : pour Doctor Who, « 4 » pour un pack à 13 sources, « 7 » pour un torrent qui n'en avait
 * plus qu'une, rien du tout pour un pack à 1 source et 8 clients en attente. Le protocole de
 * scrape des trackers UDP (BEP 15) donne le vrai nombre en une seule requête pour tous les torrents,
 * quelques dizaines d'octets, sans rejoindre l'essaim ni télécharger quoi que ce soit.
 */
internal object TorrentHealth {
    /** Sources (seeders) et clients (leechers) vus au plus par un tracker, et combien ont répondu. */
    data class Swarm(val seeders: Int, val leechers: Int, val trackers: Int)

    private const val PROTOCOL_ID = 0x41727101980L
    private const val CONNECT = 0
    private const val SCRAPE = 2
    /** BEP 15 : au plus 74 empreintes par requête de scrape. */
    private const val BATCH = 74
    private const val TTL_MS = 15 * 60_000L
    /** Trackers interrogés à la fois : ceux du torrent d'abord, puis la liste publique. */
    private const val MAX_TRACKERS = 10

    private val cache = ConcurrentHashMap<String, Pair<Swarm, Long>>()
    /** Une requête peut rester bloquée sur un DNS : elle finit seule, sans retenir la recherche. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun infoHash(magnet: String): String? = Regex("(?i)btih:([0-9a-f]{40})").find(magnet)?.groupValues?.get(1)?.lowercase()

    /** Trackers UDP des magnets puis de la liste publique, sans doublon. */
    fun udpTrackers(magnets: List<String>, public: List<String> = TrackerList.all()): List<Pair<String, Int>> {
        val own = magnets.flatMap { magnet ->
            Regex("[?&]tr=([^&]+)").findAll(magnet).map { java.net.URLDecoder.decode(it.groupValues[1], "UTF-8") }.toList()
        }
        return (own + public).mapNotNull { url ->
            Regex("(?i)^udp://([a-z0-9.-]+):(\\d{1,5})").find(url.trim())?.let { it.groupValues[1].lowercase() to it.groupValues[2].toInt() }
        }.distinct().take(MAX_TRACKERS)
    }

    internal fun connectRequest(transaction: Int): ByteArray =
        ByteBuffer.allocate(16).putLong(PROTOCOL_ID).putInt(CONNECT).putInt(transaction).array()

    internal fun scrapeRequest(connection: Long, transaction: Int, hashes: List<String>): ByteArray =
        ByteBuffer.allocate(16 + 20 * hashes.size).putLong(connection).putInt(SCRAPE).putInt(transaction).apply {
            hashes.forEach { hash -> put(ByteArray(20) { hash.substring(it * 2, it * 2 + 2).toInt(16).toByte() }) }
        }.array()

    internal fun parseConnect(data: ByteArray, length: Int, transaction: Int): Long? {
        if (length < 16) return null
        val buffer = ByteBuffer.wrap(data, 0, length)
        return if (buffer.int == CONNECT && buffer.int == transaction) buffer.long else null
    }

    /** Empreinte → (sources, clients), ou null pour une réponse d'erreur ou d'une autre requête. */
    internal fun parseScrape(data: ByteArray, length: Int, transaction: Int, hashes: List<String>): Map<String, Pair<Int, Int>>? {
        if (length < 8 + 12 * hashes.size) return null
        val buffer = ByteBuffer.wrap(data, 0, length)
        if (buffer.int != SCRAPE || buffer.int != transaction) return null
        return hashes.associateWith {
            val seeders = buffer.int; buffer.int /* téléchargements terminés */; val leechers = buffer.int
            seeders.coerceAtLeast(0) to leechers.coerceAtLeast(0)
        }
    }

    /** Un tracker : connexion puis scrape, chaque réponse attendue au plus [timeoutMs]. */
    internal fun scrapeTracker(host: String, port: Int, hashes: List<String>, timeoutMs: Int): Map<String, Pair<Int, Int>> {
        val address = InetAddress.getByName(host)
        DatagramSocket().use { socket ->
            socket.soTimeout = timeoutMs
            val random = java.util.Random()
            val buffer = ByteArray(8 + 12 * BATCH)
            fun exchange(request: ByteArray): Int {
                socket.send(DatagramPacket(request, request.size, address, port))
                val packet = DatagramPacket(buffer, buffer.size)
                socket.receive(packet)
                return packet.length
            }
            var transaction = random.nextInt()
            val connection = parseConnect(buffer, exchange(connectRequest(transaction)), transaction) ?: return emptyMap()
            val out = HashMap<String, Pair<Int, Int>>()
            for (batch in hashes.chunked(BATCH)) {
                transaction = random.nextInt()
                parseScrape(buffer, exchange(scrapeRequest(connection, transaction, batch)), transaction, batch)?.let(out::putAll)
            }
            return out
        }
    }

    /** Réponses de plusieurs trackers : le plus grand nombre vu, et combien ont répondu. */
    internal fun merge(answers: List<Map<String, Pair<Int, Int>>>, hashes: List<String>): Map<String, Swarm> =
        hashes.associateWith { hash ->
            val seen = answers.mapNotNull { it[hash] }
            Swarm(seen.maxOfOrNull { it.first } ?: 0, seen.maxOfOrNull { it.second } ?: 0, seen.size)
        }.filterValues { it.trackers > 0 }

    /** État des torrents [hashes], depuis le cache ou les trackers, en [budgetMs] au plus. */
    suspend fun check(hashes: List<String>, trackers: List<Pair<String, Int>>, budgetMs: Long = 2_500,
        scrape: (String, Int, List<String>, Int) -> Map<String, Pair<Int, Int>> = ::scrapeTracker,
        now: Long = System.currentTimeMillis()): Map<String, Swarm> {
        val fresh = hashes.mapNotNull { hash -> cache[hash]?.takeIf { now - it.second < TTL_MS }?.let { hash to it.first } }.toMap()
        val missing = hashes.filter { it !in fresh }.distinct()
        if (missing.isEmpty() || trackers.isEmpty()) return fresh
        val answers = java.util.Collections.synchronizedList(mutableListOf<Map<String, Pair<Int, Int>>>())
        val jobs = trackers.map { (host, port) ->
            scope.launch { runCatching { scrape(host, port, missing, budgetMs.toInt()) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let(answers::add) }
        }
        withTimeoutOrNull(budgetMs + 300) { jobs.joinAll() }
        val merged = merge(synchronized(answers) { answers.toList() }, missing)
        merged.forEach { (hash, swarm) -> cache[hash] = swarm to now }
        return fresh + merged
    }

    /**
     * Les sources avec leur nombre réel de sources et de clients. Un torrent pour lequel au moins
     * deux trackers répondent sans aucune source passe à 0 et n'est plus proposé, sauf si assez de
     * clients ont de quoi s'échanger le fichier (StreamQualityPicker.isDead). Sans réponse (UDP
     * bloqué sur le réseau), le nombre publié par l'extension reste.
     */
    suspend fun refresh(sources: List<VideoSource>, budgetMs: Long = 2_500, public: List<String> = TrackerList.all(),
        scrape: (String, Int, List<String>, Int) -> Map<String, Pair<Int, Int>> = ::scrapeTracker): List<VideoSource> {
        val torrents = sources.filter { it.mimeType == "application/x-bittorrent" }
        val hashes = torrents.mapNotNull { infoHash(it.url) }.distinct()
        if (hashes.isEmpty()) return sources
        val live = check(hashes, udpTrackers(torrents.map { it.url }, public), budgetMs, scrape)
        return sources.map { source ->
            val swarm = infoHash(source.url)?.let(live::get) ?: return@map source
            when {
                swarm.seeders > 0 -> source.copy(seeders = swarm.seeders, leechers = swarm.leechers)
                swarm.trackers >= 2 -> source.copy(seeders = 0, leechers = swarm.leechers)
                else -> source
            }
        }
    }

    internal fun resetForTests() = cache.clear()
}
