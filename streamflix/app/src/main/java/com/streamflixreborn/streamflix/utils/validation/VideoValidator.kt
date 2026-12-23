package com.streamflixreborn.streamflix.utils.validation

import com.streamflixreborn.streamflix.models.Video
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.util.concurrent.TimeUnit

/**
 * Conservative native-media validation. Player pages and challenge pages are never valid media.
 * The check is intentionally bounded: it validates reachability and media shape, not playback.
 */
object VideoValidator {
    private const val MIN_DIRECT_BYTES = 1_024L
    private const val MIN_PLAUSIBLE_DURATION_SECONDS = 30.0
    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(8, TimeUnit.SECONDS)
        .build()

    fun validate(server: Video.Server): ValidationResult {
        if (!SourceSecurity.isSafe(server.src)) {
            return ValidationResult(false, "Unsafe media URL")
        }
        return try {
            val head = request(server.src, head = true)
            val response = if (head.code == 405 || head.code == 501 || head.code == 403 || head.code == 400) {
                head.close()
                request(server.src, head = false)
            } else head
            response.use { checkResponse(it, server.src) }
        } catch (e: Exception) {
            ValidationResult(false, e.message ?: "Connection error")
        }
    }

    private fun request(url: String, head: Boolean): Response {
        val builder = Request.Builder().url(url)
            .header("User-Agent", "TvSama/1.0 native-media-validator")
            .header("Accept", "video/*,application/vnd.apple.mpegurl,application/dash+xml;q=0.9,*/*;q=0.1")
        if (head) builder.head() else builder.header("Range", "bytes=0-65535").get()
        return client.newCall(builder.build()).execute()
    }

    private fun checkResponse(response: Response, url: String): ValidationResult {
        if (response.code !in 200..299) {
            val reason = when (response.code) {
                401, 403, 429, 503 -> "HTTP ${response.code} blocked or rate limited"
                else -> "HTTP ${response.code}"
            }
            return ValidationResult(false, reason, blocked = response.code in setOf(401, 403, 429, 503))
        }
        val contentType = response.header("Content-Type").orEmpty().lowercase()
        val looksHls = contentType.contains("mpegurl") || url.substringBefore('?').endsWith(".m3u8", true)
        val looksDash = contentType.contains("dash+xml") || url.substringBefore('?').endsWith(".mpd", true)
        val body = if (looksHls || looksDash || contentType.isBlank() || contentType.contains("text")) {
            response.body?.source()?.peek()?.readUtf8(128 * 1024L).orEmpty()
        } else ""
        if (isChallenge(body)) return ValidationResult(false, "Challenge page", blocked = true)

        if (looksHls) return validateHls(body)
        if (looksDash) return validateDash(body)
        if (!isSupportedMimeType(contentType) && !looksLikeMedia(url)) {
            return ValidationResult(false, "Unsupported MIME: $contentType")
        }
        val length = response.header("Content-Length")?.toLongOrNull()
        if (length != null && length < MIN_DIRECT_BYTES) return ValidationResult(false, "File too small")
        return ValidationResult(true)
    }

    private fun validateHls(body: String): ValidationResult {
        if (!body.contains("#EXTM3U")) return ValidationResult(false, "Invalid HLS manifest")
        val durations = Regex("#EXTINF:([0-9.]+)").findAll(body).map { it.groupValues[1].toDoubleOrNull() ?: 0.0 }.toList()
        if (durations.isNotEmpty() && durations.sum() < MIN_PLAUSIBLE_DURATION_SECONDS) {
            return ValidationResult(false, "HLS duration too short")
        }
        return ValidationResult(true)
    }

    private fun validateDash(body: String): ValidationResult {
        if (!Regex("<MPD\\b", RegexOption.IGNORE_CASE).containsMatchIn(body)) {
            return ValidationResult(false, "Invalid DASH manifest")
        }
        val duration = Regex("mediaPresentationDuration=\"PT([0-9.]+)S\"", RegexOption.IGNORE_CASE)
            .find(body)?.groupValues?.get(1)?.toDoubleOrNull()
        if (duration != null && duration < MIN_PLAUSIBLE_DURATION_SECONDS) {
            return ValidationResult(false, "DASH duration too short")
        }
        return ValidationResult(true)
    }

    private fun isChallenge(body: String): Boolean = Regex(
        "(?is)(captcha|cloudflare|verify you are human|checking your browser|access denied)"
    ).containsMatchIn(body)

    private fun looksLikeMedia(url: String): Boolean = Regex(
        "(?i)\\.(mp4|webm|mkv|mov|m4v|ts)(?:[?#]|$)"
    ).containsMatchIn(url)

    private fun isSupportedMimeType(mime: String): Boolean = listOf(
        "application/x-mpegurl", "application/vnd.apple.mpegurl", "application/dash+xml",
        "video/mp4", "video/webm", "video/x-matroska", "video/quicktime", "video/mp2t",
        "application/octet-stream"
    ).any(mime::contains)

    data class ValidationResult(
        val isValid: Boolean,
        val reason: String? = null,
        val blocked: Boolean = false
    )
}
