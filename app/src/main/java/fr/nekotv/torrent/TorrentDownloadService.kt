package fr.nekotv.torrent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import com.streamflixreborn.streamflix.database.AppDatabase
import com.streamflixreborn.streamflix.database.entities.DownloadJob
import fr.nekotv.LowResourceDevice
import fr.nekotv.OfflineDownloads
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Torrent downloads, one torrent at a time (projectors do not run parallel P2P sessions), but:
 * the libtorrent session stays up for the whole queue (no new DHT bootstrap per episode), and
 * every queued episode of the same season pack is fetched in that one torrent.
 */
class TorrentDownloadService : Service() {
    private class PausedForPlayback : Exception()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var worker: Job? = null
    private var session: TorrentSession? = null
    private val dao by lazy { AppDatabase.getInstance(this).downloadJobDao() }
    private val root by lazy { TorrentStorage.root(filesDir) }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notifications = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26)
            notifications.createNotificationChannel(NotificationChannel("torrent_downloads", "Téléchargements torrent", NotificationManager.IMPORTANCE_LOW))
        startForeground(42, notification("Téléchargements torrent", 0))
        if (worker?.isActive != true) worker = scope.launch {
            running = true
            try { processQueue() } finally { running = false; session?.stopSession(); session = null; stopSelf() }
        }
        return START_STICKY
    }

    /** Android 15+ limits background transfers to a few hours a day: stop cleanly, resume at the next launch. */
    override fun onTimeout(startId: Int, fgsType: Int) { stopSelf() }

    private fun online(): Boolean = runCatching {
        val connectivity = getSystemService(android.net.ConnectivityManager::class.java)
        connectivity.getNetworkCapabilities(connectivity.activeNetwork)
            ?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }.getOrDefault(true)

    /** Waits for the network to come back; false when it stays away (the queue resumes at the next launch). */
    private suspend fun awaitNetwork(): Boolean {
        repeat(60) { if (online()) return true; delay(10_000) }
        return online()
    }

    companion object {
        /** True while the queue is being processed in this process. */
        @Volatile var running = false
            private set
    }

    private fun notification(title: String, progress: Int): Notification =
        NotificationCompat.Builder(this, "torrent_downloads")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title).setContentText(if (progress > 0) "$progress %" else "Recherche des pairs…")
            .setOngoing(true).build()

    private fun torrentJobs() = dao.getAllJobs().filter { it.source == "Torrentio" }

    private fun removePending() {
        val jobs = torrentJobs()
        jobs.filter { it.status == "REMOVING" }.forEach { job ->
            TorrentStorage.delete(root, job, jobs.filter { it.status != "REMOVING" })
            dao.deleteJob(job.id)
        }
    }

    private suspend fun processQueue() {
        removePending()
        TorrentStorage.sweep(root, torrentJobs())
        while (scope.isActive) {
            removePending()
            val first = torrentJobs().sortedBy { it.createdAt }.firstOrNull { it.status in setOf("PENDING", "DOWNLOADING") } ?: break
            val magnet = first.magnetUri
            if (!awaitNetwork()) break
            if (TorrentSession.watching.value > 0) {
                session?.stopSession(); session = null
                torrentJobs().filter { it.status == "DOWNLOADING" }.forEach { dao.updateJob(it.copy(speed = "en pause pendant la lecture")) }
                android.util.Log.i("TvSamaTorrent", "Téléchargements en pause pendant la lecture")
                TorrentSession.watching.first { it == 0 }
                android.util.Log.i("TvSamaTorrent", "Téléchargements repris")
            }
            try { coroutineScope {
                val watcher = launch { TorrentSession.watching.first { it > 0 }; throw PausedForPlayback() }
                downloadPack(magnet)
                watcher.cancel()
            } }
            catch (_: PausedForPlayback) { continue }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                // Network lost, not a bad torrent: keep it queued instead of failing the season.
                if (!online()) {
                    OfflineDownloads.interruptedTorrents(torrentJobs()).forEach { dao.updateJob(it.copy(status = "PENDING", speed = "")) }
                    continue
                }
                torrentJobs().filter { it.magnetUri == magnet && it.status in setOf("PENDING", "DOWNLOADING") }.forEach { current ->
                    dao.updateJob(current.copy(status = "FAILED", error = e.message ?: "Torrent indisponible", updatedAt = System.currentTimeMillis()))
                }
            } finally {
                session?.dropTorrent()
            }
        }
        removePending()
    }

    private suspend fun downloadPack(magnet: String?) {
        checkNotNull(magnet) { "Lien torrent absent" }
        val torrent = session ?: TorrentSession(this, LowResourceDevice.torrentPeerLimit(this), root, background = true).also {
            session = it; it.startSession()
        }
        fun group() = torrentJobs().filter { it.magnetUri == magnet && it.status in setOf("PENDING", "DOWNLOADING") }
        val firstJob = group().firstOrNull() ?: return
        checkNotNull(torrent.addTorrent(magnet, firstJob.fileIndex, requireFirstPiece = false)) { "Torrent indisponible" }
        val base = root.canonicalFile
        var lastBytes = -1L
        var idleSince = SystemClock.elapsedRealtime()
        while (scope.isActive) {
            val jobs = group()
            if (jobs.isEmpty()) return
            val files = torrent.availableFiles.value
            // Map each job to its file; Torrentio gives the episode's index inside season packs.
            val videoExt = Regex("(?i)\\.(mkv|mp4|m4v|avi|webm|mov|ts)$")
            val targets = jobs.associateWith { job ->
                val index = if (job.fileIndex >= 0 && files.any { it.index == job.fileIndex }) job.fileIndex
                    else files.filter { videoExt.containsMatchIn(it.path) }.maxByOrNull { it.size }?.index
                index?.let { i -> files.first { it.index == i } }
            }
            targets.filterValues { it == null }.keys.forEach { job ->
                dao.updateJob(job.copy(status = "FAILED", error = "Fichier vidéo absent du torrent", updatedAt = System.currentTimeMillis()))
            }
            val wanted = targets.filterValues { it != null }.mapValues { it.value!! }
            if (wanted.isEmpty()) return
            torrent.downloadOnly(wanted.values.map { it.index })
            var groupBytes = 0L
            val speed = torrent.downloadRate()
            for ((job, file) in wanted) {
                val target = File(base, file.path).canonicalFile
                check(target.path.startsWith(base.path + File.separator)) { "Chemin torrent invalide" }
                val (bytes, total) = torrent.fileProgress(file.index) ?: (0L to file.size)
                groupBytes += bytes
                val current = dao.getJobById(job.id) ?: continue
                if (current.status == "REMOVING") continue
                if (bytes >= total && total > 0 && target.isFile) {
                    dao.updateJob(current.copy(status = "COMPLETED", progress = 100, localPath = target.absolutePath,
                        sizeBytes = total, speed = "", error = null, updatedAt = System.currentTimeMillis()))
                    continue
                }
                val percent = if (total > 0) ((bytes * 100) / total).toInt().coerceIn(0, 99) else 0
                dao.updateJob(current.copy(status = "DOWNLOADING", progress = percent, localPath = target.absolutePath,
                    sizeBytes = total, speed = if (lastBytes < 0) "Recherche des pairs…" else formatSpeed(speed),
                    error = null, updatedAt = System.currentTimeMillis()))
            }
            if (groupBytes > lastBytes) { lastBytes = groupBytes; idleSince = SystemClock.elapsedRealtime() }
            if (SystemClock.elapsedRealtime() - idleSince > 10 * 60_000L) error("Aucun pair n’envoie le fichier")
            val head = wanted.keys.first()
            getSystemService(NotificationManager::class.java).notify(42,
                notification(if (wanted.size > 1) "${head.showTitle.ifBlank { head.title }} · ${wanted.size} épisodes" else head.title,
                    dao.getJobById(head.id)?.progress ?: 0))
            // A removal asked meanwhile: stop fetching that file at once and give its space back.
            val removing = torrentJobs().filter { it.magnetUri == magnet && it.status == "REMOVING" }
            if (removing.isNotEmpty()) {
                val removedIds = removing.map { it.id }.toSet()
                if (group().isEmpty()) torrent.dropTorrent()
                else torrent.downloadOnly(wanted.filterKeys { it.id !in removedIds }.values.map { it.index })
                removePending()
                if (torrent.availableFiles.value.isEmpty()) return
            }
            delay(2_000)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        worker?.cancel()
        session?.stopSession()
        scope.cancel()
        super.onDestroy()
    }
}

internal fun formatSpeed(bytesPerSecond: Long): String = when {
    bytesPerSecond >= 1_000_000 -> String.format(java.util.Locale.FRANCE, "%.1f Mo/s", bytesPerSecond / 1_000_000.0)
    bytesPerSecond >= 1_000 -> "${bytesPerSecond / 1_000} ko/s"
    else -> "En attente de pairs"
}
