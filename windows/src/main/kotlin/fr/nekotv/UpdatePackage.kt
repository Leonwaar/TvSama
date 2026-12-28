package fr.nekotv

import android.content.Context
import android.content.SharedPreferences
import android.desktop.DesktopRuntime
import android.desktop.Paths
import java.io.File

/**
 * Paquet de mise à jour du PC, joint à la même release GitHub que l'APK :
 * - Windows : l'installateur TvSama-<version>-windows-setup.exe, qui remplace l'application en
 *   place (même AppId) puis la relance, ou le zip portable TvSama-<version>-windows-portable.zip,
 *   recopié dans le dossier de la version portable (ses données, dans data/, restent) ;
 * - Linux : l'AppImage TvSama-<version>-linux-x86_64.AppImage, remplacée sur place.
 */
internal object UpdatePackage {
    /** Version portable : le dossier de TvSama.exe (marqué par portable.txt). */
    internal val portableDir: File? get() = Paths.portableDir()

    /** AppImage lancée (le runtime AppImage donne son chemin dans APPIMAGE) ; null hors AppImage. */
    internal val appImage: File? get() = if (Paths.isWindows()) null
        else (System.getProperty("tvsama.appimage") ?: System.getenv("APPIMAGE"))?.let(::File)?.takeIf { it.isFile }

    /** Mise à jour sans installateur : dossier portable ou AppImage. */
    private val inPlace: Boolean get() = portableDir != null || appImage != null

    val NAME get() = if (inPlace) "application" else "installateur"
    val FILE_NAME get() = when {
        !Paths.isWindows() -> "TvSama-update.AppImage"
        portableDir != null -> "TvSama-update.zip"
        else -> "TvSama-update.exe"
    }
    val READY get() = if (inPlace) "Nouvelle version prête. TvSama va se relancer."
        else "Installateur prêt. TvSama se fermera pendant l’installation puis se relancera."

    /** L'installateur, le zip portable ou l'AppImage : chaque version se met à jour avec son paquet. */
    fun isAsset(name: String) = if (Paths.isWindows()) isAsset(name, portableDir != null)
        else appImage != null && isLinuxAsset(name)
    internal fun isAsset(name: String, portable: Boolean) =
        if (portable) name.endsWith("-windows-portable.zip", true) && name.startsWith("TvSama", true)
        else name.endsWith(".exe", true) && name.contains("windows", true) && name.contains("setup", true)
    internal fun isLinuxAsset(name: String) = name.endsWith(".AppImage") && name.contains("linux", true) && name.contains("x86_64")

    /**
     * Une autre compilation que celle qui a téléchargé la mise à jour tourne : l'installateur a été
     * appliqué. Son empreinte vaut alors celle du paquet installé, comme l'APK sur Android.
     */
    fun installedFingerprint(context: Context, sha256: (File) -> String): String? {
        packageFingerprint()?.let { return it }
        // AppImage : le fichier lancé est celui de la release, son empreinte est la sienne.
        appImage?.let { return runCatching { sha256(it) }.getOrNull() }
        val prefs = context.getSharedPreferences("tvsama_updates", Context.MODE_PRIVATE)
        val downloadedBy = prefs.getLong("pending_built_at", 0L)
        return prefs.getString("pending_hash", null)?.takeIf { downloadedBy != 0L && downloadedBy != BuildConfig.BUILT_AT_MILLIS }
    }

    /**
     * Empreinte du paquet qui a installé cette copie : l'installateur et la mise à jour de la
     * version portable l'écrivent dans package.sha256, à côté de TvSama.exe. Comme l'APK sur Android, elle
     * vaut celle du fichier de la release quand c'est la même version.
     */
    internal fun packageFingerprint(appDir: File? = DesktopRuntime.executable?.parentFile): String? =
        appDir?.resolve(PACKAGE_HASH)?.takeIf { it.isFile }
            ?.let { runCatching { it.readText().trim().lowercase() }.getOrNull() }
            ?.takeIf { it.matches(Regex("[0-9a-f]{64}")) }?.let { "sha256:$it" }

    const val PACKAGE_HASH = "package.sha256"

    fun markPending(editor: SharedPreferences.Editor): SharedPreferences.Editor =
        editor.putLong("pending_built_at", BuildConfig.BUILT_AT_MILLIS)

    fun verify(context: Context, file: File) = when {
        !Paths.isWindows() -> verifyAppImage(file)
        portableDir != null -> verifyPortableZip(file)
        else -> verifyInstaller(file)
    }

    /** Zip de la version portable : un dossier TvSama/ avec TvSama.exe, sa marque et l'application. */
    internal fun verifyPortableZip(file: File) {
        val names = runCatching { java.util.zip.ZipFile(file).use { zip -> zip.entries().asSequence().map { it.name }.toSet() } }
            .getOrElse { throw IllegalStateException("Version portable invalide") }
        check(names.all { PortableUpdate.safeEntry(it) != null }) { "Version portable invalide" }
        check(listOf("TvSama/TvSama.exe", "TvSama/${Paths.PORTABLE_MARK}", "TvSama/app/TvSama.cfg").all { it in names }) { "Version portable invalide" }
    }

