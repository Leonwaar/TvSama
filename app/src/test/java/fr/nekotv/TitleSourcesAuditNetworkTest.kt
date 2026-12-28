package fr.nekotv

import android.app.Application
import android.content.Context
import com.streamflixreborn.streamflix.StreamFlixApp
import com.streamflixreborn.streamflix.utils.UserPreferences
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Audit réseau (facultatif, -PnetworkAudit=true) des sources d'un film : pour chacune, le
 * fournisseur, le serveur, la qualité annoncée, la résolution de ses playlists HLS, les coupures
 * (#EXT-X-DISCONTINUITY : souvent des publicités insérées), les hôtes des segments et la durée.
 * Rien n'est lu ni téléchargé au-delà des playlists. Titre : -Dtvsama.auditTitle (Digger par défaut).
 * Rapport : app/build/reports/title-sources.md.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class TitleSourcesAuditNetworkTest {
    private val http = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).callTimeout(25, TimeUnit.SECONDS).build()

    @Test(timeout = 600_000) fun describeEverySourceOfTheTitle() = runBlocking {
        assumeTrue(System.getProperty("tvsama.networkAudit") == "true")
        val title = System.getProperty("tvsama.auditTitle")?.takeIf { it.isNotBlank() } ?: "Digger"
        val app = StreamFlixApp()
        ReflectionHelpers.callInstanceMethod<Void>(app, "attach",
            ReflectionHelpers.ClassParameter.from(Context::class.java, RuntimeEnvironment.getApplication()))
        StreamFlixApp::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, app)
        UserPreferences.setup(app)
        val manager = StreamFlixProviderManager.getInstance()
        val report = File("build/reports/title-sources.md").apply { parentFile?.mkdirs() }
        report.writeText("# Sources de « $title » — ${java.time.Instant.now()}\n\n")
        val cards = stage(120_000) { manager.searchAllProviders(title, "Films") }.orEmpty()
        val wanted = CatalogIdentity.title(title)
        val matches = cards.filter { CatalogIdentity.title(it.title) == wanted || CatalogIdentity.title(it.title).startsWith("$wanted ") }
        report.appendText("Cartes trouvées : ${matches.size} (${matches.joinToString { "${it.title} ${it.year ?: ""} · ${it.provider} · ${it.references.map { r -> r.provider }}" }})\n\n")
        for (card in matches.take(1)) {
            val details = stage(90_000) { manager.loadDetails(card) } ?: card
            report.appendText("## ${details.title} (${details.year ?: "?"}) — tmdb ${details.tmdbId}, imdb ${details.imdbId}, ${details.runtimeMinutes} min, sortie à domicile ${details.homeRelease}, encore au cinéma ${details.onlyInCinemas()}\n\n")
            for (language in listOf("VF", "VOSTFR")) {
                val sources = stage(150_000) { manager.resolveSources(details, language = language, refresh = true) }.orEmpty()
                report.appendText("### $language : ${sources.size} sources, dans l'ordre proposé\n\n")
                sources.forEachIndexed { index, source -> report.appendText("${index + 1}. ${describe(source)}\n") }
                report.appendText("\n")
            }
        }
        val logs = org.robolectric.shadows.ShadowLog.getLogs().filter {
            it.tag == "TvSama" && Regex("(?i)webview|validation|capture|cam|ts\\b|pub").containsMatchIn(it.msg)
        }.takeLast(60)
        report.appendText("## Journal (validation, capture, rejets)\n\n")
        logs.forEach { report.appendText("- ${it.msg.replace(Regex("https?://\\S+")) { url -> url.value.toHttpUrlOrNull()?.host ?: "[url]" }.take(220)}\n") }
        println(report.readText())
    }

    /** Off the main thread, which keeps turning (Robolectric): what the manager posts there still runs. */
    private suspend fun <T> stage(timeoutMs: Long, block: suspend () -> T): T? = kotlinx.coroutines.coroutineScope {
        val task = async(kotlinx.coroutines.Dispatchers.IO) { withTimeoutOrNull(timeoutMs) { block() } }
        while (!task.isCompleted) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            kotlinx.coroutines.delay(10)
        }
        task.await()
    }

    private fun describe(source: VideoSource): String {
        val host = source.url.toHttpUrlOrNull()?.host ?: source.url.take(40)
        val measured = if (source.durationMs > 0) "${source.durationMs / 60_000}/${source.fullLengthMs / 60_000} min (rang ${source.completeness()})" else "durée non mesurée"
        val head = "${source.provider} · ${source.name} · ${source.language} · annoncée ${source.quality} · $measured · ${source.mimeType ?: "?"} · $host"
        if (source.mimeType == "application/x-bittorrent") return "$head · torrent (non ouvert)"
        return try {
            val master = fetch(source.url, source.headers) ?: return "$head · playlist inaccessible"
            if (master.startsWith("VIDEO ")) return "$head · fichier ${master.removePrefix("VIDEO ")}"
            if (!master.trimStart().startsWith("#EXTM3U")) return "$head · pas une playlist HLS (${master.length} octets lus)"
            val variants = Regex("#EXT-X-STREAM-INF:([^\\n]*)\\n([^\\n]+)").findAll(master).map { match ->
                val resolution = Regex("RESOLUTION=(\\d+)x(\\d+)").find(match.groupValues[1])
                Triple(resolution?.groupValues?.get(1)?.toInt() ?: 0, resolution?.groupValues?.get(2)?.toInt() ?: 0, match.groupValues[2].trim())
            }.toList()
            val best = variants.maxByOrNull { it.second }
            val media = if (best != null) fetch(resolve(source.url, best.third), source.headers) else master
            val segments = Regex("#EXTINF:([\\d.]+)[^\\n]*\\n([^\\n#][^\\n]*)").findAll(media.orEmpty()).toList()
            val hosts = segments.mapNotNull { resolve(source.url, it.groupValues[2].trim()).toHttpUrlOrNull()?.host }.groupingBy { it }.eachCount()
            val minutes = segments.sumOf { it.groupValues[1].toDouble() } / 60
            val breaks = Regex("#EXT-X-DISCONTINUITY(?!-)").findAll(media.orEmpty()).count()
            val sizes = variants.joinToString("/") { "${it.first}x${it.second}" }.ifBlank { "aucune variante déclarée" }
            "$head · variantes $sizes · ${segments.size} segments, ${"%.0f".format(minutes)} min · coupures $breaks · hôtes $hosts"
        } catch (e: Exception) {
            "$head · contrôle impossible (${e.javaClass.simpleName})"
        }
    }

    private fun resolve(base: String, path: String): String = base.toHttpUrlOrNull()?.resolve(path)?.toString() ?: path

    private fun fetch(url: String, headers: Map<String, String>): String? {
        val request = Request.Builder().url(url).apply { headers.forEach { (name, value) -> header(name, value) } }.build()
        return http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val type = response.header("Content-Type").orEmpty()
            // A video file is not read: only its type and size are kept.
            if (type.startsWith("video/") || type.contains("mp4")) return "VIDEO $type ${response.header("Content-Length") ?: "?"} octets"
            val source = response.body?.source() ?: return null
            source.request(400_000)
            source.buffer.readUtf8(minOf(source.buffer.size, 400_000))
        }
    }
}
