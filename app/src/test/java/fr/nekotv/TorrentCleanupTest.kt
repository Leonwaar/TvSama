package fr.nekotv

import fr.nekotv.torrent.TorrentSession
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TorrentCleanupTest {
    private fun waitUntil(check: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + 3_000
        while (System.currentTimeMillis() < deadline) { if (check()) return true; Thread.sleep(20) }
        return check()
    }

    @Test fun streamedTorrentFilesAreDeletedAfterPlayback() {
        val context = RuntimeEnvironment.getApplication()
        val root = File(context.cacheDir, "torrent-cleanup-test").apply { deleteRecursively(); mkdirs() }
        // A film left behind by a session that was killed before cleaning up.
        val leftover = File(root, "watch-1/Film.mkv").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(4096)) }
        val session = TorrentSession(context, 10, root)
        val current = session.downloadDir
        File(current, "Episode.mkv").writeBytes(ByteArray(4096))
        assertTrue("les restes d'une ancienne lecture sont supprimés", waitUntil { !leftover.parentFile!!.exists() })
        assertTrue(current.exists())
        session.stopSession()
        assertTrue("la lecture finie libère son espace", waitUntil { !current.exists() })
    }

    @Test fun theDownloadQueueKeepsItsFiles() {
        val context = RuntimeEnvironment.getApplication()
        val root = File(context.cacheDir, "torrent-keep-test").apply { deleteRecursively(); mkdirs() }
        val kept = File(root, "Saison 1/E01.mkv").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(1024)) }
        val session = TorrentSession(context, 10, root, background = true)
        assertEquals(root, session.downloadDir)
        session.stopSession()
        Thread.sleep(200)
        assertTrue("un téléchargement hors ligne n'est jamais effacé", kept.exists())
    }
}
