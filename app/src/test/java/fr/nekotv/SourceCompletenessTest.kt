package fr.nekotv

import android.app.Application
import android.content.Context
import com.streamflixreborn.streamflix.StreamFlixApp
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.time.LocalDate

/**
 * « Digger » (TMDb 1248832, 129 min), 28/12/2026 : five sources, three of them 121–122 min long
 * (filmed in a cinema, stopped before the credits) were offered before the only complete copy.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class SourceCompletenessTest {
    private val film = 129 * 60_000L
    private fun source(provider: String, name: String, quality: String, minutes: Int, mime: String = "application/x-mpegURL") =
        VideoSource(name, "https://$provider.example/$name.m3u8", "VF", quality, provider, mimeType = mime,
            latencyMs = 100, durationMs = if (minutes > 0) minutes * 60_000L else -1, fullLengthMs = film)

    private fun manager(): StreamFlixProviderManager {
        val app = StreamFlixApp()
        ReflectionHelpers.callInstanceMethod<Void>(app, "attach",
            ReflectionHelpers.ClassParameter.from(Context::class.java, RuntimeEnvironment.getApplication()))
        StreamFlixApp::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, app)
        com.streamflixreborn.streamflix.utils.UserPreferences.setup(app)
        return StreamFlixProviderManager.getInstance()
    }

    @Test fun laCopieCompletePasseAvantLesCopiesFilmeesEnSalle() {
        val voe = source("Frembed", "Voe", "720p", 122)
        val vidara = source("Movix", "vidara", "468p", 121)
        val dood = source("Frembed2", "Dood", "Auto", 0, "video/mp4")
        val complete = source("FrenchStream", "Uqload", "1080p", 129)
        val uqload = source("Frembed3", "Uqload court", "720p", 122)
        // Coflix · Uqload VF that day: a few seconds of playlist, not the film.
        val clip = source("Coflix", "Uqload VF", "720p", 0).copy(durationMs = 45_000)
        assertTrue(clip.isClip)
        val ranked = manager().rankSources(listOf(voe, vidara, dood, complete, uqload, clip), "VF")
        assertFalse("Un extrait n'est jamais proposé comme le film", clip in ranked)
        assertEquals("La copie de 129 min d'abord", complete, ranked.first())
        assertEquals("Puis la durée inconnue", dood, ranked[1])
        assertEquals(setOf(voe, vidara, uqload), ranked.drop(2).toSet())
        // Ranked lower, but not labelled: no « Incomplète » on the cards (the details notice says why).
        for (shown in listOf(voe, complete, dood)) {
            assertFalse(sourceLabel(shown, "VF").contains("Incomplète"))
            assertFalse(playerSourceDetails(shown, shown.quality).contains("Incomplète"))
        }
    }

    @Test fun uneCopieA25ImagesParSecondeResteComplete() {
        // 129 min at 24 fps played at 25: 123.8 min.
        val pal = source("Site", "PAL", "720p", 124)
        assertEquals(0, pal.completeness())
        assertFalse(pal.isShortCopy)
        assertEquals(1, pal.copy(fullLengthMs = -1).completeness())
    }

    @Test fun unFilmEncoreAuCinemaSeulement() {
        val digger = Anime("Digger", "Film", emptyList(), firstAired = "2026-09-28", homeRelease = "2026-12-29", runtimeMinutes = 129)
        assertTrue(digger.onlyInCinemas(LocalDate.parse("2026-12-28")))
        assertTrue("Le jour de la sortie numérique, les copies ne sont pas encore là", digger.onlyInCinemas(LocalDate.parse("2026-12-29")))
        assertFalse(digger.onlyInCinemas(LocalDate.parse("2026-12-30")))
        val noDate = digger.copy(homeRelease = "")
        assertTrue(noDate.onlyInCinemas(LocalDate.parse("2026-11-15")))
        assertFalse("Sans date annoncée, seulement la fenêtre habituelle", noDate.onlyInCinemas(LocalDate.parse("2027-01-15")))
        assertFalse("Dates de sortie inconnues : rien n'est affirmé", digger.copy(homeRelease = null).onlyInCinemas(LocalDate.parse("2026-12-28")))
        assertFalse(digger.copy(tag = "Série").onlyInCinemas(LocalDate.parse("2026-12-28")))
        assertFalse("Pas encore sorti", digger.onlyInCinemas(LocalDate.parse("2026-09-01")))
    }

    @Test fun leMessageNApparaitQueSansCopieComplete() {
        val digger = Anime("Digger", "Film", emptyList(), firstAired = "2026-09-28", homeRelease = "2026-12-29", runtimeMinutes = 129)
        val today = LocalDate.parse("2026-12-28")
        val short = listOf(source("Frembed", "Voe", "720p", 122), source("Movix", "vidara", "468p", 121))
        val notice = cinemaCopyNotice(digger, short, today)
        assertNotNull(notice)
        assertTrue(notice!!, notice.startsWith("Encore au cinéma"))
        assertTrue(notice, notice.contains("29 déc."))
        val complete = source("FrenchStream", "Uqload", "1080p", 129)
        assertNotNull("Avant la sortie numérique, une copie complète est encore filmée en salle", cinemaCopyNotice(digger, short + complete, today))
        // 28/12/2026 : sortie numérique ce jour-là en Allemagne, la copie complète peut être la vraie.
        assertNull(cinemaCopyNotice(digger.copy(homeRelease = "2026-12-28"), short + complete, today))
        assertNull(cinemaCopyNotice(digger.copy(homeRelease = null), short + complete, today))
        // Out of cinemas but every measured copy is cut: still said, without a date.
        val old = digger.copy(firstAired = "2020-01-01", homeRelease = "2020-04-01")
        assertNotNull(cinemaCopyNotice(old, short, today))
        assertNull(cinemaCopyNotice(old, listOf(source("Frembed2", "Dood", "Auto", 0, "video/mp4")), today))
    }

    @Test fun uneCarteAuCinemaRetrouveLaDureeDuFilm() {
        // « Au cinéma » : la carte TMDb n'a ni durée ni dates ; la recherche des sources les a apprises.
        val card = Anime("Avengers : Doomsday", "Film", emptyList(), provider = "TMDB", tmdbId = 1003596, firstAired = "2026-12-16")
        assertEquals(-1L, filmLengthMs(FilmFacts.complete(card)))
        FilmFacts.remember(card.copy(runtimeMinutes = 165, homeRelease = ""))
        val known = FilmFacts.complete(card)
        assertEquals(165 * 60_000L, filmLengthMs(known))
        assertTrue(known.onlyInCinemas(LocalDate.parse("2026-12-28")))
        assertNotNull(cinemaCopyNotice(known, listOf(source("Frembed", "Uqload", "720p", 0, "video/mp4")), LocalDate.parse("2026-12-28")))
        assertEquals("Une série n'a pas de durée de film", -1L, filmLengthMs(card.copy(tag = "Série", runtimeMinutes = 45)))
    }

    @Test fun premiereSortieADomicileSelonTmdb() {
        val json = JSONObject("""{"results":[
            {"iso_3166_1":"FR","release_dates":[{"type":3,"release_date":"2026-09-30T00:00:00.000Z"}]},
            {"iso_3166_1":"US","release_dates":[{"type":3,"release_date":"2026-10-02T00:00:00.000Z"},{"type":4,"release_date":"2026-12-29T00:00:00.000Z"},{"type":5,"release_date":"2027-04-13T00:00:00.000Z"}]},
            {"iso_3166_1":"DE","release_dates":[{"type":4,"release_date":"2026-12-28T00:00:00.000Z"}]}]}""")
        assertEquals("2026-12-28", firstHomeRelease(json))
        assertEquals("", firstHomeRelease(JSONObject("""{"results":[{"iso_3166_1":"FR","release_dates":[{"type":3,"release_date":"2026-09-30T00:00:00.000Z"}]}]}""")))
        assertNull(firstHomeRelease(JSONObject("""{"results":[]}""")))
        assertNull(firstHomeRelease(null))
    }

    @Test fun laValidationMesureUneLonguePlaylistEnEntier() = kotlinx.coroutines.runBlocking {
        // 1 500 segments of 5 s (125 min): more than the first 64 KB read.
        val media = buildString {
            append("#EXTM3U\n#EXT-X-TARGETDURATION:5\n")
            repeat(1_500) { append("#EXTINF:5.000,\nchunk-${it.toString().padStart(4, '0')}-0123456789abcdef0123456789abcdef.ts\n") }
            append("#EXT-X-ENDLIST\n")
        }.toByteArray()
        assertTrue(media.size > 70_000)
        val master = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1000,RESOLUTION=1920x1080\nmedia.m3u8\n".toByteArray()
        val segment = ByteArray(564).apply { this[0] = 0x47; this[188] = 0x47; this[376] = 0x47 }
        val server = java.net.ServerSocket(0, 8, java.net.InetAddress.getByName("127.0.0.1"))
        val worker = kotlin.concurrent.thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = try { server.accept() } catch (_: java.net.SocketException) { break }
                socket.use {
                    val reader = it.getInputStream().bufferedReader()
                    val path = reader.readLine().orEmpty().split(' ').getOrNull(1)
                    while (!reader.readLine().isNullOrBlank()) { }
                    val bytes = when (path) { "/master.m3u8" -> master; "/media.m3u8" -> media; else -> segment }
                    try {
                        it.getOutputStream().apply {
                            write("HTTP/1.1 200 OK\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                            write(bytes); flush()
                        }
                    } catch (_: java.io.IOException) { }
                }
            }
        }
        try {
            val source = VideoSource("Uqload", "http://127.0.0.1:${server.localPort}/master.m3u8", "VF", "Auto", "Fixture")
            val verified = validateLiveSource(source, minimumVodDurationMs = 25_000)
            assertNotNull(verified)
            assertEquals(125 * 60_000L, verified!!.durationMs)
            assertEquals("1080p", verified.quality)
            assertEquals("Un direct ne relit pas sa playlist", -1L, validateLiveSource(source)!!.durationMs)
        } finally { server.close(); worker.join(1_000) }
    }
}
