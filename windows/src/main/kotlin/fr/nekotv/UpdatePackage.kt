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
    const val NAME = "installateur"
    const val FILE_NAME = "TvSama-update-setup.exe"
    const val READY = "Installateur prêt. TvSama se fermera pendant l’installation puis se relancera."

    fun isAsset(name: String) = name.endsWith(".exe", true) && name.contains("windows", true) && name.contains("setup", true)

    /**
     * Une autre compilation que celle qui a téléchargé la mise à jour tourne : l'installateur a été
     * appliqué. Son empreinte vaut alors celle du paquet installé, comme l'APK sur Android.
     */
    fun installedFingerprint(context: Context, sha256: (File) -> String): String? {
        val prefs = context.getSharedPreferences("tvsama_updates", Context.MODE_PRIVATE)
        val downloadedBy = prefs.getLong("pending_built_at", 0L)
        return prefs.getString("pending_hash", null)?.takeIf { downloadedBy != 0L && downloadedBy != BuildConfig.BUILT_AT_MILLIS }
    }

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
        // Inno Setup attend la fermeture de TvSama (CloseApplications), installe sans questions et
        // relance l'application (entrée [Run] sans skipifsilent).
        ProcessBuilder(file.absolutePath, "/VERYSILENT", "/SUPPRESSMSGBOXES", "/NORESTART", "/CLOSEAPPLICATIONS",
            "/LOG=${File(Paths.dir("logs"), "update.log").absolutePath}").start()
        DesktopRuntime.post { DesktopRuntime.exitApplication?.invoke() }
    }
}
