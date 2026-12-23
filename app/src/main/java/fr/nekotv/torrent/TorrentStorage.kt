package fr.nekotv.torrent

import com.streamflixreborn.streamflix.database.entities.DownloadJob
import java.io.File

/** Where torrent downloads live and how removing one gives the space back. */
internal object TorrentStorage {
    fun root(filesDir: File) = File(filesDir, "torrent_downloads")

    /** Lower-case info-hash of a magnet ("xt=urn:btih:…"), or null. */
    fun infoHash(magnet: String?): String? =
        magnet?.let { Regex("(?i)xt=urn:btih:([0-9a-z]+)").find(it)?.groupValues?.get(1)?.lowercase() }

    /** First folder (or file) under [root] that [path] lives in. */
    private fun topEntry(root: File, path: String): File? {
        val rel = runCatching { File(path).canonicalFile.relativeTo(root.canonicalFile).path }.getOrNull() ?: return null
        if (rel.isBlank() || rel.startsWith("..")) return null
        return File(root, rel.substringBefore(File.separatorChar))
    }

    /**
     * Deletes what [job] holds on disk. Shared torrent data (season pack folder, libtorrent's
     * ".<hash>.parts" files) goes too when no other job [remaining] uses the same torrent.
     */
    fun delete(root: File, job: DownloadJob, remaining: List<DownloadJob>) {
        File(root, job.id).takeIf { it.exists() }?.deleteRecursively() // layout of older versions
        job.localPath?.let { File(it).delete() }
        val hash = infoHash(job.magnetUri)
        val shared = remaining.any { it.id != job.id && infoHash(it.magnetUri) == hash }
        if (!shared) {
            job.localPath?.let { topEntry(root, it) }?.deleteRecursively()
            if (hash != null) root.listFiles()?.filter { it.name.lowercase().contains(hash) }?.forEach { it.deleteRecursively() }
        }
        pruneEmpty(root)
    }

    /** Removes everything no job refers to anymore (interrupted removals, older layouts). */
    fun sweep(root: File, jobs: List<DownloadJob>) {
        val entries = root.listFiles() ?: return
        val keptTops = jobs.mapNotNull { job -> job.localPath?.let { topEntry(root, it)?.name } }.toSet()
        val keptIds = jobs.map { it.id }.toSet()
        val hashes = jobs.mapNotNull { infoHash(it.magnetUri) }
        // A torrent still fetching its metadata has no localPath yet: keep everything while one is queued.
        val pendingWithoutPath = jobs.any { it.localPath == null && it.status != "REMOVING" }
        for (entry in entries) {
            val name = entry.name
            val keep = name in keptTops || name in keptIds || hashes.any { name.lowercase().contains(it) } || pendingWithoutPath
            if (!keep) entry.deleteRecursively()
        }
        pruneEmpty(root)
    }

    /** Bytes really on disk: torrent files are sparse (a season pack's other episodes have a
     *  nominal size but no blocks), so the allocated blocks count, not the length. */
    fun sizeOf(file: File): Long = if (file.isFile) allocated(file) else file.listFiles()?.sumOf(::sizeOf) ?: 0L

    private fun allocated(file: File): Long =
        runCatching { android.system.Os.stat(file.path).st_blocks * 512L }.getOrNull()?.takeIf { it >= 0 } ?: file.length()

    private fun pruneEmpty(dir: File) {
        dir.listFiles()?.filter { it.isDirectory }?.forEach { child -> pruneEmpty(child); if (child.listFiles()?.isEmpty() == true) child.delete() }
    }
}
