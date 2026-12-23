package fr.nekotv

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import java.io.File
import org.json.JSONObject

private const val DOWNLOAD_CHANNEL_ID = "downloads"
private const val DOWNLOAD_NOTIFICATION_ID = 1
private const val DOWNLOAD_SERVICE_SCOPE = "downloads"

@UnstableApi
internal object OfflineDownloads {
    @Volatile private var downloadManager: DownloadManager? = null
    /** Serialises download-job status writes off the main thread, in event order. */
    private val jobWriter = java.util.concurrent.Executors.newSingleThreadExecutor()
    @Volatile private var cache: SimpleCache? = null
    @Volatile private var databaseProvider: StandaloneDatabaseProvider? = null

    /** Keeps download UI dependent on the app's validated native source model. */

    fun getDatabaseProvider(context: Context): StandaloneDatabaseProvider =
        databaseProvider ?: synchronized(this) {
            databaseProvider ?: StandaloneDatabaseProvider(context.applicationContext).also { databaseProvider = it }
        }

    /** Offline downloads only. Never evicted: a download leaves when the user removes it.
     *  (It used to share an LRU cache with streaming, so watching a few films online could
     *  silently evict downloaded episodes and fill a projector's storage up to 10 GB.) */
    fun getCache(context: Context): SimpleCache =
        cache ?: synchronized(this) {
            cache ?: SimpleCache(
                File(context.applicationContext.filesDir, "downloads"),
                NoOpCacheEvictor(),
                getDatabaseProvider(context)
            ).also { cache = it }
        }

    @Volatile private var streamCache: SimpleCache? = null
    /** Small LRU read-ahead cache for online playback and next-episode prefetch, in cacheDir so
     *  Android may reclaim it. Sized for low-storage TV hardware. */
    fun getStreamCache(context: Context): SimpleCache =
        streamCache ?: synchronized(this) {
            streamCache ?: SimpleCache(
                File(context.applicationContext.cacheDir, "media"),
                LeastRecentlyUsedCacheEvictor(streamCacheBytes(LowResourceDevice.isLowResource(context))),
                getDatabaseProvider(context)
            ).also { streamCache = it }
        }

    internal fun streamCacheBytes(lowResource: Boolean): Long = (if (lowResource) 192L else 512L) * 1024 * 1024

    /** One-time clean-up of streaming bytes that older versions wrote into the download store:
     *  only safe when no download exists, since HLS segment keys cannot be told apart. */
    fun pruneLegacyStreamingBytes(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences("tvsama_settings", 0)
        if (prefs.getBoolean("download_cache_split_v1", false)) return
        runCatching {
            val hasDownloads = getDownloadManager(context).downloadIndex.getDownloads().use { it.count > 0 }
            if (!hasDownloads) getCache(context).keys.toList().forEach { key -> runCatching { getCache(context).removeResource(key) } }
        }
        prefs.edit().putBoolean("download_cache_split_v1", true).apply()
    }

    fun getDownloadManager(context: Context): DownloadManager =
        downloadManager ?: synchronized(this) {
            downloadManager ?: DownloadManager(
                context.applicationContext,
                getDatabaseProvider(context),
                getCache(context),
                ResolvingDataSource.Factory(OkHttpDataSource.Factory(MediaNetwork.client)) { spec ->
                    val host = spec.uri.host
                    val stored = host?.let { context.applicationContext.getSharedPreferences("download_headers", 0)
                        .getString(it, null) }
                    val headers = runCatching { JSONObject(stored ?: "{}").let { json ->
                        json.keys().asSequence().associateWith { json.getString(it) }
                    } }.getOrDefault(emptyMap())
                    if (headers.isEmpty()) spec else spec.withAdditionalHeaders(headers)
                },
                // Several HLS segments at once: a season of short segments otherwise crawls.
                java.util.concurrent.Executors.newFixedThreadPool(if (LowResourceDevice.isLowResource(context)) 3 else 6)
            ).also { dm ->
                dm.maxParallelDownloads = 2
                downloadManager = dm
                dm.addListener(object : DownloadManager.Listener {
                    override fun onDownloadChanged(
                        downloadManager: DownloadManager,
                        download: androidx.media3.exoplayer.offline.Download,
                        finalException: Exception?
                    ) = jobWriter.execute {
                        // Listener runs on the main thread: the SQLite update must not stall the UI.
                        try {
                            val db = com.streamflixreborn.streamflix.database.AppDatabase.getInstance(context.applicationContext)
                            val jobDao = db.downloadJobDao()
                            val job = jobDao.getJobById(download.request.id) ?: return@execute
                            val newStatus = when (download.state) {
                                androidx.media3.exoplayer.offline.Download.STATE_COMPLETED -> "COMPLETED"
                                androidx.media3.exoplayer.offline.Download.STATE_DOWNLOADING -> "DOWNLOADING"
                                androidx.media3.exoplayer.offline.Download.STATE_QUEUED -> "PENDING"
                                androidx.media3.exoplayer.offline.Download.STATE_FAILED -> "FAILED"
                                androidx.media3.exoplayer.offline.Download.STATE_REMOVING -> "REMOVING"
                                else -> job.status
                            }
                            val updated = job.copy(
                                status = newStatus,
                                sizeBytes = download.bytesDownloaded.coerceAtLeast(job.sizeBytes),
                                progress = download.percentDownloaded.toInt().coerceIn(0, 100),
                                error = finalException?.message ?: job.error,
                                updatedAt = System.currentTimeMillis()
                            )
                            jobDao.updateJob(updated)
                        } catch (_: Exception) {}
                    }
                })
            }
        }

