package com.streamflixreborn.streamflix.extractors

import com.streamflixreborn.streamflix.models.Video
import com.streamflixreborn.streamflix.utils.NetworkClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.FormBody
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import com.streamflixreborn.streamflix.utils.JsUnpacker

private const val UQLOAD_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

internal fun uqloadPlayerRequest(link: String, providerReferer: String?): Request {
    val published = link.toHttpUrl()
    // The retired .io host still appears in catalogues; .vc serves the same file IDs.
    val address = if (published.host == "uqload.io" || published.host == "www.uqload.io")
        published.newBuilder().host("uqload.vc").build() else published
    val referer = providerReferer?.takeIf(String::isNotBlank) ?: address.resolve("/")!!.toString()
    val builder = Request.Builder().url(address).header("User-Agent", UQLOAD_USER_AGENT).header("Referer", referer)
    if (!address.encodedPath.contains("/embed-")) {
        val code = if (address.encodedPath.contains("/e/")) address.encodedPath.substringAfter("/e/").substringBefore('/')
            else address.pathSegments.lastOrNull { it.isNotBlank() }.orEmpty()
        check(Regex("[A-Za-z0-9_.-]{1,128}").matches(code)) { "Uqload : référence de fichier invalide" }
        builder.url(address.resolve("/dl")!!).post(FormBody.Builder().add("op", "embed")
            .add("file_code", code).add("auto", "1").add("referer", referer).build())
    }
    return builder.build()
}

internal fun uqloadPlayerVideo(document: Document, page: String): Video {
    val scripts = document.select("script").map { script ->
        val text = script.html()
        val unpacker = JsUnpacker(text)
        if (unpacker.detect()) unpacker.unpack().orEmpty() else text
    }
    val playerScripts = scripts.filter { Regex("(?i)jwplayer|Clappr|\\.setup\\s*\\(").containsMatchIn(it) }.ifEmpty { scripts }
    val patterns = listOf(Regex("""(?i)\bsources["']?\s*:\s*\[\s*["']([^"']+)["']"""),
        Regex("""(?i)\b(?:file|source)["']?\s*:\s*["']([^"']+)["']"""))
    val candidates = patterns.asSequence().flatMap { pattern ->
        playerScripts.asSequence().flatMap { pattern.findAll(it).map { match -> match.groupValues[1] } }
    } + document.select("video[src], video source[src]").asSequence().map { it.attr("src") }
    val source = candidates.mapNotNull { raw -> page.toHttpUrl().resolve(raw.replace("\\/", "/")) }
        .firstOrNull { url -> listOf(".mp4", ".m3u8", ".mpd").any { url.encodedPath.endsWith(it, true) } }
        ?: error("Uqload : aucune vidéo publiée par le lecteur")
    return Video(source.toString(), headers = mapOf("Referer" to page, "User-Agent" to UQLOAD_USER_AGENT))
}

class UqloadExtractor : Extractor() {
    override val name = "Uqload"
    override val mainUrl = "https://uqload.cx"
    override val aliasUrls = listOf("https://uqload.is", "https://uqload.vc")

    override suspend fun extract(link: String): Video = withContext(Dispatchers.IO) {
        val request = uqloadPlayerRequest(link, com.streamflixreborn.streamflix.utils.extractionProvider()?.baseUrl)
        NetworkClient.extractor.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "Uqload : page HTTP ${response.code}" }
            val page = response.request.url.toString()
            uqloadPlayerVideo(Jsoup.parse(response.body?.string().orEmpty(), page), page)
        }
    }
}
