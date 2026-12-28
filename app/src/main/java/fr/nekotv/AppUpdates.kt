package fr.nekotv

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.ui.unit.sp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.json.JSONArray
import java.time.Instant
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class AppRelease(val version: String, val assetUrl: String, val size: Long, val digest: String, val publishedAt: String)
object AppUpdates {
    /** The silent check at launch: a moment for the first screen, then one small request (the list of releases). */
    internal const val LAUNCH_DELAY_MS = 3_000L
    /** A check at launch that failed (no network yet) is tried again, a few times. */
    internal const val LAUNCH_RETRY_MS = 60_000L
    /** What the check at launch found, for this process: an activity recreated (rotation) neither waits nor asks again. */
    @Volatile internal var launchChecked = false
    @Volatile internal var launchOffer: AppRelease? = null
    private fun connection(url: String, binary: Boolean = false): HttpURLConnection {
        val target = URL(url)
        check(target.protocol == "https") { "Adresse de mise à jour non sécurisée" }
        return (target.openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000; readTimeout = 30_000; instanceFollowRedirects = false
            setRequestProperty("Accept", if (binary) "application/octet-stream" else "application/vnd.github+json")
            setRequestProperty("User-Agent", "TvSama-Updater")
        }
    }
    fun newer(remote: String, local: String): Boolean {
        return runCatching { Instant.parse(remote).isAfter(Instant.parse(local)) }.getOrDefault(false)
    }
    internal fun parseRelease(json: JSONObject): AppRelease? {
        return try {
            if (json.optBoolean("draft") || json.optBoolean("prerelease")) return null
            val published = runCatching { Instant.parse(json.getString("published_at")) }.getOrNull() ?: return null
            val array = json.optJSONArray("assets") ?: return null
            val apks = (0 until array.length()).mapNotNull { array.optJSONObject(it) }.filter { UpdatePackage.isAsset(it.optString("name")) }
            if (apks.isEmpty()) return null
            val asset = apks.firstOrNull { it.optString("name").contains("universal", true) } ?: apks.singleOrNull()
                ?: return null
            AppRelease(json.getString("tag_name"), asset.getString("browser_download_url"),
                asset.getLong("size"), asset.optString("digest"), published.toString())
        } catch (_: org.json.JSONException) { null }
    }
    private fun sha256(file: File): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(65536)
            while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
        }
        return "sha256:" + digest.digest().joinToString("") { "%02x".format(it) }
    }
    internal fun shouldOffer(context: Context, release: AppRelease): Boolean {
        val prefs = context.getSharedPreferences("tvsama_updates", Context.MODE_PRIVATE)
        val installedHash by lazy { UpdatePackage.installedFingerprint(context, ::sha256) }
        val pending = prefs.getString("pending_hash", null)
        if (pending != null && pending == installedHash) {
            val publication = runCatching { Instant.parse(prefs.getString("pending_publication", "")).toEpochMilli() }.getOrNull()
            if (publication != null) prefs.edit().putLong("installed_publication", publication)
                .putLong("installed_built_at", BuildConfig.BUILT_AT_MILLIS)
                .remove("pending_hash").remove("pending_publication").apply()
        }
        // The installed release is remembered for this build only: on a PC, an older copy (another
        // AppImage, the portable folder) shares these preferences and must still see the new version.
        val installed = prefs.getLong("installed_publication", 0)
            .takeIf { prefs.getLong("installed_built_at", 0) == BuildConfig.BUILT_AT_MILLIS } ?: 0
        val reference = maxOf(BuildConfig.BUILT_AT_MILLIS, installed)
        if (!newer(release.publishedAt, Instant.ofEpochMilli(reference).toString())) return false
        if (release.digest.startsWith("sha256:") && release.digest == installedHash) {
            prefs.edit().putLong("installed_publication", Instant.parse(release.publishedAt).toEpochMilli())
                .putLong("installed_built_at", BuildConfig.BUILT_AT_MILLIS).apply()
            return false
        }
        return true
    }
    suspend fun latest(context: Context): AppRelease? = withContext(Dispatchers.IO) {
        check(BuildConfig.UPDATE_REPOSITORY.isNotBlank()) { "Dépôt GitHub absent de la configuration de compilation" }
        val releases = mutableListOf<AppRelease>()
        var page = 1
        do {
            val conn = connection("https://api.github.com/repos/${BuildConfig.UPDATE_REPOSITORY}/releases?per_page=100&page=$page")
            val items = try {
                check(conn.responseCode == 200) { "Vérification GitHub : HTTP ${conn.responseCode}" }
                JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
            } finally { conn.disconnect() }
            for (i in 0 until items.length()) items.optJSONObject(i)?.let(::parseRelease)?.let(releases::add)
            page++
        } while (items.length() == 100)
        releases.maxByOrNull { Instant.parse(it.publishedAt) }?.takeIf { shouldOffer(context, it) }
    }
    /** Downloads and checks the package; [progress] gets the percentage received (a PC package is 150 MB and more). */
    suspend fun download(context: Context, release: AppRelease, progress: (Int) -> Unit = {}): File = withContext(Dispatchers.IO) {
        android.util.Log.i("TvSama", "Mise à jour ${release.version} : téléchargement (${release.size / 1_000_000} Mo)")
        check(release.assetUrl.startsWith("https://github.com/${BuildConfig.UPDATE_REPOSITORY}/releases/download/"))
        check(release.size in 1..500_000_000) { "Taille ${UpdatePackage.NAME} invalide" }
        val directory = File(context.cacheDir, "updates").apply { mkdirs() }
        val file = File(directory, UpdatePackage.FILE_NAME)
        var url = release.assetUrl
        var downloaded = false
        repeat(6) {
            if (!downloaded) {
                val conn = connection(url, true)
                try {
                    if (conn.responseCode in listOf(301, 302, 303, 307, 308)) {
                        url = URL(URL(url), conn.getHeaderField("Location") ?: error("Redirection invalide")).toString()
                    } else {
                        check(conn.responseCode == 200) { "Téléchargement : HTTP ${conn.responseCode}" }
                        conn.inputStream.use { input -> file.outputStream().use { output ->
                            val buffer = ByteArray(65536); var total = 0L; var shown = -1
                            while (true) {
                                val n = input.read(buffer); if (n < 0) break
                                total += n; check(total <= release.size) { "${UpdatePackage.NAME} trop volumineux" }; output.write(buffer, 0, n)
                                val percent = (total * 100 / release.size).toInt()
                                if (percent != shown) { shown = percent; progress(percent) }
                            }
                        } }
                        check(file.length() == release.size) { "Téléchargement incomplet" }
                        downloaded = true
                    }
                } finally { conn.disconnect() }
            }
        }
        check(downloaded) { "Trop de redirections" }
        val fingerprint = sha256(file)
        if (release.digest.startsWith("sha256:")) check(fingerprint == release.digest) { "Empreinte ${UpdatePackage.NAME} incorrecte" }
        UpdatePackage.verify(context, file)
        UpdatePackage.markPending(context.getSharedPreferences("tvsama_updates", Context.MODE_PRIVATE).edit()
            .putString("pending_hash", fingerprint).putString("pending_publication", release.publishedAt)).apply()
        android.util.Log.i("TvSama", "Mise à jour ${release.version} : ${UpdatePackage.NAME} vérifié")
        file
    }
    fun install(context: Context, file: File) {
        android.util.Log.i("TvSama", "Mise à jour : installation")
        UpdatePackage.install(context, file)
    }
}

