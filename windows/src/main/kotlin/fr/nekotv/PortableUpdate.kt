package fr.nekotv

import android.desktop.DesktopRuntime
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

/**
 * Mise à jour de la version portable, dans son propre dossier. Tant que TvSama tourne, son exe,
 * son Java et libVLC sont verrouillés : le zip est décompressé dans .mise-a-jour/, puis le Java de
 * la nouvelle version (dans ce dossier) attend la fermeture de TvSama, remplace l'application et
 * la relance. Les données (data/) ne sont jamais touchées.
 */
internal object PortableUpdate {
    const val STAGING = ".mise-a-jour"
    const val PREVIOUS = ".ancienne-version"
    /** Dossiers de l'application, remplacés en entier ; les fichiers à la racine sont recopiés. */
    private val FOLDERS = listOf("app", "runtime", "vlc", "licenses")

    /** Entrée du zip sous TvSama/, sans remontée de dossier ni chemin absolu ; sinon null. */
    fun safeEntry(name: String): String? = name.replace('\\', '/').takeIf { n ->
        n.startsWith("TvSama/") && n.split('/').none { it == ".." } && ':' !in n
    }

    /** Décompresse [zip] dans .mise-a-jour/ et, si [launch], lance la nouvelle version qui se mettra en place. */
    fun start(zip: File, dir: File, launch: Boolean = true): File {
        val staging = File(dir, STAGING).apply { deleteRecursively(); mkdirs() }
        ZipFile(zip).use { archive ->
            archive.entries().asSequence().forEach { entry ->
                val name = safeEntry(entry.name) ?: error("Version portable invalide")
                val target = File(staging, name)
                if (entry.isDirectory) target.mkdirs()
                else { target.parentFile.mkdirs(); archive.getInputStream(entry).use { input -> target.outputStream().use { input.copyTo(it) } } }
            }
        }
        val image = File(staging, "TvSama")
        File(image, UpdatePackage.PACKAGE_HASH).writeText(sha256(zip))
        if (launch) {
            ProcessBuilder(File(image, "runtime/bin/javaw.exe").path, "-cp", File(image, "app").path + File.separator + "*",
                PortableUpdate::class.java.name, ProcessHandle.current().pid().toString(), image.path, dir.path)
                .directory(staging).start()
            DesktopRuntime.post { DesktopRuntime.exitApplication?.invoke() }
        }
        return image
    }

    /**
     * Remplace l'application de [dir] par celle de [image]. Les anciens dossiers sont d'abord mis
     * de côté (renommés), et remis en place si la copie échoue : le dossier reste toujours lançable.
     */
    fun apply(image: File, dir: File) {
        val previous = File(dir, PREVIOUS).apply { deleteRecursively(); mkdirs() }
        val moved = mutableListOf<String>()
        try {
            for (name in FOLDERS) {
                val current = File(dir, name)
                if (!File(image, name).isDirectory || !current.exists()) continue
                check(current.renameTo(File(previous, name))) { "$name verrouillé" }
                moved += name
            }
            for (name in FOLDERS) File(image, name).takeIf { it.isDirectory }?.copyRecursively(File(dir, name), overwrite = true)
            image.listFiles().orEmpty().filter { it.isFile }.forEach { it.copyTo(File(dir, it.name), overwrite = true) }
        } catch (e: Exception) {
            for (name in moved.reversed()) { File(dir, name).deleteRecursively(); File(previous, name).renameTo(File(dir, name)) }
            throw e
        }
        previous.deleteRecursively()
    }

    /** Au lancement : restes d'une mise à jour terminée (leur Java ne tourne plus). */
    fun cleanUp(dir: File) {
        Thread({
            repeat(10) {
                listOf(STAGING, PREVIOUS).forEach { File(dir, it).deleteRecursively() }
                if (listOf(STAGING, PREVIOUS).none { File(dir, it).exists() }) return@Thread
                Thread.sleep(3000)
            }
        }, "tvsama-mise-a-jour").apply { isDaemon = true }.start()
    }

    private fun sha256(file: File): String = MessageDigest.getInstance("SHA-256").let { digest ->
        file.inputStream().use { input -> val buffer = ByteArray(1 shl 16); while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) } }
        digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Lancée par le Java de la nouvelle version : attend la fermeture de TvSama, remplace, relance. */
    @JvmStatic fun main(args: Array<String>) {
        val (pid, image, dir) = Triple(args[0].toLong(), File(args[1]), File(args[2]))
        val log = File(dir, "data/logs/update.log").apply { parentFile.mkdirs() }
        ProcessHandle.of(pid).ifPresent { runCatching { it.onExit().get(120, TimeUnit.SECONDS) } }
        // Windows libère les DLL d'un processus fermé avec un léger retard : quelques essais.
        var error: Exception? = null
        for (attempt in 1..20) {
            error = runCatching { apply(image, dir) }.exceptionOrNull() as Exception?
            if (error == null) break
            Thread.sleep(500)
        }
        log.appendText("${java.time.LocalDateTime.now()} mise à jour ${if (error == null) "appliquée" else "échouée : $error"}\n")
        ProcessBuilder(File(dir, "TvSama.exe").path).directory(dir).start()
    }
}
