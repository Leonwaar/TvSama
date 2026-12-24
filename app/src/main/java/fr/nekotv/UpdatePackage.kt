package fr.nekotv

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File

/** Paquet de mise à jour d'Android : l'APK de la release GitHub, signé comme l'application installée. */
internal object UpdatePackage {
    const val NAME = "APK"
    const val FILE_NAME = "update.apk"
    const val READY = "APK prêt. Autorisez l’installation si Android le demande, puis appuyez sur Installer."

    fun isAsset(name: String) = name.endsWith(".apk", true)

    /** Empreinte du paquet installé : égale à celle du paquet téléchargé une fois la mise à jour faite. */
    fun installedFingerprint(context: Context, sha256: (File) -> String): String? =
        File(context.applicationInfo.sourceDir).takeIf { it.isFile }?.let(sha256)

    fun markPending(editor: SharedPreferences.Editor): SharedPreferences.Editor = editor

    fun verify(context: Context, file: File) {
        @Suppress("DEPRECATION")
        val flags = PackageManager.GET_SIGNATURES
        @Suppress("DEPRECATION")
        val archive = context.packageManager.getPackageArchiveInfo(file.path, flags) ?: error("APK invalide")
        check(archive.packageName == context.packageName) { "Cet APK ne correspond pas à TvSama" }
        @Suppress("DEPRECATION")
        val installed = context.packageManager.getPackageInfo(context.packageName, flags)
        @Suppress("DEPRECATION")
        check(archive.signatures?.toSet() == installed.signatures?.toSet() && !archive.signatures.isNullOrEmpty()) { "Signature incompatible avec la version installée" }
    }

    fun install(context: Context, file: File) {
        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
            return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }
}
