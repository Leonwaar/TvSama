package fr.nekotv

import android.net.Uri
import android.view.View
import android.view.ViewGroup
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** A saved episode in Japanese, 60 s long, with a saved subtitle: refused as a stream, played as a file. */
@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class OfflineDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    private fun player(view: View): Player? = when (view) {
        is PlayerView -> view.player
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { player(view.getChildAt(it)) }
        else -> null
    }

    @Test fun savedTorrentPlaysWithItsSubtitlesWhateverItsAudioOrLength() {
        val video = File(context.cacheDir, "offline-jpn.mkv").apply {
            instrumentation.context.assets.open("player-fixtures/offline-jpn.mkv").use { input -> outputStream().use(input::copyTo) }
        }
        val subtitle = File(context.cacheDir, "offline.vtt").apply { writeText("WEBVTT\n\n00:00.000 --> 00:50.000\nBonjour") }
        // VF on purpose: a Japanese-only stream in VF is the strictest language rejection.
        val source = VideoSource("Hors ligne", Uri.fromFile(video).toString(), "VF", "1080p", "Torrent hors ligne",
            subtitles = listOf(VideoSubtitle(Uri.fromFile(subtitle).toString())))
        try {
            ActivityScenario.launch(PlaybackTestActivity::class.java).use { scenario ->
                scenario.onActivity {
                    it.anime.value = Anime("Saiki", "Série", emptyList(), "offline-fixture", provider = "Téléchargement")
                    it.source.value = source
                }
                var ready = false; var error = ""; var french = false
                val end = android.os.SystemClock.elapsedRealtime() + 20_000
                while (!ready && error.isEmpty() && android.os.SystemClock.elapsedRealtime() < end) {
                    scenario.onActivity { activity ->
                        error = activity.error
                        player(activity.window.decorView)?.let { current ->
                            ready = current.playbackState == Player.STATE_READY && current.playWhenReady && current.currentPosition > 1_500
                            french = current.currentTracks.groups.any { group -> group.type == C.TRACK_TYPE_TEXT &&
                                (0 until group.length).any { group.getTrackFormat(it).language == "fr" } }
                        }
                    }
                    Thread.sleep(200)
                }
                assertEquals("", error)
                assertTrue("Le fichier téléchargé ne démarre pas", ready)
                assertTrue("Sous-titres enregistrés absents", french)
            }
        } finally { video.delete(); subtitle.delete() }
    }
}
