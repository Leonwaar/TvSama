package fr.nekotv

import android.desktop.DesktopRuntime
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import java.io.File
import java.net.URL
import java.time.Instant
import kotlin.system.exitProcess

/**
 * Mise à jour de Windows, avec le Java de l'application :
 *   fetch                       vraie API GitHub, puis téléchargement d'un vrai fichier de release
 *                               (redirections, taille, empreinte) ; ce n'est pas un installateur Windows ;
 *   install <setup> <date>      ce que fait download() après le téléchargement, puis install() ;
 *   check <setup> <date>        la version installée ne repropose pas la même release.
 */
fun main(args: Array<String>): Unit = runBlocking {
    val context = DesktopRuntime.application()
    fun sha(file: File) = "sha256:" + java.security.MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
    fun release(setup: File, date: String) = AppRelease("v-essai", "https://github.com/${BuildConfig.UPDATE_REPOSITORY}/releases/download/v-essai/${setup.name}",
        setup.length(), sha(setup), date)
    when (args[0]) {
        "fetch" -> {
            val offered = runCatching { AppUpdates.latest(context) }
            println("API GitHub : ${offered.exceptionOrNull()?.message ?: "ok, proposée : ${offered.getOrNull()?.version ?: "aucune (pas d'installateur Windows publié)"}"}")
            if (offered.isFailure) exitProcess(1)
            val releases = JSONArray(URL("https://api.github.com/repos/${BuildConfig.UPDATE_REPOSITORY}/releases?per_page=5").readText())
            val asset = (0 until releases.length()).asSequence().map { releases.getJSONObject(it) }.flatMap { r ->
                val a = r.getJSONArray("assets"); (0 until a.length()).asSequence().map { r to a.getJSONObject(it) } }
                .firstOrNull { it.second.getLong("size") < 200_000_000 } ?: run { println("aucun fichier de release"); exitProcess(1) }
            val real = AppRelease(asset.first.getString("tag_name"), asset.second.getString("browser_download_url"),
                asset.second.getLong("size"), asset.second.optString("digest"), asset.first.getString("published_at"))
            val result = runCatching { AppUpdates.download(context, real) }
            println("téléchargement de ${asset.second.getString("name")} (${real.size} octets, empreinte ${if (real.digest.isNotBlank()) "publiée" else "absente"}) : " +
                (result.exceptionOrNull()?.message ?: "accepté"))
            // Un fichier qui n'est pas un installateur Windows doit être refusé après le téléchargement.
            exitProcess(if (result.exceptionOrNull()?.message == "Installateur invalide") 0 else 1)
        }
        "install" -> {
            val setup = File(args[1]); val r = release(setup, args[2])
            println("proposée avant : ${AppUpdates.shouldOffer(context, r)}")
            val file = File(File(context.cacheDir, "updates").apply { mkdirs() }, UpdatePackage.FILE_NAME)
            setup.copyTo(file, overwrite = true)
            UpdatePackage.verify(context, file)
            UpdatePackage.markPending(context.getSharedPreferences("tvsama_updates", 0).edit()
                .putString("pending_hash", sha(file)).putString("pending_publication", r.publishedAt)).apply()
            DesktopRuntime.exitApplication = { println("fermeture demandée"); exitProcess(0) }
            AppUpdates.install(context, file)
            Thread.sleep(10_000); println("TvSama ne s'est pas fermé"); exitProcess(1)
        }
        "check" -> {
            val r = release(File(args[1]), args[2])
            val offered = AppUpdates.shouldOffer(context, r)
            val prefs = context.getSharedPreferences("tvsama_updates", 0)
            println("proposée après installation : $offered ; publication installée : ${Instant.ofEpochMilli(prefs.getLong("installed_publication", 0))}")
            exitProcess(if (!offered) 0 else 1)
        }
    }
}
