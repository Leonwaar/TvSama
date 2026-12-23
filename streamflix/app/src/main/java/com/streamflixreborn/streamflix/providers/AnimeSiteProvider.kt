package com.streamflixreborn.streamflix.providers

import com.google.gson.*
import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.models.*
import com.streamflixreborn.streamflix.extractors.Extractor
import com.streamflixreborn.streamflix.utils.NetworkClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import org.jsoup.nodes.Document
import java.text.Normalizer

object AnimeSiteProvider : TvSamaAnimeProvider("AnimeSite", "https://animesite.fr/") {
    /** Read the site's serialized data without executing its scripts. */
    internal fun objects(doc: Document): List<JsonObject> {
        val flight = doc.select("script").mapNotNull { script ->
            val value = script.data().trim()
            if (!value.startsWith("self.__next_f.push(")) null else runCatching {
                JsonParser.parseString(value.removePrefix("self.__next_f.push(").removeSuffix(";").removeSuffix(")"))
                    .asJsonArray.get(1).asString
            }.getOrNull()
        }.joinToString("")
        val result = mutableListOf<JsonObject>()
        fun visit(value: JsonElement, depth: Int) {
            if (depth > 40) return
            when {
                value.isJsonArray -> value.asJsonArray.forEach { visit(it, depth + 1) }
                value.isJsonObject -> { result += value.asJsonObject; value.asJsonObject.entrySet().forEach { visit(it.value, depth + 1) } }
            }
        }
        // Flight text records use byte lengths and can contain newlines or run into the next record.
        val bytes = flight.toByteArray(Charsets.UTF_8)
        var offset = 0
        while (offset < bytes.size) {
            val colon = (offset until bytes.size).firstOrNull { bytes[it] == ':'.code.toByte() } ?: break
            if (colon + 1 >= bytes.size) break
            if (bytes[colon + 1] == 'T'.code.toByte()) {
                val comma = (colon + 2 until bytes.size).firstOrNull { bytes[it] == ','.code.toByte() } ?: break
                val size = String(bytes, colon + 2, comma - colon - 2, Charsets.UTF_8).toIntOrNull(16) ?: break
                if (size < 0 || size > bytes.size - comma - 1) break
                offset = comma + 1 + size
            } else {
                val end = (colon + 1 until bytes.size).firstOrNull { bytes[it] == '\n'.code.toByte() } ?: bytes.size
                val payload = String(bytes, colon + 1, end - colon - 1, Charsets.UTF_8)
                if (payload.startsWith("[") || payload.startsWith("{"))
                    runCatching { JsonParser.parseString(payload) }.getOrNull()?.let { visit(it, 0) }
                offset = end + 1
            }
        }
        return result
    }
    private fun JsonObject.text(key: String) = get(key)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
    private fun slug(value: JsonObject): String {
        val title = Normalizer.normalize(value.text("title"), Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")
            .lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
        return "${value.text("id").toLong() * 336}-$title"
    }
    private fun cards(items: Iterable<JsonObject>): List<TvShow> = items.filter {
        it.has("image") && it.text("id").toLongOrNull() != null && it.text("title").isNotBlank() &&
            // Adult/hentai anime are valid catalogue entries; playback still requires an
            // explicitly confirmed VF/VOSTFR track in TvSamaPlayer.
            true
    }.map { item -> TvShow(absolute(slug(item)), item.text("title"),
        poster = item.get("image")?.takeIf { it.isJsonObject }?.asJsonObject?.text("poster")) }.distinctBy { it.id }
    internal fun catalogue(doc: Document): List<TvShow> = cards(objects(doc))
    internal fun catalogue(data: JsonArray): List<TvShow> = cards(data.mapNotNull { value -> value.takeIf { it.isJsonObject }?.asJsonObject })

    override suspend fun getTvShows(page: Int): List<TvShow> = withContext(Dispatchers.IO) {
        val address = "${baseUrl}api/medias?allSeries=1&page=$page"
        val request = Request.Builder().url(address).header("User-Agent", USER_AGENT)
            .header("Accept", "application/json").header("Referer", "${baseUrl}series/all").build()
        NetworkClient.default.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "AnimeSite : catalogue HTTP ${response.code}" }
            val data = JsonParser.parseString(response.body?.string().orEmpty())
            check(data.isJsonArray) { "AnimeSite : catalogue invalide" }
            catalogue(data.asJsonArray)
        }
    }
    override suspend fun search(query: String, page: Int): List<AppAdapter.Item> =
        if (page == 1) catalogue(document("${baseUrl}search/${query(query).replace("+", "%20")}")) else emptyList()
    override suspend fun getTvShow(id: String): TvShow {
        val doc = document(id)
        val number = id.substringAfterLast('/').substringBefore('-').toLongOrNull()?.div(336)
        val main = objects(doc).firstOrNull { it.text("id").toLongOrNull() == number && it.has("seasons") }
            ?: error("AnimeSite : saisons absentes")
        val seasons = main.getAsJsonArray("seasons").mapNotNull { entry ->
            entry.asJsonObject.text("numero").toIntOrNull()?.let { Season("$id#season=$it", it, "Saison $it") }
        }
        return details(id, doc, seasons).copy(title = main.text("title"))
    }
    internal fun episodes(doc: Document, seasonId: String): List<Episode> {
        val number = seasonId.substringAfter("#season=").toIntOrNull() ?: return emptyList()
        val page = seasonId.substringBefore('#')
        val all = objects(doc)
        val records = all.firstOrNull { it.text("seasonNumber").toIntOrNull() == number && it.get("medias")?.isJsonArray == true }?.getAsJsonArray("medias")
            ?: all.firstOrNull { it.text("numero").toIntOrNull() == number && it.get("episodes")?.isJsonArray == true }?.getAsJsonArray("episodes")
            ?: return emptyList()
        return records.mapNotNull { value ->
            val item = value.asJsonObject
            item.text("numero").toIntOrNull()?.let { episode ->
                Episode(absolute("play/${page.substringAfterLast('/')}/$number/$episode"), episode, item.text("titre").ifBlank { "Épisode $episode" })
            }
        }.distinctBy { it.id }.sortedBy { it.number }
    }
    override suspend fun getEpisodesBySeason(seasonId: String) = episodes(document(seasonId.substringBefore('#')), seasonId)
    internal fun servers(doc: Document): List<Video.Server> {
        val path = java.net.URI(doc.baseUri()).path.trimEnd('/').split('/').take(5).joinToString("/")
        return doc.select("a[href]").filter { it.text().startsWith("Lecteur ") }.mapNotNull { link ->
            val url = link.absUrl("href")
            val target = runCatching { java.net.URI(url) }.getOrNull() ?: return@mapNotNull null
            if (target.host != java.net.URI(doc.baseUri()).host || !target.path.startsWith("$path/") || target.path.substringAfterLast('/').toIntOrNull() == null) null
            else Video.Server(url, link.text(), url)
        }.distinctBy { it.src }
    }
    override suspend fun getServers(id: String, videoType: Video.Type) = servers(document(id))
    override suspend fun getVideo(server: Video.Server): Video = withContext(Dispatchers.IO) {
        val path = java.net.URI(server.src).path.trim('/').split('/')
        check(path.size == 5 && path[0] == "play") { "AnimeSite : lecteur invalide" }
        val body = JsonObject().apply {
            addProperty("idAndSlugTitle", path[1]); addProperty("seasonNumber", path[2])
            addProperty("episodeNumber", path[3]); addProperty("playerIndex", path[4].toInt())
        }
        val client = NetworkClient.extractor
        val request = Request.Builder().url("${baseUrl}api/stream/token").header("Origin", baseUrl.trimEnd('/'))
            .header("Referer", server.src).header("Sec-Fetch-Mode", "cors").header("Sec-Fetch-Dest", "empty")
            .header("Sec-Fetch-Site", "same-origin").post(body.toString().toRequestBody("application/json".toMediaType())).build()
        val token = client.newCall(request).execute().use {
            check(it.isSuccessful) { "AnimeSite : lecteur HTTP ${it.code}" }
            JsonParser.parseString(it.body?.string().orEmpty()).asJsonObject
        }
        check(token.text("status") == "ok") { "AnimeSite : lecteur indisponible" }
        val published = absolute(token.text("src"))
        check(java.net.URI(published).scheme == "https") { "AnimeSite : adresse de lecteur invalide" }
        // Follow the published signed redirect; never manufacture a host file identifier.
        val target = client.newBuilder().followRedirects(false).build().newCall(Request.Builder().url(published)
            .header("Referer", server.src).build()).execute().use { response ->
            if (response.isRedirect) response.header("Location")?.let { absolute(it, published) }
                ?: error("AnimeSite : redirection vide")
            else { check(response.isSuccessful) { "AnimeSite : HTTP ${response.code}" }; published }
        }
        check(java.net.URI(target).scheme == "https" && java.net.URI(target).userInfo == null) { "AnimeSite : adresse refusée" }
        if (token.text("kind") == "direct") Video(target, headers = mapOf("Referer" to server.src),
            type = if (token.text("isHls") == "true") "application/x-mpegURL" else null)
        else Extractor.extract(target, server)
    }
}
