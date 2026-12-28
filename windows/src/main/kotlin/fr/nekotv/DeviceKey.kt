package fr.nekotv

import android.content.Context
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Sur PC, l'identifiant de la machine : /etc/machine-id sous Linux, MachineGuid sous Windows. Il
 * reste quand TvSama est désinstallé puis réinstallé (installateur, zip portable ou AppImage) ;
 * une réinstallation du système en tire un nouveau. Jamais envoyé tel quel : voir [UsageStats.stableId].
 * Lu une fois, au premier message (hors interface).
 */
internal object DeviceKey {
    private val value: String? by lazy { runCatching { if (android.desktop.Paths.isWindows()) machineGuid() else machineId() }.getOrNull() }

    fun raw(@Suppress("UNUSED_PARAMETER") context: Context): String? = value

    private fun machineId(): String? = listOf("/etc/machine-id", "/var/lib/dbus/machine-id")
        .firstNotNullOfOrNull { path -> File(path).takeIf { it.canRead() }?.readText()?.trim()?.lowercase()?.takeIf { it.length >= 16 } }

    private fun machineGuid(): String? {
        val process = ProcessBuilder("reg", "query", "HKLM\\SOFTWARE\\Microsoft\\Cryptography", "/v", "MachineGuid", "/reg:64")
            .redirectErrorStream(true).start()
        val out = process.inputStream.bufferedReader().use { it.readText() }
        if (!process.waitFor(5, TimeUnit.SECONDS)) { process.destroyForcibly(); return null }
        return Regex("MachineGuid\\s+REG_SZ\\s+([0-9A-Fa-f-]{32,36})").find(out)?.groupValues?.get(1)?.lowercase()
    }
}
