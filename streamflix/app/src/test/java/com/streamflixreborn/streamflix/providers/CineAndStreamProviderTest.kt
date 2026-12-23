package com.streamflixreborn.streamflix.providers

import com.google.gson.JsonParser
import com.streamflixreborn.streamflix.extractors.Extractor
import com.streamflixreborn.streamflix.utils.MediaAudioLanguage
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer

class CineAndStreamProviderTest {
    private fun token(role: String) = "eyJhbGciOiJIUzI1NiJ9." + java.util.Base64.getUrlEncoder().withoutPadding()
        .encodeToString("""{"role":"$role"}""".toByteArray()) + ".sig"

    @Test fun readsOnlyTheVisitorAccessPublishedByTheSite() {
        assertEquals("/assets/index-BQ4X_a-1.js", CineAndStreamProvider.script("""<script type="module" src="/assets/index-BQ4X_a-1.js">"""))
        val found = CineAndStreamProvider.access("""a="https://abc1.supabase.co",b="${token("service_role")}",c="${token("anon")}"""")!!
        assertEquals("https://abc1.supabase.co", found.address)
        assertEquals(token("anon"), found.key)
        assertNull(CineAndStreamProvider.access("""a="https://abc1.supabase.co",b="${token("service_role")}""""))
    }

    @Test fun keepsFilmsWithAPlayerAndReadsIframeCode() {
        val films = CineAndStreamProvider.films(JsonParser.parseString("""[
          {"id":"1","title":"Your Name.","release_date":"2016-08-26","video_url":"https://sharecloudy.com/iframe/abc","genres":["Animation"]},
          {"id":"2","title":"Cadre","video_url":"<iframe src=\"https://uqload.cx/embed-x.html\"></iframe>","genres":null},
          {"id":"3","title":"Sans lien","video_url":"none"},{"id":"4","title":"Vide","video_url":null}]""").asJsonArray, "https://site.example/")
        assertEquals(listOf("Your Name.", "Cadre"), films.map { it.movie.title })
        assertEquals("https://site.example/movie/1", films[0].movie.id)
        assertEquals("https://uqload.cx/embed-x.html", films[1].player)
        assertEquals("Sharecloudy", CineAndStreamProvider.servers(films[0].player).single().name)
    }

    @Test fun searchIgnoresAccentsAndRejectsUnrelatedFilms() {
        assertTrue(CineAndStreamProvider.matches("Le Pôle express", "pole exp"))
        assertFalse(CineAndStreamProvider.matches("Le Pôle express", "forget me not"))
        assertFalse(CineAndStreamProvider.matches("Le Pôle express", " "))
    }

    @Test fun undeclaredOrForeignAudioIsNotOfferedAsFrench() {
        val unknown = "https://sharecloudy.com/iframe/inconnu"
        val heard = "https://sharecloudy.com/iframe/PiYNXZmZ77"
        assertTrue(CineAndStreamProvider.confirmedFrench(heard, listOf("und")))
        assertFalse(CineAndStreamProvider.confirmedFrench(heard, listOf("eng")))
        assertTrue(CineAndStreamProvider.confirmedFrench(unknown, listOf("eng", "fre")))
        for (languages in listOf(listOf("und"), listOf("eng"), emptyList()))
            assertFalse(CineAndStreamProvider.confirmedFrench(unknown, languages))
    }

    @Test fun fradovUsesTheShareCloudyPlayer() = assertEquals("ShareCloudy", Extractor.find("https://fradov.com/iframe/48e2711f")?.name)

    private fun stream(language: String?): ByteArray {
        fun packet(pid: Int, section: ByteArray) = ByteArray(188) { -1 }.also {
            byteArrayOf(0x47, (0x40 or (pid shr 8)).toByte(), pid.toByte(), 0x10, 0).copyInto(it); section.copyInto(it, 5)
        }
        fun section(id: Int, body: ByteArray) = byteArrayOf(id.toByte(), 0xb0.toByte(), (body.size + 4).toByte()) + body + ByteArray(4)
        val descriptor = language?.let { byteArrayOf(10, 4) + it.toByteArray() + 0 } ?: ByteArray(0)
        return packet(0, section(0, byteArrayOf(0, 1, 1, 0, 0, 0, 1, 0xf0.toByte(), 0))) +
            packet(0x1000, section(2, byteArrayOf(0, 1, 1, 0, 0, 0xe1.toByte(), 0, 0xf0.toByte(), 0,
                27, 0xe1.toByte(), 0, 0xf0.toByte(), 0, 15, 0xe1.toByte(), 1, 0xf0.toByte(), descriptor.size.toByte()) + descriptor))
    }

    @Test fun readsTheAudioLanguageOfATransportStream() {
        assertEquals(listOf("fre"), MediaAudioLanguage.transportStream(stream("fre")))
        assertEquals(listOf("und"), MediaAudioLanguage.transportStream(stream(null)))
        assertTrue(MediaAudioLanguage.transportStream("<html>".repeat(100).toByteArray()).isEmpty())
    }

    @Test fun readsEveryMp4AudioTrackWithoutItsSampleTables() {
        fun box(type: String, body: ByteArray) = ByteBuffer.allocate(8 + body.size).putInt(8 + body.size).put(type.toByteArray()).put(body).array()
        fun track(kind: String, language: String) = box("trak", box("tkhd", ByteArray(84)) + box("mdia",
            box("mdhd", ByteBuffer.allocate(24).putShort(20, language.fold(0) { all, c -> all shl 5 or (c.code - 0x60) }.toShort()).array()) +
                box("hdlr", ByteArray(8) + kind.toByteArray() + ByteArray(12)) + box("minf", ByteArray(100_000))))
        val file = box("ftyp", ByteArray(8)) + box("moov", box("mvhd", ByteArray(100)) + track("vide", "und") + track("soun", "fra") + track("soun", "eng"))
        var transferred = 0
        val languages = MediaAudioLanguage.mp4(file.size.toLong()) { offset, count ->
            file.copyOfRange(offset.toInt(), minOf(file.size, offset.toInt() + count)).also { transferred += it.size }
        }
        assertEquals(listOf("fra", "eng"), languages)
        assertTrue(transferred < 1_000)
    }
}
