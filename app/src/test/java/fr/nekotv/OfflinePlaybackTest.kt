package fr.nekotv

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflinePlaybackTest {
    @Test fun downloadedFilesAreNeverJudgedLikeStreams() {
        // A finished torrent (file://) or Media3 download plays as-is: no language/duration rejection,
        // no "recherche d'un autre lecteur" online.
        assertTrue(isOfflinePlayback(VideoSource("Hors ligne", "file:///data/user/0/fr.nekotv/files/torrent_downloads/Saiki/e02.mkv", "VOSTFR", "1080p", "Torrent hors ligne")))
        assertTrue(isOfflinePlayback(VideoSource("Hors ligne", "https://cdn.example/ep.m3u8", "VF", "1080p", "Téléchargement")))
        assertTrue(isOfflinePlayback(VideoSource("Fichier", "file:///sdcard/film.mp4", "VF", "Auto", "Autre")))
        assertFalse(isOfflinePlayback(VideoSource("Lecteur", "https://cdn.example/ep.m3u8", "VOSTFR", "1080p", "Anime-Sama")))
        assertFalse(isOfflinePlayback(VideoSource("Torrent", "http://127.0.0.1:8080/stream", "VF", "1080p", "Local Torrent")))
    }

    @Test fun onlyRunningTorrentsCountAsInterruptedByAClosedApp() {
        fun job(id: String, source: String, status: String) = com.streamflixreborn.streamflix.database.entities.DownloadJob(
            id, "show", "Série", "Titre", "1080p", "VF", "", source, status, 0, "456 ko/s", null, 0, null, 0, 0, 0)
        val jobs = listOf(job("a", "Torrentio", "DOWNLOADING"), job("b", "Torrentio", "COMPLETED"),
            job("c", "Torrentio", "REMOVING"), job("d", "Anime-Sama", "DOWNLOADING"))
        org.junit.Assert.assertEquals(listOf("a"), OfflineDownloads.interruptedTorrents(jobs).map { it.id })
    }

    @Test fun briefNetworkLossRetriesTheSameSource() {
        // A phone switching Wi-Fi/4G must not discard a working source.
        assertTrue(isTransientNetworkError(androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED))
        assertTrue(isTransientNetworkError(androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT))
        assertFalse(isTransientNetworkError(androidx.media3.common.PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS))
        assertFalse(isTransientNetworkError(androidx.media3.common.PlaybackException.ERROR_CODE_DECODER_INIT_FAILED))
    }
}

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [28], application = android.app.Application::class)
class OfflineSegmentsTest {
    @Test fun skipTimecodesSurviveTheTripToDisk() {
        val saved = EpisodeSegments(IntroSegment(60_000, 150_000), IntroSegment(1_300_000, 1_390_000),
            listOf(SkipSegment("Passer le récapitulatif", IntroSegment(0, 45_000))), IntroSegment(1_395_000, 1_420_000))
        org.junit.Assert.assertEquals(saved, OfflineSegments.decode(OfflineSegments.encode(saved)))
        org.junit.Assert.assertNull(OfflineSegments.decode("pas du json"))
    }

    @Test fun subtitlesAndResumePositionStayWithTheDownload() = kotlinx.coroutines.runBlocking {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val original = java.io.File(context.cacheDir, "fr.vtt").apply { writeText("WEBVTT") }
        val source = VideoSource("Lecteur", "https://cdn.example/ep.mp4", "VOSTFR", "1080p", "Anime-Sama",
            subtitles = listOf(VideoSubtitle(android.net.Uri.fromFile(original).toString())))
        OfflineExtras.saveSubtitles(context, "-42", "Saiki", source, null)
        original.delete()
        val saved = OfflineExtras.subtitles(context, "-42").single()
        org.junit.Assert.assertEquals("fr", saved.language)
        org.junit.Assert.assertEquals("WEBVTT", java.io.File(android.net.Uri.parse(saved.url).path!!).readText())

        OfflineExtras.savePosition(context, "-42", 600_000, 1_400_000)
        org.junit.Assert.assertEquals(600_000L, OfflineExtras.position(context, "-42"))
        OfflineExtras.savePosition(context, "-42", 1_395_000, 1_400_000)
        org.junit.Assert.assertEquals(0L, OfflineExtras.position(context, "-42"))

        OfflineExtras.remove(context, "-42")
        assertTrue(OfflineExtras.subtitles(context, "-42").isEmpty())
    }
}
