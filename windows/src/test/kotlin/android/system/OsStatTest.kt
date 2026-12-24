package android.system

import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OsStatTest {
    @Test fun unFichierCreuxNeCompteQuePourSesDonnees() {
        val file = File(System.getProperty("java.io.tmpdir"), "tvsama-sparse-${System.nanoTime()}.bin").apply { deleteOnExit() }
        // Fichier creux, comme ceux de libtorrent (SPARSE : attribut NTFS sous Windows, implicite ailleurs).
        Files.newByteChannel(file.toPath(), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, StandardOpenOption.SPARSE).use { channel ->
            channel.write(ByteBuffer.wrap(ByteArray(64 * 1024) { 1 }))
            channel.position((8L shl 30) - 1); channel.write(ByteBuffer.wrap(byteArrayOf(1)))
        }
        val stat = Os.stat(file.path)
        assertEquals(8L shl 30, stat.st_size)
        // 8 Gio apparents, quelques dizaines de Kio écrits : le fichier ne doit pas compter 8 Gio.
        assertTrue(stat.st_blocks * 512L < 64L shl 20, "occupé : ${stat.st_blocks * 512L}")
        file.delete()
    }
}
