package fr.nekotv

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/**
 * IMDb ratings, read from IMDb's public "title.ratings" dataset (personal, non-commercial use).
 * Once a week the file (~9 MB compressed) is turned into a sorted index of titles with at least
 * [MIN_VOTES] votes (~3.5 MB on disk, 8 bytes per title); a rating is then a binary search in that
 * file: nothing stays in memory, and no request is made per title.
 */
internal object ImdbRatings {
    private const val ADDRESS = "https://datasets.imdbws.com/title.ratings.tsv.gz"
    private const val FILE = "imdb_ratings.bin"
    private const val MIN_VOTES = 100
    private const val MAX_AGE_MS = 7L * 86_400_000
    private const val RETRY_MS = 6L * 3_600_000

    data class Rating(val value: Double, val votes: Int)

    private val refreshing = Mutex()
    @Volatile private var lastAttempt = 0L
    private val recent = BoundedCache<Int, Rating?>(64)

    private fun file(context: Context) = File(context.applicationContext.filesDir, FILE)

    fun available(context: Context) = file(context).length() >= 8

    /**
     * The IMDb id of a page that has none yet, from its TMDb id: one small request, kept on the
     * device, so the rating shows as soon as the page opens instead of after the sites answer.
     */
    suspend fun imdbIdFor(context: Context, anime: Anime): String? = withContext(Dispatchers.IO) {
        anime.imdbId?.takeIf { it.startsWith("tt") }?.let { return@withContext it }
        val id = TitleFacts.tmdbId(context, anime) ?: return@withContext null
        val kind = if (anime.tag == "Film") "movie" else "tv"
        val prefs = context.applicationContext.getSharedPreferences("tmdb_imdb_ids", Context.MODE_PRIVATE)
        val key = "$kind|$id"
        prefs.getString(key, null)?.let { stored -> return@withContext stored.takeIf { it.startsWith("tt") } }
        val token = tmdbToken().takeIf { it.isNotBlank() } ?: return@withContext null
        try {
            val found = getJson("/3/$kind/$id/external_ids?language=fr-FR", token).optString("imdb_id").takeIf { it.startsWith("tt") }
            // A page without IMDb id is asked again a later time, not on every opening of this session.
            prefs.edit().apply { if (prefs.all.size > 600) clear() }.putString(key, found ?: "-").apply()
            found
        } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    }

    /** "tt0111161" → 111161. */
    internal fun number(imdbId: String?): Int? =
        imdbId?.trim()?.takeIf { it.length in 9..12 && it.startsWith("tt") }?.substring(2)?.toIntOrNull()?.takeIf { it > 0 }

    /** "8,1" — the French way, one decimal. */
    fun label(rating: Rating): String = String.format(java.util.Locale.FRANCE, "%.1f", rating.value)

    /** The rating of a title, or null when unknown (no index yet, or too few votes). */
    fun lookup(context: Context, imdbId: String?): Rating? {
        val id = number(imdbId) ?: return null
        recent[id]?.let { return it }
        val index = file(context).takeIf { it.length() >= 8 } ?: return null
        return runCatching { RandomAccessFile(index, "r").use { find(it, id) } }.getOrNull().also { recent[id] = it }
    }

    internal fun find(index: RandomAccessFile, id: Int): Rating? {
        var low = 0L
        var high = index.length() / 8 - 1
        while (low <= high) {
            val middle = (low + high) ushr 1
            index.seek(middle * 8)
            val record = index.readLong()
            val found = (record ushr 32).toInt()
            when {
                found < id -> low = middle + 1
                found > id -> high = middle - 1
                else -> return Rating(((record ushr 24) and 0xFF).toInt() / 10.0, (record and 0xFFFFFF).toInt())
            }
        }
        return null
    }

    /**
     * Converts the dataset (`tconst\taverageRating\tnumVotes`, gzip already removed) into the
     * index: records `id:32 | rating×10:8 | votes:24`, sorted by id. Returns the number of titles.
     */
    internal fun convert(input: InputStream, output: OutputStream, minVotes: Int = MIN_VOTES): Int {
        var records = LongArray(1 shl 19)
        var count = 0
        val buffer = ByteArray(64 * 1024)
        var field = 0
        var id = 0L; var rating = 0; var decimals = -1; var votes = 0L
        var valid = true
        var header = true
        fun end() {
            if (!header && valid && field == 2 && id in 1..Int.MAX_VALUE && votes >= minVotes) {
                if (count == records.size) records = records.copyOf(records.size * 2)
                val tenths = (if (decimals < 0) rating * 10 else rating).coerceIn(0, 100)
                records[count++] = (id shl 32) or (tenths.toLong() shl 24) or votes.coerceAtMost(0xFFFFFF)
            }
            header = false; field = 0; id = 0; rating = 0; decimals = -1; votes = 0; valid = true
        }
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            for (i in 0 until read) {
                val c = buffer[i].toInt()
                when {
                    c == '\n'.code -> end()
                    c == '\t'.code -> field++
                    c == '\r'.code -> Unit
                    header -> Unit
                    field == 0 -> when (c) {
                        't'.code -> Unit
                        in '0'.code..'9'.code -> id = id * 10 + (c - '0'.code)
                        else -> valid = false
                    }
                    field == 1 -> when (c) {
                        '.'.code -> decimals = 0
                        in '0'.code..'9'.code -> if (decimals < 0) rating = rating * 10 + (c - '0'.code)
                            else if (decimals++ == 0) rating = rating * 10 + (c - '0'.code)
                        else -> valid = false
                    }
                    field == 2 -> if (c in '0'.code..'9'.code) votes = votes * 10 + (c - '0'.code) else valid = false
                }
            }
        }
        if (field > 0) end()
        // IMDb sorts its ids as text ("tt10…" before "tt2…"): sort them as numbers.
        java.util.Arrays.sort(records, 0, count)
        DataOutputStream(output.buffered(64 * 1024)).let { out ->
            for (i in 0 until count) out.writeLong(records[i])
            out.flush()
        }
        return count
    }

    /** Downloads a fresh index when it is missing or older than a week, on an unmetered network. */
    suspend fun refreshIfStale(context: Context) = withContext(Dispatchers.IO) {
        val index = file(context)
        val now = System.currentTimeMillis()
        if (index.exists() && now - index.lastModified() < MAX_AGE_MS) return@withContext
        if (now - lastAttempt < RETRY_MS) return@withContext
        val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
        if (connectivity?.isActiveNetworkMetered == true) return@withContext
        if (!refreshing.tryLock()) return@withContext
        lastAttempt = now
        val previousPriority = android.os.Process.getThreadPriority(android.os.Process.myTid())
        try {
            // A weak projector must not feel it: lowest priority, streamed, never held in memory.
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            val partial = File(index.parentFile, "$FILE.part")
            val connection = (URL(ADDRESS).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000; readTimeout = 20_000
            }
            try {
                check(connection.responseCode == HttpURLConnection.HTTP_OK) { "IMDb HTTP ${connection.responseCode}" }
                val titles = GZIPInputStream(BufferedInputStream(connection.inputStream, 64 * 1024), 64 * 1024).use { input ->
                    partial.outputStream().use { output -> convert(input, output) }
                }
                check(titles > 10_000) { "Index IMDb incomplet" }
                check(partial.renameTo(index)) { "Index IMDb non enregistré" }
                recent.clear()
            } finally {
                connection.disconnect()
                partial.delete()
            }
        } catch (e: CancellationException) { throw e } catch (_: Exception) {
        } finally {
            android.os.Process.setThreadPriority(previousPriority)
            refreshing.unlock()
        }
    }
}