    internal fun verifyInstaller(file: File) {
        // Exécutable Windows (en-tête MZ puis signature PE) et installateur Inno Setup.
        val bytes = file.inputStream().use { input -> input.readNBytes(1 shl 20) }
        check(bytes.size > 0x40 && bytes[0] == 'M'.code.toByte() && bytes[1] == 'Z'.code.toByte()) { "Installateur invalide" }
        val pe = java.nio.ByteBuffer.wrap(bytes, 0x3C, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).int
        check(pe in 0 until bytes.size - 4 && String(bytes, pe, 4, Charsets.ISO_8859_1) == "PE\u0000\u0000") { "Installateur invalide" }
        check(String(bytes, Charsets.ISO_8859_1).contains("Inno Setup")) { "Installateur invalide" }
    }

    /** AppImage de type 2 : exécutable ELF 64 bits, marque « AI » 2 à l'octet 8. */
    internal fun verifyAppImage(file: File) {
        val head = file.inputStream().use { it.readNBytes(16) }
        check(head.size == 16 && head[0] == 0x7F.toByte() && String(head, 1, 3, Charsets.ISO_8859_1) == "ELF" && head[4] == 2.toByte() &&
            head[8] == 'A'.code.toByte() && head[9] == 'I'.code.toByte() && head[10] == 2.toByte()) { "AppImage invalide" }
    }

    fun install(context: Context, file: File) {
        appImage?.let { image -> replacePortable(file, image); file.delete(); return }
        check(Paths.isWindows()) { "L’installateur ne s’ouvre que sous Windows" }
        portableDir?.let { dir -> android.util.Log.i("TvSama", "Mise à jour : version portable préparée, TvSama se ferme"); PortableUpdate.start(file, dir); return }
        // Inno Setup attend la fermeture de TvSama (CloseApplications), installe sans questions et
        // relance l'application (entrée [Run] sans skipifsilent).
        android.util.Log.i("TvSama", "Mise à jour : installateur lancé, TvSama se ferme")
        ProcessBuilder(file.absolutePath, "/VERYSILENT", "/SUPPRESSMSGBOXES", "/NORESTART", "/CLOSEAPPLICATIONS",
            "/LOG=${File(Paths.dir("logs"), "update.log").absolutePath}").start()
        DesktopRuntime.post { DesktopRuntime.exitApplication?.invoke() }
    }

    /** AppImage : le fichier lancé est remplacé par la nouvelle version, sous le même nom, puis relancé. */
    internal fun replacePortable(file: File, exe: File, launch: Boolean = true) {
        val next = File(exe.parentFile, exe.name + ".nouveau")
        try {
            file.copyTo(next, overwrite = true)
            if (!Paths.isWindows()) next.setExecutable(true, false)
            java.nio.file.Files.move(next.toPath(), exe.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        } catch (e: Exception) {
            next.delete()
            throw IllegalStateException("Impossible de remplacer ${exe.name} (dossier protégé ?) : téléchargez la nouvelle version.", e)
        }
        android.util.Log.i("TvSama", "Mise à jour : ${exe.name} remplacée, relance après la fermeture")
        if (!launch) return
        relaunchAfterExit(exe)
        DesktopRuntime.post { DesktopRuntime.exitApplication?.invoke() }
    }

    /**
     * Relance [exe] une fois ce TvSama fermé (une minute au plus) : lancée avant, la nouvelle version
     * trouvait encore pris le port de la télécommande, le profil du navigateur intégré et la session
     * torrent de l'ancienne. Le petit script est détaché (setsid), n'écrit pas dans la sortie de
     * l'ancienne version, et ne garde rien de l'environnement de son image, bientôt démontée.
     */
    internal fun relaunchAfterExit(exe: File, pid: Long = ProcessHandle.current().pid()): Process =
        ProcessBuilder(relaunchCommand(exe, pid)).directory(exe.parentFile)
            .redirectInput(ProcessBuilder.Redirect.from(File("/dev/null")))
            .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD)
            .also { cleanAppImageEnvironment(it.environment()) }
            .start()

    internal fun relaunchCommand(exe: File, pid: Long, setsid: File? = File("/usr/bin/setsid").takeIf { it.canExecute() }): List<String> =
        listOfNotNull(setsid?.path) + listOf("/bin/sh", "-c",
            "i=0; while kill -0 \"$1\" 2>/dev/null && [ \$i -lt 300 ]; do sleep 0.2; i=\$((i+1)); done; exec \"$2\"",
            "tvsama-relance", pid.toString(), exe.absolutePath)

    /** What the old image's runtime and AppRun put in the environment points into its mount: the new one sets its own. */
    internal fun cleanAppImageEnvironment(env: MutableMap<String, String>) {
        listOf("APPIMAGE", "APPDIR", "ARGV0", "OWD", "VLC_PLUGIN_PATH").forEach { env.remove(it) }
        val libraries = env["LD_LIBRARY_PATH"]?.split(':')?.filter { it.isNotBlank() && "/.mount_" !in it }?.joinToString(":")
        if (libraries.isNullOrEmpty()) env.remove("LD_LIBRARY_PATH") else env["LD_LIBRARY_PATH"] = libraries
    }
}
