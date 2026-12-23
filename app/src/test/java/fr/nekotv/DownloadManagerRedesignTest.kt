package fr.nekotv

import com.streamflixreborn.streamflix.database.entities.DownloadJob
import fr.nekotv.downloads.DownloadGroups
import fr.nekotv.downloads.DownloadItem
import fr.nekotv.torrent.TorrentStorage
import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [28])
class DownloadManagerRedesignTest {
    private fun job(id: String, title: String, magnet: String? = null, localPath: String? = null, status: String = "COMPLETED",
        contentId: String = "c", season: Int = 0, episode: Int = 0) = DownloadJob(id, contentId, "Série", title, "1080p", "VOSTFR", "",
        if (magnet != null) "Torrentio" else "Anime-Sama", status, 100, "", null, 0, localPath, 0, 0, 0, magnet, 0,
        season = season, episode = episode)

    private fun src(quality: String, provider: String, seeders: Int = -1, url: String = "https://cdn.example/$quality-$provider-$seeders.mp4") =
        VideoSource("n", if (provider == "Torrentio") "magnet:?xt=urn:btih:${url.hashCode().toUInt()}" else url, "VOSTFR", quality, provider, seeders = seeders)

    @Test fun removingAPackEpisodeKeepsTheOthersAndTheLastOneFreesEverything() {
        val root = Files.createTempDirectory("tor").toFile()
        val magnet = "magnet:?xt=urn:btih:ABCDEF0123&dn=pack"
        val pack = File(root, "Saiki S1").apply { mkdirs() }
        val e1 = File(pack, "e1.mkv").apply { writeText("1") }
        val e2 = File(pack, "e2.mkv").apply { writeText("2") }
        val parts = File(root, ".abcdef0123.parts").apply { writeText("p") }
        val j1 = job("1", "S · S1E1", magnet, e1.path); val j2 = job("2", "S · S1E2", magnet, e2.path)
        TorrentStorage.delete(root, j1, listOf(j2))
        assertFalse(e1.exists()); assertTrue(e2.exists()); assertTrue(parts.exists())
        TorrentStorage.delete(root, j2, emptyList())
        assertFalse(pack.exists()); assertFalse(parts.exists())
        assertEquals(0, root.listFiles()!!.size)
    }

    @Test fun sweepRemovesWhatNoJobOwns() {
        val root = Files.createTempDirectory("tor").toFile()
        val kept = File(root, "Kept/e.mkv").apply { parentFile.mkdirs(); writeText("k") }
        File(root, "Orphan/e.mkv").apply { parentFile.mkdirs(); writeText("o") }
        File(root, "legacy-id-gone").mkdirs()
        File(root, ".deadbeef.parts").writeText("x")
        TorrentStorage.sweep(root, listOf(job("1", "t", "magnet:?xt=urn:btih:cafe", kept.path)))
        assertEquals(setOf("Kept"), root.listFiles()!!.map { it.name }.toSet())
    }

    @Test fun autoSourcePicksQualityFirstThenSpeed() {
        val pick = OfflineDownloads.chooseAutoDownloadSource(listOf(
            src("720p", "Torrentio", 300), src("1080p", "Torrentio", 3), src("1080p", "Torrentio", 80), src("1080p", "Anime-Sama")
        ), "VOSTFR", lowResource = false)!!
        assertEquals("1080p", pick.quality)
        assertEquals(80, pick.seeders)
        // 4K is skipped on small hardware that cannot decode it, preferred elsewhere.
        val withUhd = listOf(src("2160p", "Torrentio", 50), src("1080p", "Anime-Sama"))
        assertEquals("1080p", OfflineDownloads.chooseAutoDownloadSource(withUhd, "VOSTFR", lowResource = true)!!.quality)
        assertEquals("2160p", OfflineDownloads.chooseAutoDownloadSource(withUhd, "VOSTFR", lowResource = false)!!.quality)
        // Wrong version and dead swarms are never picked.
        assertNull(OfflineDownloads.chooseAutoDownloadSource(listOf(src("1080p", "Torrentio", 0), src("1080p", "X").copy(language = "VF")), "VOSTFR", false))
    }

    @Test fun seasonPackSharedByEpisodesWinsAtEqualQuality() {
        val pack = src("1080p", "Torrentio", 20, "pack")
        val single = src("1080p", "Torrentio", 40, "single")
        val episodes = listOf(listOf(pack, single), listOf(pack), listOf(pack))
        val packs = OfflineDownloads.seasonPacks(episodes)
        assertEquals(setOf(pack.url), packs)
        assertEquals(pack.url, OfflineDownloads.chooseAutoDownloadSource(episodes[0], "VOSTFR", false, packs)!!.url)
    }

    @Test fun downloadsGroupByTitleAndReadOldEpisodeTitles() {
        val items = listOf(
            DownloadItem(job("a", "Tokyo Revengers · S1E2 Épisode 2 VF", contentId = "tr"), null),
            DownloadItem(job("b", "Tokyo Revengers · S1E1 Épisode 1 VF", contentId = "tr"), null),
            DownloadItem(job("c", "Dune", contentId = "dune").copy(type = "Film"), null))
        val groups = DownloadGroups.group(items)
        val series = groups.first { it.contentId == "tr" }
        assertEquals("Tokyo Revengers", series.title)
        assertEquals(listOf("Épisode 1", "Épisode 2"), series.items.map { it.label })
        assertTrue(groups.first { it.contentId == "dune" }.isFilm)
        assertEquals("3. Le retour", DownloadGroups.episodeLabel(job("d", "Saiki · S2E3 Le retour VOSTFR")))
    }

    @Test fun episodeTitlesDropTheCatalogueVersion() {
        assertEquals("Épisode 4", episodeDisplayTitle(Episode("Épisode 4 VOSTFR", "", emptyList(), "e", 4, 1)))
        assertEquals("Le pouvoir (VF)".let { "Le pouvoir" }, episodeDisplayTitle(Episode("Le pouvoir (VF)", "", emptyList(), "e", 2, 1)))
        assertEquals("Épisode 7", episodeDisplayTitle(Episode("VOSTFR", "", emptyList(), "e", 7, 1)))
        assertEquals("Épisode 1", episodeDisplayTitle(Episode("Saiki Kusuo no nan shidou hen - 01 VOSTFR - 01", "", emptyList(), "e", 1, 4)))
        assertEquals("Vostok", episodeDisplayTitle(Episode("Vostok", "", emptyList(), "e", 1, 1)))
    }

    @Test fun otherVersionAndOfflineCopies() {
        assertEquals("VOSTFR", otherVersion("VF")); assertEquals("VF", otherVersion("VOSTFR"))
        assertTrue(isOfflineCopy(Anime("x", "Série", emptyList(), provider = "Téléchargement")))
        assertFalse(isOfflineCopy(Anime("x", "Série", emptyList(), provider = "Anime-Sama")))
    }
}
