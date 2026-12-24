package fr.nekotv

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UpdatePackageTest {
    private val context = object : android.content.ContextWrapper(null) {}
    @Test fun choisitL_installateurWindowsDeLaRelease() {
        assertTrue(UpdatePackage.isAsset("TvSama-1.24.1-windows-setup.exe"))
        assertFalse(UpdatePackage.isAsset("TvSama-1.24.1.apk"))
        assertFalse(UpdatePackage.isAsset("TvSama-1.24.1-windows-portable.zip"))
        assertFalse(UpdatePackage.isAsset("TvSama-1.24.1-windows.msi"))
        assertFalse(UpdatePackage.isAsset("TvSama.exe"))
        assertFalse(UpdatePackage.isAsset("TvSama-1.24.1-windows-portable.exe"))
    }

    @Test fun laVersionPortablePrendL_exePortable() {
        assertTrue(UpdatePackage.isAsset("TvSama-1.24.2-windows-portable.exe", portable = true))
        assertFalse(UpdatePackage.isAsset("TvSama-1.24.2-windows-setup.exe", portable = true))
        assertFalse(UpdatePackage.isAsset("TvSama-1.24.2-windows-portable.zip", portable = true))
    }

    @Test fun l_empreinteDuPaquetInstalleEstCelleDeLaRelease() {
        val dir = kotlin.io.path.createTempDirectory("installe").toFile()
        kotlin.test.assertNull(UpdatePackage.packageFingerprint(dir))
        val hash = "f998797da512a860786d646895bde2b6a1a2a7db99fe6d423d96edb4c160a9be"
        File(dir, UpdatePackage.PACKAGE_HASH).writeText(hash.uppercase() + "\r\n")
        kotlin.test.assertEquals("sha256:$hash", UpdatePackage.packageFingerprint(dir))
        File(dir, UpdatePackage.PACKAGE_HASH).writeText("abc")
        kotlin.test.assertNull(UpdatePackage.packageFingerprint(dir))
        dir.deleteRecursively()
    }

    @Test fun remplaceL_exePortableSurPlace() {
        val dir = kotlin.io.path.createTempDirectory("portable").toFile()
        val exe = File(dir, "TvSama-1.24.1-windows-portable.exe").apply { writeText("ancienne") }
        val update = File(dir, "telechargement.exe").apply { writeText("nouvelle") }
        UpdatePackage.replacePortable(update, exe, launch = false)
        kotlin.test.assertEquals("nouvelle", exe.readText())
        kotlin.test.assertEquals(setOf(exe.name, update.name), dir.list()!!.toSet())
        dir.deleteRecursively()
    }

    private fun exe(vararg extra: String): File {
        val bytes = ByteArray(4096)
        bytes[0] = 'M'.code.toByte(); bytes[1] = 'Z'.code.toByte()
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(0x3C, 0x80)
        "PE\u0000\u0000".toByteArray(Charsets.ISO_8859_1).copyInto(bytes, 0x80)
        extra.joinToString("").toByteArray(Charsets.ISO_8859_1).copyInto(bytes, 0x200)
        return File.createTempFile("setup", ".exe").apply { deleteOnExit(); writeBytes(bytes) }
    }

    @Test fun refuseCeQuiN_estPasUnInstallateurInnoSetup() {
        UpdatePackage.verify(context, exe("Inno Setup Setup Data (6.4.0)"))
        assertFailsWith<IllegalStateException> { UpdatePackage.verify(context, exe()) }
        val html = File.createTempFile("page", ".exe").apply { deleteOnExit(); writeText("<!DOCTYPE html><html>Inno Setup</html>") }
        assertFailsWith<IllegalStateException> { UpdatePackage.verify(context, html) }
    }

    @Test fun lInstallateurConstruitEstAccepte() {
        val built = File("build/windows").listFiles()?.firstOrNull { UpdatePackage.isAsset(it.name) } ?: return
        UpdatePackage.verify(context, built)
    }
}
