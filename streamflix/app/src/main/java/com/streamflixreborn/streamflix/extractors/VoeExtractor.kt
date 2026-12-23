package com.streamflixreborn.streamflix.extractors

import com.streamflixreborn.streamflix.models.Video
import com.streamflixreborn.streamflix.utils.DecryptHelper
import com.streamflixreborn.streamflix.utils.NetworkClient
import com.streamflixreborn.streamflix.utils.UserPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

class VoeExtractor : Extractor() {
    override val name = "VOE"
    override val mainUrl = "https://voe.sx/"
    // New hostnames keep the public /e/<file_code> route; decoded identity must still match.
    override val rotatingDomain = listOf(Regex("""^[a-z0-9.-]+/e/[a-z0-9]{12}(?:[?#].*)?$"""))
    override val aliasUrls = listOf("https://derricknationtop.com/", "https://jamespatterncamera.com/", "https://jilliandescribecompany.com", "https://mikaylaarealike.com","https://christopheruntilpoint.com","https://walterprettytheir.com","https://crystaltreatmenteast.com","https://lauradaydo.com","https://lancewhosedifficult.com", "https://dianaavoidthey.com", "https://jefferycontrolmodel.com", "https://charlestoughrace.com", "https://richardquestionbuilding.com","https://jessicayeahcatch.com","https://juliewomanwish.com","https://rebeccapracticeloss.com","https://johnbeyondnation.com")

    override suspend fun extract(link: String): Video = withContext(Dispatchers.IO) {
        var address = link
        val visited = mutableSetOf<String>()
        repeat(3) {
            check(visited.add(address)) { "VOE : redirection circulaire" }
            val doc = NetworkClient.extractor.newCall(Request.Builder().url(address)
                .header("Referer", link).build()).execute().use { response ->
                check(response.isSuccessful) { "VOE : HTTP ${response.code}" }
                Jsoup.parse(response.body?.string().orEmpty(), response.request.url.toString())
            }
            val encoded = doc.selectFirst("script[type=application/json]")?.data()?.trim()
            if (!encoded.isNullOrBlank()) {
                val data = DecryptHelper.decrypt(encoded)
                check(data.get("file_code")?.asString == link.toHttpUrlOrNull()?.pathSegments?.lastOrNull()) { "VOE : autre vidéo retournée" }
                val source = data.get("source")?.asString?.toHttpUrlOrNull()
                    ?.takeIf { it.isHttps && it.username.isEmpty() && it.password.isEmpty() }
                    ?: error("VOE : flux absent")
                val subtitleBase = Regex("""var\s+base\s*=\s*["'](https://[^"']+)["']""")
                    .find(doc.select("script").joinToString("\n") { it.data() })?.groupValues?.get(1)
                    ?: doc.baseUri()
                val subtitles = data.getAsJsonArray("captions")?.mapNotNull { caption ->
                    val item = caption.asJsonObject
                    val file = item.get("file")?.asString ?: return@mapNotNull null
                    val url = subtitleBase.toHttpUrlOrNull()?.resolve(file)?.takeIf { it.isHttps } ?: return@mapNotNull null
                    val selected = item.get("default")?.asBoolean ?: false
                    Video.Subtitle(url.toString(), item.get("label")?.asString.orEmpty(), initialDefault = selected,
                        default = selected && !UserPreferences.serverAutoSubtitlesDisabled)
                }.orEmpty()
                return@withContext Video(source.toString(), headers = mapOf("Referer" to doc.baseUri(), "User-Agent" to NetworkClient.USER_AGENT),
                    subtitles = subtitles, useServerSubtitleSetting = true)
            }
            address = VoeSources.redirect(doc) ?: error("VOE : lecteur absent")
        }
        error("VOE : trop de redirections")
    }

}

internal object VoeSources {
        fun redirect(doc: Document): String? = Regex("""(?:window\.)?location\.(?:href\s*=\s*|replace\(\s*)["'](https://[^"']+)["']""")
            .findAll(doc.select("script").joinToString("\n") { it.data() }).mapNotNull { match ->
                match.groupValues[1].toHttpUrlOrNull()?.takeIf { it.isHttps && it.username.isEmpty() && it.password.isEmpty() &&
                    it.encodedPath == doc.baseUri().toHttpUrlOrNull()?.encodedPath }?.toString()
            }.firstOrNull()
    }
