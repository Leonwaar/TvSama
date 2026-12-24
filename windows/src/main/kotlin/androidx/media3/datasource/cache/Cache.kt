package androidx.media3.datasource.cache

import java.io.File

interface CacheEvictor { val maxBytes: Long }
class NoOpCacheEvictor : CacheEvictor { override val maxBytes = Long.MAX_VALUE }
class LeastRecentlyUsedCacheEvictor(override val maxBytes: Long) : CacheEvictor

interface Cache {
    val keys: Set<String>
    val cacheSpace: Long
    fun removeResource(key: String)
    fun release()
}

/**
 * Stockage des médias : un dossier par ressource (clé = identifiant du téléchargement ou
 * adresse en cache). Les téléchargements y écrivent leurs fichiers ; une limite LRU s'applique
 * au cache de lecture.
 */
class SimpleCache(val directory: File, private val evictor: CacheEvictor, provider: androidx.media3.database.DatabaseProvider?) : Cache {
    init { directory.mkdirs() }

    private fun folderOf(key: String) = File(directory, key.hashCode().toUInt().toString(16) + "-" + key.filter { it.isLetterOrDigit() }.take(40))

    /** Dossier de la ressource [key] (créé à la demande). */
    fun resourceDir(key: String): File = folderOf(key).apply { mkdirs(); File(this, ".key").takeIf { !it.exists() }?.writeText(key) }
    fun existingResourceDir(key: String): File? = folderOf(key).takeIf { it.isDirectory }

    override val keys: Set<String>
        get() = directory.listFiles().orEmpty().filter { it.isDirectory }
            .mapNotNull { runCatching { File(it, ".key").readText() }.getOrNull() }.toSet()

    override val cacheSpace: Long get() = directory.walkBottomUp().filter { it.isFile }.sumOf { it.length() }

    override fun removeResource(key: String) { folderOf(key).deleteRecursively() }

    /** Applique la limite (cache de lecture) en retirant les ressources les plus anciennes. */
    fun trim() {
        if (evictor.maxBytes == Long.MAX_VALUE) return
        var total = cacheSpace
        if (total <= evictor.maxBytes) return
        directory.listFiles().orEmpty().filter { it.isDirectory }.sortedBy { it.lastModified() }.forEach { folder ->
            if (total <= evictor.maxBytes) return
            val size = folder.walkBottomUp().filter { it.isFile }.sumOf { it.length() }
            folder.deleteRecursively(); total -= size
        }
    }

    override fun release() {}
}
