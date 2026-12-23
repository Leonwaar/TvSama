package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.utils.NetworkClient
import com.streamflixreborn.streamflix.utils.SourceWebSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

class SourceValidationRequired(val address: String) : IllegalStateException("Validation requise sur la nouvelle adresse")

/** Check a proposed address without changing global routes or the working provider URL. */
object SourceAddressValidation {
    internal fun publicAddress(address: java.net.InetAddress): Boolean {
        if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
            address.isSiteLocalAddress || address.isMulticastAddress) return false
        val bytes = address.address.map { it.toInt() and 255 }
        if (bytes.size == 16) return bytes[0] and 254 != 252
        return bytes[0] !in listOf(0, 127) && bytes[0] < 224 &&
            !(bytes[0] == 100 && bytes[1] in 64..127) &&
            !(bytes[0] == 198 && bytes[1] in 18..19) &&
            !(bytes[0] == 192 && bytes[1] == 0 && bytes[2] in listOf(0, 2)) &&
            !(bytes[0] == 198 && bytes[1] == 51 && bytes[2] == 100) &&
            !(bytes[0] == 203 && bytes[1] == 0 && bytes[2] == 113)
    }
    internal fun franimeCatalogue(input: java.io.Reader): Boolean = runCatching {
        com.google.gson.stream.JsonReader(input).use { reader ->
            reader.beginArray()
            if (!reader.hasNext()) return@use false
            reader.beginObject()
            var id = false
            var seasons = false
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "id" -> id = reader.peek() in setOf(com.google.gson.stream.JsonToken.NUMBER, com.google.gson.stream.JsonToken.STRING)
                    "saisons" -> seasons = reader.peek() == com.google.gson.stream.JsonToken.BEGIN_ARRAY
                }
                // Only inspect the first catalogue record; the full response contains megabytes of episodes.
                if (id && seasons) return@use true
                reader.skipValue()
            }
            false
        }
    }.getOrDefault(false)
    fun compatible(name: String, doc: Document): Boolean {
        if (SourceWebSession.protectedPage(doc.outerHtml())) return false
        return when (name) {
            "Coflix" -> CoflixProvider.catalogue(doc).isNotEmpty()
            "FrenchStreaming" -> FrenchStreamingProvider.catalogue(doc).isNotEmpty()
            "Animes-Sama" -> AnimesSamaProvider.catalogue(doc).isNotEmpty()
            "Anime-Sama" -> AnimeSamaProvider.catalogue(doc).isNotEmpty()
            "Anime-Ultime" -> AnimeUltimeProvider.catalogue(doc).isNotEmpty()
            "AnimeSite" -> AnimeSiteProvider.catalogue(doc).isNotEmpty()
            "Vostfree" -> VostfreeProvider.catalogue(doc).isNotEmpty()
            "Voiranime", "VoirAnime" -> VoirAnimeProvider.catalogue(doc).isNotEmpty()
            "VoirDrama" -> VoirDramaProvider.catalogue(doc).isNotEmpty()
            "Animoflix" -> AnimoflixProvider.catalogue(doc).isNotEmpty() || doc.select("a.season-card, .cat-card, #epLecteurSelect").isNotEmpty()
            "VostAnime" -> VostAnimeProvider.catalogue(doc).isNotEmpty() || doc.select(".eplister, article.bs").isNotEmpty()
            // A single-page site: its shell names it and loads its own script bundle.
            "StreamFlix" -> doc.title().contains("StreamFlix", true) && doc.select("script[src*=/assets/index-]").isNotEmpty()
            // A single-page site: its title and its application bundle, the catalogue comes from api.<host>.
            "Purstream" -> doc.title().contains("Purstream", true) && doc.select("script[type=module][src*=/assets/index.]").isNotEmpty()
            "AnimeKO" -> AnimeKoProvider.catalogue(doc).isNotEmpty()
            "Kidraz" -> doc.select(".showcase-card, .film-card, .trend-card").isNotEmpty()
            "MyFluneo" -> MyFluneoProvider.catalogue(doc).isNotEmpty()
            "Papadustream" -> PapaduStreamProvider.catalogue(doc).isNotEmpty()
            "BlablaStream" -> BlablaStreamProvider.catalogue(doc).isNotEmpty()
            "Wiflix" -> doc.select(".mov a[href*=-en-streaming/], .mov a[href*=film-ancien/]").isNotEmpty()
            "FrenchAnime" -> doc.select(".mov a.mov-t[href$=.html]").isNotEmpty()
            "FrenchStream" -> doc.select("section.vod-section article.vod-card a[href], .pages .short a[href]").isNotEmpty()
            "VolkaMax" -> doc.select("tbody.events tr.event a[href*=-streaming-direct]").isNotEmpty()
            // No catalogue check for this source: its own name in the page title (or site name)
            // and a real site behind it (many links of its own), not a parked domain.
            else -> brandedSite(name, doc)
        }
    }

    /** The page belongs to the source: its name in the title or og:site_name, and 10+ internal links. */
    internal fun brandedSite(name: String, doc: Document): Boolean {
        fun key(value: String) = value.lowercase().filter { it.isLetterOrDigit() }
        val brand = key(name).takeIf { it.length >= 4 } ?: return false
        val labels = listOf(doc.title(), doc.selectFirst("meta[property=og:site_name]")?.attr("content").orEmpty())
        if (labels.none { key(it).contains(brand) }) return false
        val host = doc.location().toHttpUrlOrNull()?.host ?: return false
        val internal = doc.select("a[href]").mapNotNull { it.absUrl("href").toHttpUrlOrNull() }
            .filter { it.host == host && it.encodedPath.length > 1 }.map { it.encodedPath }.distinct()
        return internal.size >= 10
    }

    sealed class Reach {
        data class Ok(val address: String) : Reach()
        data class NeedsValidation(val address: String) : Reach()
        data class Unreachable(val reason: String) : Reach()
    }

    /**
     * For an address the user chose: a public HTTPS site that answers (a challenge page counts:
     * the user validates it in « Ouvrir le site »). Redirects are followed to the final address.
     */
    suspend fun reach(address: String): Reach = withContext(Dispatchers.IO) {
        val base = address.trim().toHttpUrlOrNull()
            ?: return@withContext Reach.Unreachable("Adresse invalide")
        if (base.scheme != "https" || base.username.isNotEmpty() || base.password.isNotEmpty())
            return@withContext Reach.Unreachable("Une adresse https:// est nécessaire")
        val upstream = NetworkClient.extractor
        val client = upstream.newBuilder().dns(object : okhttp3.Dns {
            override fun lookup(hostname: String) = upstream.dns.lookup(hostname).also { addresses ->
                if (addresses.isEmpty() || addresses.any { !publicAddress(it) }) throw java.net.UnknownHostException("Adresse non publique")
            }
        }).apply { interceptors().remove(com.streamflixreborn.streamflix.utils.SourceAddresses.interceptor) }
            .callTimeout(12, java.util.concurrent.TimeUnit.SECONDS).build()
        try {
            client.newCall(Request.Builder().url(base).header("User-Agent", TvSamaAnimeProvider.USER_AGENT)
                .header("Accept", "text/html").build()).execute().use { response ->
                val final = response.request.url
                if (final.scheme != "https") return@use Reach.Unreachable("Le site redirige vers une adresse non sécurisée")
                val root = final.newBuilder().encodedPath(base.encodedPath.ifBlank { "/" }).query(null).fragment(null).build().toString()
                when {
                    response.code in listOf(401, 403, 429, 503) -> Reach.NeedsValidation(root)
                    !response.isSuccessful -> Reach.Unreachable("Le site répond ${response.code}")
                    else -> {
                        val html = response.body?.source()?.let { input -> input.request(65_536); input.buffer.clone().readUtf8(minOf(input.buffer.size, 65_536)) }.orEmpty()
                        if (SourceWebSession.protectedPage(html)) Reach.NeedsValidation(root) else Reach.Ok(root)
                    }
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: java.net.UnknownHostException) { Reach.Unreachable("Domaine introuvable") }
        catch (e: java.io.IOException) { Reach.Unreachable("Le site ne répond pas") }
    }

    internal fun portalTarget(doc: Document): String? {
        if (!doc.title().contains("Flemmix", true)) return null
        val script = doc.select("script").joinToString("\n") { it.data() }
        val match = Regex("""var\s+([\w$]+)\s*=\s*atob\(["']([A-Za-z0-9+/=]+)["']\)""").find(script)
        val payload = if (doc.selectFirst("a#_btn") != null && match != null &&
            Regex("""window\.location\.replace\(\s*${Regex.escape(match.groupValues[1])}\s*\)""").containsMatchIn(script)) match.groupValues[2]
        else if (doc.selectFirst("a.card-featured[onclick*=_goFlemmix]") != null &&
            Regex("""window\.location\.href\s*=\s*atob\(_SAFE_PAYLOAD\)""").containsMatchIn(script))
            Regex("""const\s+_SAFE_PAYLOAD\s*=\s*["']([A-Za-z0-9+/=]+)["']""").find(script)?.groupValues?.get(1)
        else null
        if (payload == null) return null
        return runCatching { String(java.util.Base64.getDecoder().decode(payload)).toHttpUrlOrNull() }
            .getOrNull()?.takeIf { it.scheme == "https" && it.username.isEmpty() && it.password.isEmpty() &&
                it.encodedPath == "/" && it.query == null && it.fragment == null }?.toString()
    }

    internal fun coflixPortalTargets(doc: Document): List<String> {
        if (!doc.title().contains("Coflix", true) || CoflixProvider.catalogue(doc).isNotEmpty()) return emptyList()
        return doc.select("a[href]").filter { it.text().contains("Adresse disponible", true) }.mapNotNull { link ->
            link.absUrl("href").toHttpUrlOrNull()?.takeIf { url -> url.isHttps &&
                url.host.removePrefix("www.").startsWith("coflix.") && url.host != "coflix.domains" &&
                url.username.isEmpty() && url.password.isEmpty() && url.encodedPath == "/" &&
                url.query == null && url.fragment == null }?.toString()
        }.distinct().take(3)
    }

    suspend fun verify(name: String, address: String): Boolean = resolve(name, address) != null

    internal fun validationHtml(input: okio.BufferedSource, name: String, address: String): String {
        var html = ""
        for (limit in listOf(16_384L, 65_536L, 262_144L, 1_000_000L)) {
            val complete = !input.request(limit)
            html = input.buffer.clone().readUtf8(minOf(input.buffer.size, limit))
            val doc = Jsoup.parse(html, address)
            if (complete || compatible(name, doc) || name == "Wiflix" && portalTarget(doc) != null ||
                name == "Coflix" && coflixPortalTargets(doc).isNotEmpty()) break
        }
        return html
    }

    suspend fun resolve(name: String, address: String): String? = resolve(name, address, followPortal = true)

    private suspend fun resolve(name: String, address: String, followPortal: Boolean): String? = withContext(Dispatchers.IO) {
        val base = address.toHttpUrlOrNull() ?: return@withContext null
        if (base.scheme != "https" || base.username.isNotEmpty() || base.password.isNotEmpty()) return@withContext null
        val path = when (name) {
            "AnimeSite" -> "series/all"
            "Anime-Sama" -> "catalogue/?type%5B%5D=Anime"
            "AnimeKO" -> "animes"
            "MyFluneo" -> "api/animes?page=1&pageSize=36"
            "WarFlix" -> "home?action=api_dispatch&endpoint=%2Fmovie%2Fpopular&page=1"
            "Frembed" -> "api/public/movies?page=1"
            else -> null
        }
        val url = if (name == "FRAnime") base.newBuilder().host("api.${base.host.removePrefix("www.")}")
            .encodedPath("/api/animes").query(null).build() else path?.let(base::resolve) ?: base
        val upstream = NetworkClient.extractor
        val client = upstream.newBuilder().dns(object : okhttp3.Dns {
            override fun lookup(hostname: String) = upstream.dns.lookup(hostname).also { addresses ->
                if (addresses.isEmpty() || addresses.any { !publicAddress(it) })
                    throw java.net.UnknownHostException("Adresse de catalogue non publique")
            }
        }).apply {
            // Validate the proposed host itself, even if it used to route to another address.
            interceptors().remove(com.streamflixreborn.streamflix.utils.SourceAddresses.interceptor)
        }.callTimeout(if (name in setOf("Wiflix", "Coflix")) 12 else 8, java.util.concurrent.TimeUnit.SECONDS).build()
        client.newCall(Request.Builder().url(url).header("Referer", if (name == "MyFluneo") base.resolve("catalog").toString() else base.toString())
            .header("User-Agent", TvSamaAnimeProvider.USER_AGENT).header("Accept", if (name in setOf("MyFluneo", "WarFlix", "FRAnime", "Frembed")) "application/json" else "text/html").build()).execute().use { response ->
            val resolved = base.newBuilder().scheme(response.request.url.scheme).host(response.request.url.host).port(response.request.url.port).build().toString()
            if (!resolved.startsWith("https://")) return@withContext null
            if (response.code in listOf(401, 403, 429)) throw SourceValidationRequired(address)
            if (!response.isSuccessful) return@withContext null
            val body = response.body ?: return@withContext null
            // A redirected binary, huge payload or empty response is not a catalogue.
            val contentType = body.contentType()?.toString().orEmpty()
            if (!contentType.contains("html", true) && name !in setOf("WarFlix", "MyFluneo", "FRAnime", "Frembed")) return@withContext null
            if (name == "FRAnime" && !contentType.contains("html", true))
                return@withContext address.takeIf { franimeCatalogue(body.charStream()) }
            val input = body.source()
            val html = if (contentType.contains("html", true)) validationHtml(input, name, response.request.url.toString())
            else {
                input.request(1_000_000)
                input.buffer.readUtf8(minOf(input.buffer.size, 1_000_000))
            }
            if (SourceWebSession.protectedPage(html)) throw SourceValidationRequired(address)
            if (name == "Frembed") return@withContext resolved.takeIf { runCatching {
                com.google.gson.JsonParser.parseString(html).asJsonObject.getAsJsonArray("movies").any {
                    it.isJsonObject && it.asJsonObject.has("tmdb") && it.asJsonObject.has("title")
                }
            }.getOrDefault(false) }
            if (name == "MyFluneo") return@withContext resolved.takeIf { runCatching {
                MyFluneoProvider.apiCatalogue(com.google.gson.JsonParser.parseString(html).asJsonObject).isNotEmpty()
            }.getOrDefault(false) }
            if (name == "WarFlix") {
                val results = runCatching { com.google.gson.JsonParser.parseString(html).asJsonObject.getAsJsonArray("results") }.getOrNull()
                return@withContext resolved.takeIf { results?.any { it.isJsonObject && it.asJsonObject.has("id") && it.asJsonObject.has("title") } == true }
            }
            val doc = Jsoup.parse(html, response.request.url.toString())
            if (name == "Coflix" && followPortal) {
                for (target in coflixPortalTargets(doc)) {
                    val replacement = try { resolve(name, target, followPortal = false) }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (e: SourceValidationRequired) { throw e }
                    catch (_: java.io.IOException) { null }
                    if (replacement != null) return@withContext replacement
                }
            }
            if (name == "Wiflix" && followPortal) portalTarget(doc)?.let { target ->
                return@withContext resolve(name, target, followPortal = false)
            }
            val valid = if (Provider.findByName(name) == null && name != "VolkaMax")
                !SourceWebSession.protectedPage(html) && doc.selectFirst("title") != null && doc.selectFirst("body") != null
            else compatible(name, doc)
            resolved.takeIf { valid }
        }
    }
}
