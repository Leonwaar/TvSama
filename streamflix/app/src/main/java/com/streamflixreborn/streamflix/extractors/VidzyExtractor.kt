package com.streamflixreborn.streamflix.extractors

import com.tanasi.retrofit_jsoup.converter.JsoupConverterFactory
import com.streamflixreborn.streamflix.models.Video
import com.streamflixreborn.streamflix.utils.JsUnpacker
import org.jsoup.nodes.Document
import retrofit2.Retrofit
import retrofit2.http.GET
import retrofit2.http.Url
import com.streamflixreborn.streamflix.utils.DnsResolver
import com.streamflixreborn.streamflix.utils.UserPreferences
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrl

class VidzyExtractor : Extractor() {

    override val name = "Vidzy"
    override val mainUrl = "https://vidzy.org"
    override val aliasUrls = listOf("https://vidzy.cc")

    fun extractSubtitles(text: String): List<Video.Subtitle> {
        val loadTracksRegex = Regex("""loadTracks\s*\(\s*\[(.*?)]\s*\)""")
        val tracksContent = loadTracksRegex.find(text)?.groupValues?.get(1) ?: return emptyList()

        val objectRegex = Regex("""\{(.*?)\}""")

        return objectRegex.findAll(tracksContent).mapNotNull { match ->
            val obj = match.groupValues[1]

            val label = Regex("""label:'([^']+)'""").find(obj)?.groupValues?.get(1)
            val file = Regex("""src:'([^']+)'""").find(obj)?.groupValues?.get(1)
            val default = Regex("""default:(true|false)""").find(obj)?.groupValues?.get(1)?.toBoolean() ?: false

            if (label == null || file == null || !file.startsWith("http")) return@mapNotNull null
            Video.Subtitle(
                file = file,
                label = label,
                initialDefault = default,
                default = if (UserPreferences.serverAutoSubtitlesDisabled) false else default
            )
        }.toList()
    }

    override suspend fun extract(link: String): Video {
        val referer = link.toHttpUrl().resolve("/")!!.toString()
        val service = Service.build(referer, com.streamflixreborn.streamflix.utils.extractionProvider()?.baseUrl)

        val document = service.get(link)
        VidzySources.hls(document)?.let { source ->
            return Video(source = source, headers = mapOf("Referer" to referer),
                subtitles = extractSubtitles(document.html()), useServerSubtitleSetting = true)
        }

        val packedJS = Regex("""(\}\s*\('.*?'\.split\('\|'\))""")
            .find(document.html().substringAfter("function(p,a,c,k,e,d){"))
            ?.groupValues?.get(1)
            ?: throw Exception("Packed JS not found")

        val unPacked = JsUnpacker(packedJS).unpack()
            ?: throw Exception("Unpacked is null")

        val fileMatch = Regex("""src\s*:\s*["']([^"']+)["']""").find(unPacked)
        val streamUrl = fileMatch?.groupValues?.get(1)
            ?: throw Exception("No src found")

        return Video(
            source = streamUrl ?: throw Exception("Can't retrieve source"),
            headers = mapOf("Referer" to referer),
            subtitles = extractSubtitles(unPacked),
            useServerSubtitleSetting = true
        )
    }

    private interface Service {
        companion object {
            private const val DEFAULT_USER_AGENT =
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/121.0.0.0 Safari/537.36"

            val client = OkHttpClient.Builder()
                .dns(DnsResolver.doh)
                .addInterceptor { chain ->
                    val request = chain.request().newBuilder()
                        .header("User-Agent", DEFAULT_USER_AGENT)
                        .build()
                    chain.proceed(request)
                }
                .build()
            fun build(baseUrl: String, referer: String?): Service {
                val retrofit = Retrofit.Builder()
                    .baseUrl(baseUrl)
                    .client(client.newBuilder().addInterceptor { chain ->
                        chain.proceed(chain.request().newBuilder().header("Referer", referer ?: baseUrl).build())
                    }.build())
                    .addConverterFactory(JsoupConverterFactory.create())
                    .build()

                return retrofit.create(Service::class.java)
            }
        }

        @GET
        suspend fun get(@Url url: String): Document
    }
}

internal object VidzySources {
    fun hls(document: Document): String? {
        val html = document.html()
        val value = Regex("""\b_fsvHls\s*=\s*["']([^"']+)["']""").find(html)?.groupValues?.get(1)
            ?: runCatching {
                val start = Regex("""src:\s*\(function\([a-zA-Z]\)""").find(html) ?: return@runCatching null
                val payload = Regex("""\}\)\(["']([^"']+)["']\)""").find(html.substring(start.range.first))?.groupValues?.get(1)
                    ?.takeIf { it.length <= 16_384 } ?: return@runCatching null
                val domain = document.baseUri().toHttpUrl().host
                val salt = domain.sumOf(Char::code) and 255
                val pixels = Regex("""width:calc\(1in\s*\+\s*(\d+)px\)""").find(html)?.groupValues?.get(1)?.toIntOrNull() ?: 136
                val bytes = java.util.Base64.getDecoder().decode(payload)
                buildString(bytes.size) {
                    for (i in bytes.indices.reversed()) {
                        val key = (0x3d + (bytes.lastIndex - i) * 89 + salt + (96 + pixels) / 2) and 255
                        append(((bytes[i].toInt() and 255) xor key).toChar())
                    }
                }
            }.getOrNull() ?: return null
        return runCatching { document.baseUri().toHttpUrl().resolve(value.replace("\\/", "/").replace("&amp;", "&")) }
            .getOrNull()?.takeIf { it.encodedPath.endsWith(".m3u8", true) }?.toString()
    }
}
