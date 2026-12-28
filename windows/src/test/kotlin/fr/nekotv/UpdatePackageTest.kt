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
        assertTrue(UpdatePackage.isAsset("TvSama-1.24.1-windows-setup.exe", portable = false))
        assertFalse(UpdatePackage.isAsset("TvSama-1.24.1.apk", portable = false))
        assertFalse(UpdatePackage.isAsset("TvSama-1.24.1-windows-portable.zip", portable = false))
        assertFalse(UpdatePackage.isAsset("TvSama-1.24.1-windows.msi", portable = false))
        assertFalse(UpdatePackage.isAsset("TvSama.exe", portable = false))
        assertFalse(UpdatePackage.isAsset("TvSama-1.24.1-windows-portable.exe", portable = false))
    }

    @Test fun laVersionPortablePrendLeZipPortable() {
        assertTrue(UpdatePackage.isAsset("TvSama-2.0.1-windows-portable.zip", portable = true))
        assertFalse(UpdatePackage.isAsset("TvSama-2.0.1-windows-setup.exe", portable = true))
        assertFalse(UpdatePackage.isAsset("TvSama-2.0.0-windows-portable.exe", portable = true))
    }

    private fun portableZip(vararg names: String): File = File.createTempFile("portable", ".zip").apply {
        deleteOnExit()
        java.util.zip.ZipOutputStream(outputStream()).use { zip ->
            names.forEach { zip.putNextEntry(java.util.zip.ZipEntry(it)); zip.write(it.toByteArray()); zip.closeEntry() }
        }
    }

    @Test fun verifieLeZipPortable() {
        val good = arrayOf("TvSama/TvSama.exe", "TvSama/portable.txt", "TvSama/app/TvSama.cfg", "TvSama/app/a.jar")
        UpdatePackage.verifyPortableZip(portableZip(*good))
        assertFailsWith<IllegalStateException> { UpdatePackage.verifyPortableZip(portableZip("TvSama/TvSama.exe")) }
        assertFailsWith<IllegalStateException> { UpdatePackage.verifyPortableZip(portableZip(*good, "TvSama/../../evil.dll")) }
        assertFailsWith<IllegalStateException> { UpdatePackage.verifyPortableZip(File.createTempFile("pas", ".zip").apply { writeText("x") }) }
    }

    /** Mise à jour du dossier portable : l'application est remplacée, data/ et les fichiers de l'utilisateur restent. */
    @Test fun miseAJourDuDossierPortable() {
        val dir = kotlin.io.path.createTempDirectory("portable").toFile()
        File(dir, "TvSama.exe").writeText("ancienne")
        File(dir, "app").mkdirs(); File(dir, "app/vieux.jar").writeText("v"); File(dir, "app/TvSama.cfg").writeText("ancienne")
        File(dir, "data/shared_prefs").mkdirs(); File(dir, "data/shared_prefs/library.json").writeText("ma bibliothèque")
        val zip = portableZip("TvSama/TvSama.exe", "TvSama/portable.txt", "TvSama/app/TvSama.cfg", "TvSama/app/neuf.jar", "TvSama/runtime/bin/javaw.exe")
        val image = PortableUpdate.start(zip, dir, launch = false)
        assertTrue(File(image, UpdatePackage.PACKAGE_HASH).readText().matches(Regex("[0-9a-f]{64}")))
        PortableUpdate.apply(image, dir)
        kotlin.test.assertEquals("TvSama/TvSama.exe", File(dir, "TvSama.exe").readText())
        assertTrue(File(dir, "app/neuf.jar").isFile)
        assertFalse(File(dir, "app/vieux.jar").exists())
        assertTrue(File(dir, "runtime/bin/javaw.exe").isFile)
        kotlin.test.assertEquals("ma bibliothèque", File(dir, "data/shared_prefs/library.json").readText())
        assertFalse(File(dir, PortableUpdate.PREVIOUS).exists())
        dir.deleteRecursively()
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

    @Test fun remplaceL_appImageSurPlace() {
        val dir = kotlin.io.path.createTempDirectory("portable").toFile()
        val exe = File(dir, "TvSama-2.0.1-linux-x86_64.AppImage").apply { writeText("ancienne") }
        val update = File(dir, "telechargement.exe").apply { writeText("nouvelle") }
        UpdatePackage.replacePortable(update, exe, launch = false)
        kotlin.test.assertEquals("nouvelle", exe.readText())
        kotlin.test.assertEquals(setOf(exe.name, update.name), dir.list()!!.toSet())
        dir.deleteRecursively()
    }

    @Test fun laNouvelleAppImageNeDemarreQuApresLaFermetureDeLAncienne() {
        if (!File("/bin/sh").canExecute()) return
        val dir = kotlin.io.path.createTempDirectory("relance").toFile()
        try {
            val marker = File(dir, "lancée")
            val exe = File(dir, "TvSama Linux.AppImage").apply {
                writeText("#!/bin/sh\necho \"${'$'}{APPDIR:-}|${'$'}{LD_LIBRARY_PATH:-}\" > \"${marker.path}\"\n"); setExecutable(true)
            }
            val old = ProcessBuilder("sleep", "1.5").start()
            UpdatePackage.relaunchAfterExit(exe, old.pid())
            Thread.sleep(700)
            assertFalse(marker.exists(), "lancée avant la fermeture de l'ancienne version")
            old.waitFor()
            val deadline = System.currentTimeMillis() + 5_000
            while (!marker.exists() && System.currentTimeMillis() < deadline) Thread.sleep(50)
            assertTrue(marker.exists(), "jamais relancée")
        } finally { dir.deleteRecursively() }
    }

    @Test fun lEnvironnementDeLAncienneImageNePassePas() {
        val env = mutableMapOf("APPIMAGE" to "/home/u/TvSama.AppImage", "APPDIR" to "/tmp/.mount_TvSamaAb12/", "VLC_PLUGIN_PATH" to "/tmp/.mount_TvSamaAb12/vlc/plugins",
            "LD_LIBRARY_PATH" to "/tmp/.mount_TvSamaAb12/vlc:/tmp/.mount_TvSamaAb12/vlc/lib:/opt/lib", "HOME" to "/home/u")
        UpdatePackage.cleanAppImageEnvironment(env)
        kotlin.test.assertEquals(mapOf("LD_LIBRARY_PATH" to "/opt/lib", "HOME" to "/home/u"), env)
        val only = mutableMapOf("LD_LIBRARY_PATH" to "/tmp/.mount_TvSamaAb12/vlc")
        UpdatePackage.cleanAppImageEnvironment(only)
        assertTrue(only.isEmpty())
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
        UpdatePackage.verifyInstaller(exe("Inno Setup Setup Data (6.4.0)"))
        assertFailsWith<IllegalStateException> { UpdatePackage.verifyInstaller(exe()) }
        val html = File.createTempFile("page", ".exe").apply { deleteOnExit(); writeText("<!DOCTYPE html><html>Inno Setup</html>") }
        assertFailsWith<IllegalStateException> { UpdatePackage.verifyInstaller(html) }
    }

    @Test fun lInstallateurConstruitEstAccepte() {
        val built = File("build/windows").listFiles()?.firstOrNull { UpdatePackage.isAsset(it.name) } ?: return
        UpdatePackage.verifyInstaller(built)
    }

    @Test
    fun laVersionLinuxPrendL_AppImage() {
        assertTrue(UpdatePackage.isLinuxAsset("TvSama-2.0.0-linux-x86_64.AppImage"))
        assertFalse(UpdatePackage.isLinuxAsset("TvSama-2.0.0-windows-portable.exe"))
        assertFalse(UpdatePackage.isLinuxAsset("TvSama-2.0.0-linux-x86_64.AppImage.zsync"))
        assertFalse(UpdatePackage.isLinuxAsset("app-x86_64-release.apk"))
    }

    @Test
    fun uneAppImageSeReconnaitASonEnTete() {
        val dir = kotlin.io.path.createTempDirectory("appimage").toFile()
        try {
            val good = File(dir, "a.AppImage").apply { writeBytes(byteArrayOf(0x7F, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), 2, 1, 1, 0, 'A'.code.toByte(), 'I'.code.toByte(), 2, 0, 0, 0, 0, 0)) }
            UpdatePackage.verifyAppImage(good)
            val elf = File(dir, "b").apply { writeBytes(byteArrayOf(0x7F, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), 2, 1, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0)) }
            assertFailsWith<IllegalStateException> { UpdatePackage.verifyAppImage(elf) }
        } finally { dir.deleteRecursively() }
    }
}
