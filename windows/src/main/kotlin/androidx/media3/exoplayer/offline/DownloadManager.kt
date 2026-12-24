package androidx.media3.exoplayer.offline

import android.content.Context
import android.net.Uri
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.HttpRoute
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.SimpleCache
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Téléchargements hors ligne du bureau, avec l'API de Media3 : un fichier vidéo (MP4, MKV…) est
 * enregistré tel quel et reprend où il s'était arrêté ; un flux HLS est enregistré segment par
 * segment avec une liste de lecture locale (variante la plus haute, ses pistes audio et
 * sous-titres, clés et segments d'initialisation), lisible sans réseau.
 */
class DownloadManager(
    context: Context,
    databaseProvider: androidx.media3.database.DatabaseProvider,
    private val cache: Cache,
    upstream: DataSource.Factory,
    private val executor: java.util.concurrent.Executor,
) {
    interface Listener {
        fun onDownloadChanged(downloadManager: DownloadManager, download: Download, finalException: Exception?) {}
        fun onDownloadRemoved(downloadManager: DownloadManager, download: Download) {}
        fun onIdle(downloadManager: DownloadManager) {}
    }

    private val route: HttpRoute = upstream.desktopRoute()
    private val store = (cache as SimpleCache)
    private val indexFile = File(store.directory, "downloads.json")
    private val downloads = ConcurrentHashMap<String, Download>()
    private val running = ConcurrentHashMap<String, Pair<Future<*>, AtomicBoolean>>()
    private val listeners = CopyOnWriteArrayList<Listener>()
    private val runner: ExecutorService = Executors.newFixedThreadPool(2) { Thread(it, "tvsama-download").apply { isDaemon = true } }
    var maxParallelDownloads = 2

    init {
        load()
        instances.add(this)
    }

    val downloadIndex: DownloadIndex = object : DownloadIndex {
        override fun getDownload(id: String): Download? = downloads[id]
        override fun getDownloads(vararg states: Int): DownloadCursor {
            val list = downloads.values.filter { states.isEmpty() || it.state in states }.sortedBy { it.startTimeMs }
            return object : DownloadCursor {
                var index = -1
                override val count get() = list.size
                override val download get() = list[index]
                override fun moveToNext() = ++index < list.size
                override fun close() {}
            }
        }
    }

    fun addListener(listener: Listener) { listeners.add(listener) }
    fun removeListener(listener: Listener) { listeners.remove(listener) }

    fun addDownload(request: DownloadRequest) {
        val existing = downloads[request.id]
        if (existing != null && (existing.state == Download.STATE_COMPLETED || running.containsKey(request.id))) return
        val now = System.currentTimeMillis()
        update(Download(request, Download.STATE_QUEUED, existing?.startTimeMs ?: now, now, existing?.contentLength ?: -1,
            Download.FAILURE_REASON_NONE, existing?.bytesDownloaded ?: 0, existing?.percentDownloaded ?: 0f), null)
        start(request.id)
    }

    fun removeDownload(id: String) {
        running.remove(id)?.let { (future, cancelled) -> cancelled.set(true); future.cancel(true) }
        val removed = downloads.remove(id) ?: return
        store.removeResource(id)
        save()
        listeners.forEach { it.onDownloadRemoved(this, removed) }
    }

    fun pauseDownloads() {
        running.values.forEach { (future, cancelled) -> cancelled.set(true); future.cancel(true) }
        running.clear()
    }

    fun resumeDownloads() {
        downloads.values.filter { it.state == Download.STATE_QUEUED || it.state == Download.STATE_DOWNLOADING || it.state == Download.STATE_STOPPED }
            .forEach { start(it.request.id) }
    }

    /** Fichier local à lire pour un téléchargement terminé (liste HLS locale ou fichier vidéo). */
    fun localMedia(id: String): File? = store.existingResourceDir(id)?.let { dir ->
        File(dir, "index.m3u8").takeIf { it.isFile } ?: dir.listFiles().orEmpty().firstOrNull { it.name.startsWith("media.") }
    }

    private fun start(id: String) {
        if (running.containsKey(id)) return
        val cancelled = AtomicBoolean(false)
        val future = runner.submit {
            val download = downloads[id] ?: return@submit
            try {
                set(id, Download.STATE_DOWNLOADING)
                val dir = store.resourceDir(id)
                val mime = download.request.mimeType.orEmpty().lowercase()
                val url = download.request.uri.toString()
                val hls = "mpegurl" in mime || url.substringBefore('?').endsWith(".m3u8", true)
                if (hls) HlsJob(id, url, dir, cancelled).run() else ProgressiveJob(id, url, dir, cancelled).run()
                if (!cancelled.get()) {
                    val done = downloads[id] ?: return@submit
                    update(copy(done, state = Download.STATE_COMPLETED, percent = 100f), null)
                }
            } catch (e: Exception) {
                if (cancelled.get() || Thread.currentThread().isInterrupted) return@submit
                val current = downloads[id] ?: return@submit
                update(copy(current, state = Download.STATE_FAILED, failure = Download.FAILURE_REASON_UNKNOWN), e)
            } finally {
                running.remove(id)
                if (running.isEmpty()) listeners.forEach { it.onIdle(this) }
            }
        }
        running[id] = future to cancelled
    }

    private fun copy(d: Download, state: Int = d.state, bytes: Long = d.bytesDownloaded, percent: Float = d.percentDownloaded,
                     length: Long = d.contentLength, failure: Int = d.failureReason) =
        Download(d.request, state, d.startTimeMs, System.currentTimeMillis(), length, failure, bytes, percent)

    private fun set(id: String, state: Int) { downloads[id]?.let { update(copy(it, state = state), null) } }

    private var lastSave = 0L
    private fun progress(id: String, bytes: Long, percent: Float, length: Long = -1) {
        val current = downloads[id] ?: return
        val next = copy(current, bytes = bytes, percent = percent.coerceIn(0f, 100f), length = if (length > 0) length else current.contentLength)
        downloads[id] = next
        val now = System.currentTimeMillis()
        if (now - lastSave > 1_000) { lastSave = now; save(); listeners.forEach { it.onDownloadChanged(this, next, null) } }
    }

    private fun update(download: Download, error: Exception?) {
        downloads[download.request.id] = download
        save()
        listeners.forEach { it.onDownloadChanged(this, download, error) }
    }

    @Synchronized private fun save() {
        val array = JSONArray()
        downloads.values.forEach { d ->
            array.put(JSONObject().put("id", d.request.id).put("uri", d.request.uri.toString()).put("mime", d.request.mimeType ?: JSONObject.NULL)
                .put("state", d.state).put("start", d.startTimeMs).put("length", d.contentLength).put("bytes", d.bytesDownloaded)
                .put("percent", d.percentDownloaded.toDouble()).put("failure", d.failureReason))
        }
        val tmp = File(indexFile.path + ".tmp")
        tmp.writeText(array.toString())
        if (!tmp.renameTo(indexFile)) { indexFile.delete(); tmp.renameTo(indexFile) }
    }

    private fun load() {
        val text = runCatching { indexFile.readText() }.getOrNull() ?: return
        runCatching {
            val array = JSONArray(text)
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                val request = DownloadRequest(o.getString("id"), Uri.parse(o.getString("uri")), o.optString("mime").takeIf { it.isNotEmpty() && it != "null" })
                var state = o.optInt("state")
                // Interrompu par la fermeture : repris par resumeDownloads().
                if (state == Download.STATE_DOWNLOADING) state = Download.STATE_QUEUED
                downloads[request.id] = Download(request, state, o.optLong("start"), o.optLong("start"), o.optLong("length", -1),
                    o.optInt("failure"), o.optLong("bytes"), o.optDouble("percent", 0.0).toFloat())
            }
        }
    }

    // ---------------------------------------------------------------- Transferts

    private fun fetch(url: String, position: Long = 0, length: Long = -1): okhttp3.Response {
        val spec = DataSpec.Builder().setUri(url).setPosition(position).setLength(length).build()
        val response = route.client.newCall(route.request(spec)).execute()
        if (!response.isSuccessful) {
            val code = response.code; response.close()
            throw HttpDataSource.InvalidResponseCodeException(code)
        }
        return response
    }

    private fun fetchText(url: String): String = fetch(url).use { it.body?.string() ?: throw IOException("Réponse vide") }

    private fun fetchTo(url: String, target: File, cancelled: AtomicBoolean, position: Long = 0, length: Long = -1): Long {
        if (target.isFile && target.length() > 0) return target.length()
        val part = File(target.path + ".part")
        fetch(url, position, length).use { response ->
            val body = response.body ?: throw IOException("Réponse vide")
            body.byteStream().use { input -> part.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    if (cancelled.get()) throw InterruptedException()
                    val read = input.read(buffer); if (read < 0) break
                    output.write(buffer, 0, read)
                }
            } }
        }
        if (!part.renameTo(target)) throw IOException("Écriture impossible : ${target.name}")
        return target.length()
    }

    private inner class ProgressiveJob(val id: String, val url: String, val dir: File, val cancelled: AtomicBoolean) {
        fun run() {
            val extension = url.substringBefore('?').substringAfterLast('/', "").substringAfterLast('.', "mp4")
                .lowercase().takeIf { it.length in 2..4 && it.all(Char::isLetterOrDigit) } ?: "mp4"
            val target = File(dir, "media.$extension")
            val part = File(target.path + ".part")
            if (target.isFile) return
            var done = part.length()
            fetch(url, done).use { response ->
                val partial = response.code == 206
                if (!partial) done = 0
                val total = response.body?.contentLength()?.takeIf { it > 0 }?.plus(done) ?: -1
                response.body!!.byteStream().use { input ->
                    java.io.FileOutputStream(part, partial).use { output ->
                        val buffer = ByteArray(128 * 1024)
                        while (true) {
                            if (cancelled.get()) throw InterruptedException()
                            val read = input.read(buffer); if (read < 0) break
                            output.write(buffer, 0, read)
                            done += read
                            progress(id, done, if (total > 0) done * 100f / total else 0f, total)
                        }
                    }
                }
            }
            if (!part.renameTo(target)) throw IOException("Écriture impossible")
        }
    }

    private inner class HlsJob(val id: String, val url: String, val dir: File, val cancelled: AtomicBoolean) {
        private val pool = Executors.newFixedThreadPool(4) { Thread(it, "tvsama-hls").apply { isDaemon = true } }
        private var bytes = 0L

        fun run() {
            try {
                val master = fetchText(url)
                if (!master.contains("#EXT-X-STREAM-INF")) {
                    saveMedia(url, master, "video", weight = 1f, offset = 0f)
                    File(dir, "index.m3u8").writeText("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nvideo/index.m3u8\n")
                    return
                }
                val lines = master.lines()
                data class Variant(val attrs: Map<String, String>, val uri: String)
                val variants = lines.indices.filter { lines[it].startsWith("#EXT-X-STREAM-INF") }.mapNotNull { i ->
                    val uri = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") } ?: return@mapNotNull null
                    Variant(attributes(lines[i].substringAfter(':')), uri)
                }
                // Même choix que la lecture sur un PC : la plus haute définition disponible.
                val chosen = variants.maxByOrNull { it.attrs["BANDWIDTH"]?.toLongOrNull() ?: 0 } ?: error("Liste HLS vide")
                val renditions = lines.filter { it.startsWith("#EXT-X-MEDIA") }.map { attributes(it.substringAfter(':')) }
                    .filter { m -> m["URI"] != null && (m["GROUP-ID"] == chosen.attrs["AUDIO"] || m["GROUP-ID"] == chosen.attrs["SUBTITLES"]) }
                val parts = 1 + renditions.size
                val out = StringBuilder("#EXTM3U\n#EXT-X-INDEPENDENT-SEGMENTS\n")
                renditions.forEachIndexed { index, media ->
                    val folder = "media-$index"
                    val mediaUrl = resolve(url, media["URI"]!!)
                    saveMedia(mediaUrl, fetchText(mediaUrl), folder, 1f / parts, (index + 1f) / parts * 100f)
                    out.append("#EXT-X-MEDIA:").append(media.entries.joinToString(",") { (k, v) ->
                        if (k == "URI") "URI=\"$folder/index.m3u8\"" else if (v.all { it.isLetterOrDigit() || it == '-' || it == '.' } && k !in quoted) "$k=$v" else "$k=\"$v\""
                    }).append('\n')
                }
                val videoUrl = resolve(url, chosen.uri)
                saveMedia(videoUrl, fetchText(videoUrl), "video", 1f / parts, 0f)
                out.append("#EXT-X-STREAM-INF:").append(chosen.attrs.entries.joinToString(",") { (k, v) ->
                    if (v.all { it.isLetterOrDigit() || it == '-' || it == '.' || it == 'x' } && k !in quoted) "$k=$v" else "$k=\"$v\""
                }).append("\nvideo/index.m3u8\n")
                File(dir, "index.m3u8").writeText(out.toString())
            } finally { pool.shutdownNow() }
        }

        private val quoted = setOf("CODECS", "AUDIO", "SUBTITLES", "GROUP-ID", "NAME", "LANGUAGE", "URI", "CHARACTERISTICS", "VIDEO", "CLOSED-CAPTIONS")

        /** Enregistre une liste de segments et ses segments ; [offset]/[weight] placent sa part dans la progression. */
        private fun saveMedia(playlistUrl: String, text: String, folder: String, weight: Float, offset: Float) {
            val target = File(dir, folder).apply { mkdirs() }
            val lines = text.lines()
            val tasks = mutableListOf<Pair<String, File>>()
            data class Range(val length: Long, val offset: Long)
            val ranges = mutableMapOf<File, Range>()
            val out = StringBuilder()
            var segment = 0
            var nextRange: Range? = null
            var lastRangeEnd = 0L
            var keyIndex = 0
            for (raw in lines) {
                val line = raw.trim()
                when {
                    line.startsWith("#EXT-X-BYTERANGE:") -> {
                        val value = line.substringAfter(':')
                        val length = value.substringBefore('@').toLong()
                        val start = value.substringAfter('@', "").toLongOrNull() ?: lastRangeEnd
                        nextRange = Range(length, start); lastRangeEnd = start + length
                    }
                    line.startsWith("#EXT-X-KEY") || line.startsWith("#EXT-X-MAP") -> {
                        val uri = Regex("URI=\"([^\"]+)\"").find(line)?.groupValues?.get(1)
                        if (uri == null) { out.append(line).append('\n'); continue }
                        val name = if (line.startsWith("#EXT-X-KEY")) "key-${keyIndex++}.bin" else "init-${keyIndex++}.mp4"
                        val file = File(target, name)
                        val mapRange = Regex("BYTERANGE=\"(\\d+)@(\\d+)\"").find(line)
                        if (mapRange != null) ranges[file] = Range(mapRange.groupValues[1].toLong(), mapRange.groupValues[2].toLong())
                        tasks += resolve(playlistUrl, uri) to file
                        out.append(line.replace(Regex("URI=\"[^\"]+\""), "URI=\"$name\"").replace(Regex(",?BYTERANGE=\"[^\"]+\""), "")).append('\n')
                    }
                    line.isNotEmpty() && !line.startsWith("#") -> {
                        val ext = line.substringBefore('?').substringAfterLast('.', "ts").lowercase()
                            .takeIf { it.length in 2..4 && it.all(Char::isLetterOrDigit) } ?: "ts"
                        val file = File(target, "seg-%05d.%s".format(segment++, ext))
                        nextRange?.let { ranges[file] = it }; nextRange = null
                        tasks += resolve(playlistUrl, line) to file
                        out.append(file.name).append('\n')
                    }
                    else -> out.append(line).append('\n')
                }
            }
            if (!text.contains("#EXT-X-ENDLIST")) out.append("#EXT-X-ENDLIST\n")
            val total = tasks.size.coerceAtLeast(1)
            val completed = java.util.concurrent.atomic.AtomicInteger()
            val futures = tasks.map { (u, file) ->
                pool.submit {
                    val range = ranges[file]
                    val size = fetchTo(u, file, cancelled, range?.offset ?: 0, range?.length ?: -1)
                    synchronized(this) { bytes += size }
                    val n = completed.incrementAndGet()
                    progress(id, bytes, offset + weight * 100f * n / total)
                }
            }
            try { futures.forEach { it.get() } }
            catch (e: java.util.concurrent.ExecutionException) { throw (e.cause as? Exception) ?: e }
            File(target, "index.m3u8").writeText(out.toString())
        }

        private fun attributes(text: String): Map<String, String> {
            val map = linkedMapOf<String, String>()
            Regex("([A-Z0-9-]+)=(\"[^\"]*\"|[^,]*)").findAll(text).forEach { m -> map[m.groupValues[1]] = m.groupValues[2].trim('"') }
            return map
        }

        private fun resolve(base: String, relative: String): String = runCatching { java.net.URI(base).resolve(relative.trim()).toString() }.getOrDefault(relative)
    }

    companion object {
        private val instances = CopyOnWriteArrayList<DownloadManager>()

        /** Fichier local d'un téléchargement, pour la lecture hors ligne. */
        @JvmStatic fun localMediaFor(uri: String): File? = instances.firstNotNullOfOrNull { manager ->
            manager.downloads.values.firstOrNull { it.request.uri.toString() == uri && it.state == Download.STATE_COMPLETED }
                ?.let { manager.localMedia(it.request.id) }
        }
    }
}
