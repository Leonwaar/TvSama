package fr.nekotv

import android.content.Context
import android.content.SharedPreferences
import android.desktop.DesktopRuntime
import android.desktop.Paths
import java.io.File

/**
 * Paquet de mise à jour de Windows : l'installateur TvSama-<version>-windows-setup.exe joint à la
 * même release GitHub que l'APK. Il remplace l'application en place (même AppId) puis la relance.
 */
internal object UpdatePackage {
    /** Version portable (un seul .exe) : le fichier lancé, remplacé sur place par sa mise à jour. */
    internal val portableExe: File? get() = System.getProperty("tvsama.portable")?.let(::File)?.takeIf { it.isFile }

    val NAME get() = if (portableExe != null) "application" else "installateur"
    const val FILE_NAME = "TvSama-update.exe"
    val READY get() = if (portableExe != null) "Nouvelle version prête. TvSama va se relancer."
        else "Installateur prêt. TvSama se fermera pendant l’installation puis se relancera."

    /** L'installateur, ou l'exe portable pour la version portable : chacune se met à jour avec son paquet. */
    fun isAsset(name: String) = isAsset(name, portableExe != null)
    internal fun isAsset(name: String, portable: Boolean) = name.endsWith(".exe", true) && name.contains("windows", true) &&
        name.contains(if (portable) "portable" else "setup", true)

    /**
     * Une autre compilation que celle qui a téléchargé la mise à jour tourne : l'installateur a été
     * appliqué. Son empreinte vaut alors celle du paquet installé, comme l'APK sur Android.
     */
    fun installedFingerprint(context: Context, sha256: (File) -> String): String? {
        packageFingerprint()?.let { return it }
        val prefs = context.getSharedPreferences("tvsama_updates", Context.MODE_PRIVATE)
        val downloadedBy = prefs.getLong("pending_built_at", 0L)
        return prefs.getString("pending_hash", null)?.takeIf { downloadedBy != 0L && downloadedBy != BuildConfig.BUILT_AT_MILLIS }
    }

    /**
     * Empreinte du paquet qui a installé (ou décompressé) cette copie : l'installateur et l'exe
     * portable l'écrivent dans package.sha256, à côté de TvSama.exe. Comme l'APK sur Android, elle
     * vaut celle du fichier de la release quand c'est la même version.
     */
    internal fun packageFingerprint(appDir: File? = DesktopRuntime.executable?.parentFile): String? =
        appDir?.resolve(PACKAGE_HASH)?.takeIf { it.isFile }
            ?.let { runCatching { it.readText().trim().lowercase() }.getOrNull() }
            ?.takeIf { it.matches(Regex("[0-9a-f]{64}")) }?.let { "sha256:$it" }

    const val PACKAGE_HASH = "package.sha256"

    fun markPending(editor: SharedPreferences.Editor): SharedPreferences.Editor =
        editor.putLong("pending_built_at", BuildConfig.BUILT_AT_MILLIS)

    fun verify(context: Context, file: File) {
        // Exécutable Windows (en-tête MZ puis signature PE) et installateur Inno Setup.
        val bytes = file.inputStream().use { input -> input.readNBytes(1 shl 20) }
        check(bytes.size > 0x40 && bytes[0] == 'M'.code.toByte() && bytes[1] == 'Z'.code.toByte()) { "Installateur invalide" }
        val pe = java.nio.ByteBuffer.wrap(bytes, 0x3C, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).int
        check(pe in 0 until bytes.size - 4 && String(bytes, pe, 4, Charsets.ISO_8859_1) == "PE\u0000\u0000") { "Installateur invalide" }
        check(String(bytes, Charsets.ISO_8859_1).contains("Inno Setup")) { "Installateur invalide" }
    }

    fun install(context: Context, file: File) {
        check(Paths.isWindows()) { "L’installateur ne s’ouvre que sous Windows" }
        portableExe?.let { exe -> replacePortable(file, exe); return }
        // Inno Setup attend la fermeture de TvSama (CloseApplications), installe sans questions et
        // relance l'application (entrée [Run] sans skipifsilent).
        ProcessBuilder(file.absolutePath, "/VERYSILENT", "/SUPPRESSMSGBOXES", "/NORESTART", "/CLOSEAPPLICATIONS",
            "/LOG=${File(Paths.dir("logs"), "update.log").absolutePath}").start()
        DesktopRuntime.post { DesktopRuntime.exitApplication?.invoke() }
    }

    /**
     * L'exe portable ne tourne plus (il a lancé l'application puis s'est fermé) : on le remplace par
     * la nouvelle version, au même endroit et sous le même nom, puis on la lance. Elle se décompresse
     * à côté de l'ancienne, qu'elle supprime ensuite.
     */
    internal fun replacePortable(file: File, exe: File, launch: Boolean = true) {
        val next = File(exe.parentFile, exe.name + ".nouveau")
        try {
            file.copyTo(next, overwrite = true)
            java.nio.file.Files.move(next.toPath(), exe.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        } catch (e: Exception) {
            next.delete()
            throw IllegalStateException("Impossible de remplacer ${exe.name} (dossier protégé ?) : téléchargez la nouvelle version portable.", e)
        }
        if (!launch) return
        ProcessBuilder(exe.absolutePath).directory(exe.parentFile).start()
        DesktopRuntime.post { DesktopRuntime.exitApplication?.invoke() }
    }
}
