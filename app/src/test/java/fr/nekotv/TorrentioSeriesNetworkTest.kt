package fr.nekotv

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class TorrentioSeriesNetworkTest {
    @Test(timeout = 120_000) fun multiSeasonSeriesEpisodeReturnsFrenchTorrents() = runBlocking {
        assumeTrue(System.getProperty("tvsama.networkAudit") == "true")
        val anime = Anime("Breaking Bad", "Série", emptyList(), "x", imdbId = "tt0903747", tmdbId = 1396)
        val ep = Episode("No Más", "", emptyList(), "e", 1, 3, "", "UNKNOWN")
        val raw = fr.nekotv.torrent.StremioManifestParser.parseSources(null, anime, ep, "VF")
        val kept = fr.nekotv.torrent.StreamQualityPicker.filterAndRank(raw, setOf("VF"))
        println("TORRENT raw=${raw.size} vf=${kept.size} first=${kept.firstOrNull()?.name?.take(80)} idx=${kept.firstOrNull()?.fileIndex}")
        assertTrue(kept.isNotEmpty())
    }

    @Test(timeout = 120_000) fun spiderManMovieReturnsTorrentioSources() = runBlocking {
        assumeTrue(System.getProperty("tvsama.networkAudit") == "true")
        val movie = Anime("Spider-Man: Across the Spider-Verse", "Film", emptyList(), "spider-man",
            imdbId = "tt9362722")
        val sources = fr.nekotv.torrent.StremioManifestParser.parseSources(null, movie, null, "VF")
        println("TORRENT Spider-Man movie=${sources.size} first=${sources.firstOrNull()?.name?.take(80)}")
        assertTrue("Torrentio n'a renvoyé aucune source pour le film", sources.isNotEmpty())
    }
}