    internal fun downloadId(contentId: String, title: String, source: VideoSource): String =
        "$contentId|$title|${source.url}|${source.fileIndex}".hashCode().toString()

    /** The form of a listed source that can be saved: a torrent being played is served from
     *  127.0.0.1 and must be downloaded from its magnet; lives and offline copies cannot be. */
    internal fun downloadableSource(source: VideoSource): VideoSource? = when {
        source.provider == "Local Torrent" -> source.serverId.takeIf { it.startsWith("magnet:", true) }
            ?.let { source.copy(provider = "Torrentio", url = it) }
        source.provider == "Torrentio" -> source.takeIf { it.url.startsWith("magnet:", true) }
        source.provider in setOf("Torrent hors ligne", "Téléchargement", "TVradioZap", "Streamed") -> null
        else -> source.takeIf { val scheme = Uri.parse(it.url).scheme; (scheme == "https" || scheme == "http") &&
            Uri.parse(it.url).host !in setOf("127.0.0.1", "localhost") }
    }

    /** Best source to keep offline: playable ranking, restricted to downloadable sources. */
    internal fun chooseDownloadSource(sources: List<VideoSource>, language: String): VideoSource? =
        choosePlaybackSource(sources.filter { it.reachable }.mapNotNull(::downloadableSource), null, language)

    /** Quality rank for automatic downloads. 4K first, except on small hardware that cannot decode it. */
    internal fun downloadQuality(quality: String, lowResource: Boolean): Int = when {
        quality.contains("2160", true) || quality.contains("4K", true) -> if (lowResource) 1 else 5
        quality.contains("1080", true) -> 4
        quality.contains("720", true) -> 3
        quality.contains("480", true) -> 2
        else -> 0
    }

    /** Expected transfer speed: well-seeded torrents and direct files fast, thin swarms slow. */
    internal fun downloadSpeed(source: VideoSource, packs: Set<String> = emptySet()): Int =
        if (source.provider == "Torrentio") when {
            source.seeders >= 100 -> 5
            source.seeders >= 40 -> 4
            source.seeders >= 15 -> 3
            source.seeders >= 5 -> 2
            source.seeders >= 1 -> 0
            else -> -1
        } + (if (source.url in packs) 2 else 0)
        else if (source.mimeType?.contains("mpegurl", true) == true || source.url.contains(".m3u8", true)) 3 else 4

    /**
     * "Source automatique": best quality first, then the fastest. [packs] are magnets shared by
     * several episodes of a season: one torrent then carries them all.
     */
    internal fun chooseAutoDownloadSource(sources: List<VideoSource>, language: String, lowResource: Boolean,
        packs: Set<String> = emptySet()): VideoSource? =
        sources.filter { it.reachable && it.language == language }.mapNotNull(::downloadableSource)
            .filterNot { it.provider == "Torrentio" && it.seeders == 0 }
            .sortedWith(compareByDescending<VideoSource> { downloadQuality(it.quality, lowResource) }
                .thenByDescending { downloadSpeed(it, packs) }
                .thenByDescending { it.seeders }
                .thenBy { it.latencyMs.takeIf { l -> l >= 0 } ?: Long.MAX_VALUE })
            .firstOrNull()

    /** Magnets that several resolved episodes share (season packs). */
    internal fun seasonPacks(perEpisode: List<List<VideoSource>>): Set<String> =
        perEpisode.flatMap { list -> list.mapNotNull(::downloadableSource).filter { it.provider == "Torrentio" }.map { it.url }.distinct() }
            .groupingBy { it }.eachCount().filterValues { it >= 2 }.keys

