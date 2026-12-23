package com.streamflixreborn.streamflix.extractors

import com.tanasi.retrofit_jsoup.converter.JsoupConverterFactory
import com.streamflixreborn.streamflix.models.Video
import retrofit2.Retrofit
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Url
import org.jsoup.nodes.Document
import com.streamflixreborn.streamflix.utils.NetworkClient
import okhttp3.HttpUrl.Companion.toHttpUrl

open class VidMoLyExtractor : Extractor() {
    override val name = "VidMoLy"
    override val mainUrl = "https://vidmoly.me/"
    override val aliasUrls = listOf("https://vidmoly.net/", "https://vidmoly.org/", "https://vidmoly.biz/", "https://voembed.net/", "https://ansembed.net/")

    override suspend fun extract(link: String): Video {
        val pageUrl = link.toHttpUrl()
        val referer = pageUrl.resolve("/")!!.toString()
        val service = Service.build(referer)
        val document = service.get(link, referer)

        val hlsUrl = VidmolySources.hls(document)
            ?: throw Exception("Could not find HLS source in the webpage")

        return Video(
            source = hlsUrl,
            headers = mapOf(
                "Referer" to referer,
                "User-Agent" to USER_AGENT
            )
        )
    }

    class ToDomain: VidMoLyExtractor(){
        override val mainUrl: String = "https://vidmoly.to/"
    }

    private interface Service {
        companion object {
            fun build(baseUrl: String): Service = Retrofit.Builder()
                .baseUrl(baseUrl)
                .client(NetworkClient.extractor)
                .addConverterFactory(JsoupConverterFactory.create())
                .build()
                .create(Service::class.java)
        }

        @GET
        suspend fun get(
            @Url url: String,
            @Header("Referer") referer: String,
            @Header("Accept") accept: String = "text/html",
            @Header("User-Agent") userAgent: String = USER_AGENT,
        ): Document
    }

    companion object {
        private const val USER_AGENT = NetworkClient.USER_AGENT
    }
}

internal object VidmolySources {
    fun hls(document: Document): String? {
        val sources = Regex("""["']?sources["']?\s*:\s*\[(.*?)\]""", RegexOption.DOT_MATCHES_ALL)
            .findAll(document.toString()).map { it.groupValues[1] }
        return sources.flatMap { source ->
            Regex("""["']?file["']?\s*:\s*["']([^"']+)["']""").findAll(source)
        }.mapNotNull { match ->
            val value = match.groupValues[1].replace("\\/", "/").replace("&amp;", "&")
            runCatching { document.baseUri().toHttpUrl().resolve(value) }.getOrNull()
                ?.takeIf { it.encodedPath.endsWith(".m3u8", true) }?.toString()
        }.firstOrNull()
    }
}
