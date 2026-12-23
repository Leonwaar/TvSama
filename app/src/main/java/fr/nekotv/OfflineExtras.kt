package fr.nekotv

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** What identifies an episode in the skip-timecode and subtitle services. */
internal data class OfflineLookup(val imdb: String, val season: Int, val number: Int, val movie: Boolean)

/**
 * Everything a saved video needs besides its own file: skip timecodes, external subtitles and
 * the resume position. Kept per download job and removed with it, so playback needs no network.
 */
internal object OfflineExtras {
    private const val MAX_SUBTITLE_BYTES = 5L * 1024 * 1024
    // Outlives the screen that started the download; a whole season stays gentle on the services.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Semaphore(3)

    private fun folder(context: Context, jobId: String): File =
        File(File(context.filesDir, "offline_subtitles"), jobId.replace(Regex("[^A-Za-z0-9_-]"), "_"))
    private fun lookups(context: Context) = context.getSharedPreferences("offline_lookup", Context.MODE_PRIVATE)
    private fun positions(context: Context) = context.getSharedPreferences("offline_progress", Context.MODE_PRIVATE)

    /** Called when a download starts: fetches the extras in the background. */
    fun keep(context: Context, jobId: String, title: String, source: VideoSource, lookup: OfflineLookup?) {
        val app = context.applicationContext
        if (lookup != null) lookups(app).edit().putString(jobId, JSONObject().put("imdb", lookup.imdb)
            .put("season", lookup.season).put("number", lookup.number).put("movie", lookup.movie).toString()).apply()
        scope.launch { gate.withPermit {
            runCatching { saveSubtitles(app, jobId, title, source, lookup) }
            if (lookup != null) saveSegments(app, jobId, lookup, attempts = 3)
            // Deleted while we were fetching: leave nothing behind.
            if (runCatching { job(app, jobId).let { it == null || it.status == "REMOVING" } }.getOrDefault(false)) remove(app, jobId)
        } }
    }

    /** Saved timecodes, or a fresh try when the download was made while the service was down. */
    suspend fun segments(context: Context, jobId: String): EpisodeSegments? {
        OfflineSegments.load(context, jobId)?.let { return it }
        val lookup = lookups(context).getString(jobId, null)?.let { text -> runCatching {
            JSONObject(text).let { OfflineLookup(it.getString("imdb"), it.getInt("season"), it.getInt("number"), it.getBoolean("movie")) }
        }.getOrNull() } ?: return null
        return saveSegments(context.applicationContext, jobId, lookup, attempts = 1)
    }

    private suspend fun saveSegments(context: Context, jobId: String, lookup: OfflineLookup, attempts: Int): EpisodeSegments? {
        repeat(attempts) { attempt ->
            if (attempt > 0) delay(5_000)
            val found = runCatching { fetchSegments(lookup.imdb, lookup.season, lookup.number, lookup.movie) }.getOrNull()
            if (found != null && OfflineSegments.save(context, jobId, found)) return found
        }
        return null
    }

    internal suspend fun saveSubtitles(context: Context, jobId: String, title: String, source: VideoSource, lookup: OfflineLookup?) {
        val own = source.subtitles
        val french = setOf("fr", "fra", "fre")
        // Same rule as the player: only look elsewhere when the source brings no French track.
        val extra = if (source.language == "VOSTFR" && own.none { it.language in french } && lookup != null)
            fr.nekotv.torrent.OpenSubtitlesService(context).findFrenchSubtitleOptions(lookup.imdb, title,
                lookup.season, lookup.number).take(1) else emptyList()
        val saved = JSONArray()
        (own.map { it to source.headers } + extra.map { it to emptyMap() }).forEachIndexed { index, (subtitle, headers) ->
            val bytes = runCatching { read(subtitle.url, headers) }.getOrNull() ?: return@forEachIndexed
            val target = File(folder(context, jobId).apply { mkdirs() }, "$index.sub")
            target.writeBytes(bytes)
            saved.put(JSONObject().put("file", target.name).put("language", subtitle.language)
                .put("label", subtitle.label).put("mime", subtitle.mimeType))
        }
        if (saved.length() > 0) File(folder(context, jobId), "index.json").writeText(saved.toString())
    }

    private fun read(url: String, headers: Map<String, String>): ByteArray? {
        if (url.startsWith("file:")) return Uri.parse(url).path?.let(::File)?.takeIf { it.length() in 1..MAX_SUBTITLE_BYTES }?.readBytes()
        val request = Request.Builder().url(url).apply { headers.forEach { (name, value) -> header(name, value) } }.build()
        return MediaNetwork.client.newCall(request).execute().use { response ->
            val body = response.body
            if (!response.isSuccessful || body == null) return null
            val buffer = okio.Buffer()
            while (buffer.size <= MAX_SUBTITLE_BYTES && body.source().read(buffer, 64 * 1024) >= 0) Unit
            buffer.takeIf { it.size in 1..MAX_SUBTITLE_BYTES }?.readByteArray()
        }
    }

    fun subtitles(context: Context, jobId: String): List<VideoSubtitle> = runCatching {
        val folder = folder(context, jobId)
        val index = File(folder, "index.json").takeIf { it.isFile } ?: return emptyList()
        val entries = JSONArray(index.readText())
        (0 until entries.length()).mapNotNull { position ->
            val entry = entries.getJSONObject(position)
            File(folder, entry.getString("file")).takeIf { it.isFile }?.let {
                VideoSubtitle(Uri.fromFile(it).toString(), entry.getString("language"), entry.getString("label"), entry.getString("mime"))
            }
        }
    }.getOrDefault(emptyList())

    /** Resume position; a finished video starts again from the beginning. */
    fun position(context: Context, jobId: String): Long = positions(context).getLong(jobId, 0L)
    fun savePosition(context: Context, jobId: String, position: Long, duration: Long) {
        if (position < 1_000 || duration <= 0) return
        positions(context).edit().putLong(jobId, if (duration - position <= 30_000) 0L else position).apply()
    }

    fun remove(context: Context, jobId: String) {
        OfflineSegments.remove(context, jobId)
        runCatching { folder(context, jobId).deleteRecursively() }
        lookups(context).edit().remove(jobId).apply()
        positions(context).edit().remove(jobId).apply()
    }

    private fun job(context: Context, jobId: String) =
        com.streamflixreborn.streamflix.database.AppDatabase.getInstance(context).downloadJobDao().getJobById(jobId)
}