    /** Torrents shown as running although the app (or the device) was stopped meanwhile. */
    internal fun interruptedTorrents(jobs: List<com.streamflixreborn.streamflix.database.entities.DownloadJob>) =
        jobs.filter { it.source == "Torrentio" && it.status == "DOWNLOADING" }

    /** At launch: no frozen speed on screen for transfers that are not running yet. */
    fun markInterrupted(context: Context) {
        if (fr.nekotv.torrent.TorrentDownloadService.running) return
        runCatching {
            val dao = com.streamflixreborn.streamflix.database.AppDatabase.getInstance(context.applicationContext).downloadJobDao()
            interruptedTorrents(dao.getAllJobs()).forEach { dao.updateJob(it.copy(status = "PENDING", speed = "")) }
        }
    }

    /** Restarts the downloads interrupted by a closed app or a reboot; they used to stay stuck forever. */
    fun resumePending(context: Context) {
        val app = context.applicationContext
        runCatching {
            val (torrents, videos) = com.streamflixreborn.streamflix.database.AppDatabase.getInstance(app).downloadJobDao().getAllJobs()
                .filter { it.status in setOf("PENDING", "DOWNLOADING", "REMOVING") }.partition { it.source == "Torrentio" }
            if (videos.isNotEmpty()) DownloadService.start(app, OfflineDownloadService::class.java)
            if (torrents.isNotEmpty() && !fr.nekotv.torrent.TorrentDownloadService.running) {
                val intent = android.content.Intent(app, fr.nekotv.torrent.TorrentDownloadService::class.java)
                if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(intent) else app.startService(intent)
            }
        }.onFailure { android.util.Log.w("OfflineDownloads", "Resume failed: ${it.javaClass.simpleName}") }
    }

    fun retry(context: Context, job: com.streamflixreborn.streamflix.database.entities.DownloadJob, download: androidx.media3.exoplayer.offline.Download?) {
        runCatching {
            val dao = com.streamflixreborn.streamflix.database.AppDatabase.getInstance(context.applicationContext).downloadJobDao()
            dao.updateJob(job.copy(status = "PENDING", error = null, attempts = job.attempts + 1, updatedAt = System.currentTimeMillis()))
            if (job.source == "Torrentio") {
                val intent = android.content.Intent(context, fr.nekotv.torrent.TorrentDownloadService::class.java)
                if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
            } else {
                val request = checkNotNull(download?.request) { "Relancez le téléchargement depuis la fiche." }
                DownloadService.sendAddDownload(context.applicationContext, OfflineDownloadService::class.java, request, false)
            }
        }.onFailure { e ->
            runCatching { com.streamflixreborn.streamflix.database.AppDatabase.getInstance(context.applicationContext).downloadJobDao()
                .updateJob(job.copy(status = "FAILED", error = e.message ?: "Relance impossible", updatedAt = System.currentTimeMillis())) }
        }
    }

    fun download(context: Context, listed: VideoSource, title: String, contentId: String, type: String,
        meta: DownloadMeta = DownloadMeta()): Result<Unit> =
        runCatching {
            val source = checkNotNull(downloadableSource(listed)) { "Cette source ne peut pas être enregistrée. Choisissez-en une autre." }
            val canonicalId = downloadId(contentId, title, source)
            if (source.provider == "Torrentio")
                check(Uri.parse(source.url).scheme == "magnet") { "Lien torrent invalide" }
            val host = Uri.parse(source.url).host
            if (host != null) {
                val headers = source.headers.filterKeys { it.lowercase() in setOf("referer", "origin", "user-agent") }
                context.applicationContext.getSharedPreferences("download_headers", 0).edit().apply {
                    if (headers.isEmpty()) remove(host) else putString(host, JSONObject(headers).toString())
                }.apply()
            }

            // 2. Create/Update Download Job in DB
            val db = com.streamflixreborn.streamflix.database.AppDatabase.getInstance(context.applicationContext)
            val jobDao = db.downloadJobDao()

            val existingJob = jobDao.getJobById(canonicalId)
            if (existingJob != null && existingJob.status in setOf("DOWNLOADING", "PENDING", "COMPLETED")) {
                return@runCatching // Already queued or saved
            }

            val job = com.streamflixreborn.streamflix.database.entities.DownloadJob(
                id = canonicalId,
                contentId = contentId,
                type = type,
                title = title,
                quality = source.quality,
                language = source.language,
                subtitles = source.subtitles.joinToString(",") { it.language },
                source = source.provider,
                status = "PENDING",
                progress = 0,
                speed = "0 KB/s",
                error = null,
                attempts = 0,
                localPath = null,
                priority = 0,
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis(),
                magnetUri = source.url.takeIf { source.provider == "Torrentio" },
                fileIndex = source.fileIndex,
                showTitle = meta.showTitle, poster = meta.poster, season = meta.season, episode = meta.episode
            )
            jobDao.insertJob(job)

            if (source.provider == "Torrentio") {
                val intent = android.content.Intent(context, fr.nekotv.torrent.TorrentDownloadService::class.java)
                try {
                    if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
                } catch (e: Exception) {
                    jobDao.updateJob(job.copy(status = "FAILED", error = e.message ?: "Service indisponible"))
                    throw e
                }
                return@runCatching
            }

            // 3. Trigger Media3 Download
            val mimeType = when {
                source.mimeType != null -> source.mimeType
                source.url.endsWith(".m3u8", true) -> "application/vnd.apple.mpegurl"
                source.url.endsWith(".mpd", true) -> "application/dash+xml"
                else -> "video/mp4"
            }
            
            val request = DownloadRequest.Builder(canonicalId, Uri.parse(source.url))
                .setMimeType(mimeType)
                .build()

            DownloadService.sendAddDownload(context.applicationContext, OfflineDownloadService::class.java, request, false)
        }.onFailure { e -> android.util.Log.e("OfflineDownloads", "Download trigger failed", e) }

