package com.streamflixreborn.streamflix.utils

import com.streamflixreborn.streamflix.models.Video
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** Reads the audio languages a media file declares itself (MPEG-TS PMT or MP4 track headers). */
object MediaAudioLanguage {
    private const val TS_PACKET = 188
    private const val BLOCK = 65_536
    private val containers = setOf("trak", "mdia")

    fun isFrench(tag: String) = tag.lowercase() in setOf("fr", "fre", "fra")

    /** Languages of the audio streams in the first program map; "und" when none is declared. */
    fun transportStream(bytes: ByteArray): List<String> {
        fun at(index: Int) = bytes.getOrElse(index) { 0 }.toInt() and 255
        fun word(index: Int) = at(index) shl 8 or at(index + 1)
        var program = -1
        for (start in 0..bytes.size - TS_PACKET step TS_PACKET) {
            if (at(start) != 0x47) return emptyList()
            val end = start + TS_PACKET
            if (at(start + 1) and 0x40 == 0) continue
            val pid = word(start + 1) and 0x1fff
            val payload = start + 4 + if (at(start + 3) and 0x20 != 0) 1 + at(start + 4) else 0
            val section = payload + 1 + at(payload)
            if (section + 12 > end) continue
            if (pid == 0) program = word(section + 10) and 0x1fff
            else if (pid == program && at(section) == 2) {
                val limit = minOf(end, section + 3 + (word(section + 1) and 0xfff) - 4)
                var stream = section + 12 + (word(section + 10) and 0xfff)
                val languages = mutableListOf<String>()
                while (stream + 5 <= limit) {
                    val type = at(stream)
                    val next = stream + 5 + (word(stream + 3) and 0xfff)
                    var descriptor = stream + 5
                    var language: String? = null
                    while (descriptor + 2 <= minOf(next, limit)) {
                        if (at(descriptor) == 10 && at(descriptor + 1) >= 3 && descriptor + 5 <= limit)
                            language = String(bytes, descriptor + 2, 3, Charsets.ISO_8859_1)
                        descriptor += 2 + at(descriptor + 1)
                    }
                    if (type in setOf(0x03, 0x04, 0x0f, 0x11, 0x81, 0x87)) languages += language ?: "und"
                    stream = next
                }
                return languages
            }
        }
        return emptyList()
    }

    /** Walks the box headers only: a film's sample tables weigh several megabytes. */
    fun mp4(size: Long, read: (Long, Int) -> ByteArray): List<String> {
        val languages = mutableListOf<String>()
        var language = "und"
        fun walk(from: Long, to: Long) {
            var position = from
            var boxes = 0
            while (position + 8 <= to && boxes++ < 64) {
                val header = java.nio.ByteBuffer.wrap(read(position, 16))
                if (header.remaining() < 8) return
                val short = header.int.toLong() and 0xffffffffL
                val type = ByteArray(4).also(header::get).toString(Charsets.ISO_8859_1)
                val start = position + if (short == 1L) 16 else 8
                val length = when (short) {
                    0L -> to - position
                    1L -> if (header.remaining() >= 8) header.long else return
                    else -> short
                }
                if (length < 8) return
                when (type) {
                    "moov" -> { walk(start, position + length); return }
                    in containers -> walk(start, position + length)
                    "mdhd" -> {
                        val box = read(start, 36)
                        val offset = if (box.firstOrNull() == 1.toByte()) 32 else 20
                        if (box.size >= offset + 2) {
                            val packed = (box[offset].toInt() and 255 shl 8) or (box[offset + 1].toInt() and 255)
                            language = listOf(10, 5, 0).map { ((packed shr it and 31) + 0x60).toChar() }.joinToString("")
                        }
                    }
                    "hdlr" -> if (read(start, 12).takeLast(4).map { it.toInt().toChar() }.joinToString("") == "soun") languages += language
                }
                position += length
            }
        }
        walk(0, size)
        return languages
    }

    /** Empty when the file cannot be read as plain HLS/TS or MP4. */
    fun read(video: Video, client: OkHttpClient): List<String> {
        fun fetch(url: String, offset: Long, count: Int): Pair<ByteArray, Long> = client.newCall(Request.Builder().url(url)
            .apply { video.headers.orEmpty().forEach { (name, value) -> header(name, value) } }
            .header("Range", "bytes=$offset-${offset + count - 1}").build()).execute().use { response ->
            check(response.isSuccessful && (offset == 0L || response.code == 206)) { "Média HTTP ${response.code}" }
            val input = response.body!!.source()
            input.request(count.toLong())
            input.buffer.readByteArray(minOf(count.toLong(), input.buffer.size)) to
                (response.header("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: Long.MAX_VALUE)
        }
        if (video.source.substringBefore('?').endsWith(".m3u8", true)) {
            var address = video.source
            repeat(2) {
                val playlist = fetch(address, 0, BLOCK).first.toString(Charsets.UTF_8)
                val next = playlist.lineSequence().map(String::trim).firstOrNull { it.isNotEmpty() && !it.startsWith("#") } ?: return emptyList()
                address = address.toHttpUrl().resolve(next)?.toString() ?: return emptyList()
                if (!playlist.contains("#EXT-X-STREAM-INF")) return transportStream(fetch(address, 0, TS_PACKET * 100).first)
            }
            return emptyList()
        }
        var blockStart = -1L
        var (block, size) = fetch(video.source, 0, BLOCK).also { blockStart = 0 }
        return mp4(size) { offset, count ->
            if (offset < blockStart || offset + count > blockStart + block.size) {
                block = fetch(video.source, offset, if (size == Long.MAX_VALUE) BLOCK else minOf(BLOCK.toLong(), size - offset).toInt()).first
                blockStart = offset
            }
            val start = (offset - blockStart).toInt()
            block.copyOfRange(start, minOf(block.size, start + count))
        }
    }
}
