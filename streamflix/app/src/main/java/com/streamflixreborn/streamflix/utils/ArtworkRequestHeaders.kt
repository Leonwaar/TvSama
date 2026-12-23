package com.streamflixreborn.streamflix.utils

import android.util.Base64
import okhttp3.HttpUrl
import org.json.JSONObject

object ArtworkRequestHeaders {
    private const val FRAGMENT_KEY = "sf_headers"

    private fun safeBase64Encode(bytes: ByteArray): String {
        return try {
            Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP)
        } catch (_: Throwable) {
            java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        }
    }

    private fun safeBase64Decode(encoded: String): ByteArray {
        return try {
            Base64.decode(encoded, Base64.URL_SAFE or Base64.NO_WRAP)
        } catch (_: Throwable) {
            java.util.Base64.getUrlDecoder().decode(encoded)
        }
    }

    fun withHeaders(
        url: String?,
        referer: String? = null,
        origin: String? = null,
        userAgent: String? = null,
        accept: String? = null,
        cookie: String? = null,
    ): String? {
        val imageUrl = url?.takeIf { it.isNotBlank() } ?: return null
        val map = mutableMapOf<String, String>()
        referer?.takeIf { it.isNotBlank() }?.let { map["Referer"] = it }
        origin?.takeIf { it.isNotBlank() }?.let { map["Origin"] = it }
        userAgent?.takeIf { it.isNotBlank() }?.let { map["User-Agent"] = it }
        accept?.takeIf { it.isNotBlank() }?.let { map["Accept"] = it }
        cookie?.takeIf { it.isNotBlank() }?.let { map["Cookie"] = it }
        if (map.isEmpty()) return imageUrl

        val jsonString = "{" + map.entries.joinToString(",") { "\"${it.key}\":\"${it.value.replace("\"", "\\\"")}\"" } + "}"

        val encoded = safeBase64Encode(jsonString.toByteArray(Charsets.UTF_8))
        val separator = if (imageUrl.contains("#")) "&" else "#"
        return "$imageUrl$separator$FRAGMENT_KEY=$encoded"
    }

    fun headersFor(url: HttpUrl): Map<String, String> {
        val encoded = headerPayload(url) ?: return emptyMap()
        val decoded = runCatching {
            String(safeBase64Decode(encoded), Charsets.UTF_8)
        }.getOrNull() ?: return emptyMap()
        return try {
            val json = JSONObject(decoded)
            json.keys().asSequence()
                .mapNotNull { key ->
                    json.optString(key).takeIf { it.isNotBlank() }?.let { value -> key to value }
                }
                .toMap()
        } catch (_: Throwable) {
            val map = mutableMapOf<String, String>()
            Regex("\"([^\"]+)\"\\s*:\\s*\"([^\"]+)\"").findAll(decoded).forEach { match ->
                map[match.groupValues[1]] = match.groupValues[2]
            }
            map
        }
    }

    fun stripHeaders(url: HttpUrl): HttpUrl {
        val fragment = url.fragment ?: return url
        val remaining = fragment.split("&")
            .filterNot { it.startsWith("$FRAGMENT_KEY=") }
            .joinToString("&")
            .takeIf { it.isNotBlank() }
        return url.newBuilder().fragment(remaining).build()
    }

    private fun headerPayload(url: HttpUrl): String? {
        return url.fragment
            ?.split("&")
            ?.firstOrNull { it.startsWith("$FRAGMENT_KEY=") }
            ?.substringAfter("=")
            ?.takeIf { it.isNotBlank() }
    }
}