    fun removeDownload(context: Context, id: String) {
        OfflineExtras.remove(context, id)
        runCatching {
            val db = com.streamflixreborn.streamflix.database.AppDatabase.getInstance(context.applicationContext)
            val dao = db.downloadJobDao()
            val job = dao.getJobById(id)
            if (job?.source == "Torrentio") {
                val root = fr.nekotv.torrent.TorrentStorage.root(context.filesDir)
                if (job.status == "DOWNLOADING") {
                    // The service holds this torrent open: it stops the file, then deletes it.
                    dao.updateJob(job.copy(status = "REMOVING", updatedAt = System.currentTimeMillis()))
                    val intent = android.content.Intent(context, fr.nekotv.torrent.TorrentDownloadService::class.java)
                    if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
                } else {
                    // Finished, queued or failed: nothing has the files open, free the space now.
                    dao.deleteJob(id)
                    fr.nekotv.torrent.TorrentStorage.delete(root, job, dao.getAllJobs())
                }
            } else {
                DownloadService.sendRemoveDownload(context.applicationContext, OfflineDownloadService::class.java, id, false)
                dao.deleteJob(id)
            }
        }.onFailure { e -> android.util.Log.e("OfflineDownloads", "Remove download failed", e) }
    }

    /** Removes every episode of a title (a whole series card). */
    fun removeContent(context: Context, contentId: String) {
        runCatching { com.streamflixreborn.streamflix.database.AppDatabase.getInstance(context.applicationContext).downloadJobDao()
            .getAllJobs().filter { it.contentId == contentId }.forEach { removeDownload(context, it.id) } }
    }

    /**
     * Gives back space nobody owns anymore: Media3 downloads without a job (removal interrupted
     * by a crash or an older version) and torrent files of removed jobs.
     */
    fun reclaimOrphans(context: Context) {
        runCatching {
            val dao = com.streamflixreborn.streamflix.database.AppDatabase.getInstance(context.applicationContext).downloadJobDao()
            val jobs = dao.getAllJobs()
            val ids = jobs.map { it.id }.toSet()
            getAllDownloads(context).filter { it.request.id !in ids }.forEach { orphan ->
                DownloadService.sendRemoveDownload(context.applicationContext, OfflineDownloadService::class.java, orphan.request.id, false)
            }
            // While the torrent service runs it sweeps by itself, with its torrents closed.
            if (jobs.none { it.source == "Torrentio" && it.status in setOf("DOWNLOADING", "REMOVING") })
                fr.nekotv.torrent.TorrentStorage.sweep(fr.nekotv.torrent.TorrentStorage.root(context.filesDir), jobs.filter { it.source == "Torrentio" })
        }.onFailure { android.util.Log.w("OfflineDownloads", "Orphan clean-up failed", it) }
    }

    /** Bytes held by downloads (Media3 store + torrent folder). */
    fun usedBytes(context: Context): Long =
        fr.nekotv.torrent.TorrentStorage.sizeOf(fr.nekotv.torrent.TorrentStorage.root(context.filesDir)) +
            runCatching { getCache(context).cacheSpace }.getOrDefault(0L)