@Composable
fun UpdatePrompt(manual: Boolean = false) {
    if (!manual && BuildConfig.UPDATE_REPOSITORY.isBlank()) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var release by remember { mutableStateOf<AppRelease?>(null) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var apk by remember { mutableStateOf<File?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    var checking by remember { mutableStateOf(true) }
    var progress by remember { mutableIntStateOf(-1) }
    LaunchedEffect(revision) {
        val atLaunch = !manual && revision == 0
        if (atLaunch && AppUpdates.launchChecked) { release = AppUpdates.launchOffer; checking = false; return@LaunchedEffect }
        if (atLaunch) kotlinx.coroutines.delay(AppUpdates.LAUNCH_DELAY_MS)
        checking = true; apk = null; release = null
        for (attempt in 1..if (atLaunch) 3 else 1) {
            checking = true
            try {
                release = AppUpdates.latest(context); status = if (release == null) "Application à jour" else "Nouvelle version disponible"
                if (atLaunch) { AppUpdates.launchChecked = true; AppUpdates.launchOffer = release }
                break
            }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                status = e.message ?: "Vérification impossible"
                android.util.Log.w("TvSama", "Mise à jour : vérification impossible (${e.message})")
                if (attempt < 3 && atLaunch) { checking = false; kotlinx.coroutines.delay(AppUpdates.LAUNCH_RETRY_MS) }
            }
        }
        checking = false
    }
    fun later() { release = null; AppUpdates.launchOffer = null }
    if (manual) SettingButtons {
        Action(if (checking) "Vérification…" else "Rechercher une mise à jour", settingWide(), enabled = !checking && !busy) { revision++ }
        Text("${BuildConfig.VERSION_NAME} · ${status.ifBlank { "…" }}", color = Muted, fontSize = 13.sp,
            modifier = androidx.compose.ui.Modifier.padding(top = 14.dp))
    }
    release?.let { candidate -> AlertDialog(onDismissRequest = { if (!busy) later() },
        title = { Text("Mise à jour ${candidate.version}") },
        text = { Text(if (busy) (if (progress in 0..99) "Téléchargement de l’${UpdatePackage.NAME}… $progress %" else "Vérification de l’${UpdatePackage.NAME}…") else if (apk != null) UpdatePackage.READY else "Une nouvelle version de TvSama est disponible." + (status.takeIf { it != "Nouvelle version disponible" }?.let { " $it" } ?: "")) },
        confirmButton = { TextButton(enabled = !busy, onClick = {
            scope.launch {
                busy = true; progress = -1
                try {
                    val file = apk ?: AppUpdates.download(context, candidate) { percent -> scope.launch { progress = percent } }.also { apk = it }
                    progress = 100
                    AppUpdates.install(context, file)
                }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    status = e.message ?: "Échec de la mise à jour"; apk = null
                    android.util.Log.w("TvSama", "Mise à jour ${candidate.version} : échec (${e.message})")
                }
                finally { busy = false; progress = -1 }
            }
        }) { Text(if (apk == null) "Mettre à jour" else "Installer") } },
        dismissButton = { TextButton(enabled = !busy, onClick = { later() }) { Text("Plus tard") } }) }
}