    fun stateFor(context: Context, source: VideoSource): String? {
        val uriStr = source.url
        return getAllDownloads(context)
            .firstOrNull { it.request.uri.toString() == uriStr || it.request.id == uriStr.hashCode().toString() }
            ?.let { download ->
                when (download.state) {
                    androidx.media3.exoplayer.offline.Download.STATE_COMPLETED -> "Terminé"
                    androidx.media3.exoplayer.offline.Download.STATE_DOWNLOADING -> "${download.percentDownloaded.toInt().coerceIn(0, 99)} %"
                    androidx.media3.exoplayer.offline.Download.STATE_QUEUED -> "En file"
                    androidx.media3.exoplayer.offline.Download.STATE_FAILED -> "Échec"
                    else -> null
                }
            }
    }

    /** Per episode of a title: "✓" saved, "42 %" running, "…" queued. Keys are "season|number". */
    fun episodeStates(context: Context, contentId: String): Map<String, String> = runCatching {
        com.streamflixreborn.streamflix.database.AppDatabase.getInstance(context.applicationContext).downloadJobDao().getAllJobs()
            .filter { it.contentId == contentId }.mapNotNull { job ->
                val (season, number) = fr.nekotv.downloads.DownloadGroups.episodeOf(job) ?: return@mapNotNull null
                val label = when (job.status) {
                    "COMPLETED" -> "✓"
                    "DOWNLOADING" -> "${job.progress.coerceIn(0, 99)} %"
                    "PENDING" -> "…"
                    else -> return@mapNotNull null
                }
                "$season|$number" to label
            }.toMap()
    }.getOrDefault(emptyMap())

    fun contentDownloadState(context: Context, contentId: String): String? {
        return try {
            val db = com.streamflixreborn.streamflix.database.AppDatabase.getInstance(context.applicationContext)
            val jobs = db.downloadJobDao().getAllJobs().filter { it.contentId == contentId }
            if (jobs.isEmpty()) return null
            val allDl = getAllDownloads(context)
            if (jobs.any { it.status == "COMPLETED" }) return "Terminé"
            val active = allDl.firstOrNull { dl -> jobs.any { it.id == dl.request.id } }
            when (active?.state) {
                androidx.media3.exoplayer.offline.Download.STATE_COMPLETED -> "Terminé"
                androidx.media3.exoplayer.offline.Download.STATE_DOWNLOADING -> "${active.percentDownloaded.toInt().coerceIn(0, 99)} %"
                androidx.media3.exoplayer.offline.Download.STATE_QUEUED -> "En file"
                androidx.media3.exoplayer.offline.Download.STATE_FAILED -> "Échec"
                else -> if (jobs.any { it.status == "COMPLETED" }) "Terminé" else null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun getAllDownloads(context: Context): List<androidx.media3.exoplayer.offline.Download> {
        val downloads = mutableListOf<androidx.media3.exoplayer.offline.Download>()
        val cursor = getDownloadManager(context).downloadIndex.getDownloads()
        try { while (cursor.moveToNext()) downloads.add(cursor.download) } finally { cursor.close() }
        return downloads
    }

    fun setListener(context: Context, listener: DownloadManager.Listener) {
        getDownloadManager(context).addListener(listener)
    }

    fun removeListener(context: Context, listener: DownloadManager.Listener) {
        downloadManager?.removeListener(listener)
    }
}

@UnstableApi
internal class OfflineDownloadService : DownloadService(
    DOWNLOAD_NOTIFICATION_ID,
    1000L,
    DOWNLOAD_CHANNEL_ID,
    R.string.download_notification_title,
    R.string.download_notification_description
) {
    override fun getDownloadManager(): DownloadManager = OfflineDownloads.getDownloadManager(this)

    override fun getScheduler(): androidx.media3.exoplayer.scheduler.Scheduler? = null

    /** Android 15+ daily limit for background transfers: stop cleanly, resume at the next launch. */
    override fun onTimeout(startId: Int, fgsType: Int) { stopSelf() }

    override fun getForegroundNotification(
        downloads: MutableList<androidx.media3.exoplayer.offline.Download>,
        notMetRequirements: Int
    ): Notification {
        return NotificationCompat.Builder(this, DOWNLOAD_CHANNEL_ID)
            .setContentTitle("Téléchargements en cours (${downloads.size})")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .build()
    }
}

/** What the Téléchargements card shows: the film or series, its poster, and the episode. */
internal data class DownloadMeta(val showTitle: String = "", val poster: String = "", val season: Int = 0, val episode: Int = 0)
