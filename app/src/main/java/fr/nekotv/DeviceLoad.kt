package fr.nekotv

import android.app.ActivityManager
import android.content.Context
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock

/**
 * L'appareil a-t-il de la marge pour une tâche d'avance (préchargement de l'épisode suivant) ?
 * Non en mode économie d'énergie, quand la mémoire manque, ou quand l'application occupe déjà
 * l'essentiel des cœurs (mesuré entre deux appels, quelques secondes d'écart).
 */
internal object DeviceLoad {
    private var lastCpuMs = -1L
    private var lastWallMs = 0L

    @Synchronized
    fun busy(context: Context): Boolean {
        val power = runCatching { (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true }.getOrDefault(false)
        val lowMemory = runCatching {
            val info = ActivityManager.MemoryInfo()
            (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.getMemoryInfo(info)
            info.lowMemory
        }.getOrDefault(false)
        val cpu = Process.getElapsedCpuTime()
        val wall = SystemClock.elapsedRealtime()
        val previousCpu = lastCpuMs; val previousWall = lastWallMs
        lastCpuMs = cpu; lastWallMs = wall
        return overloaded(cpu - previousCpu, wall - previousWall, Runtime.getRuntime().availableProcessors(),
            power, lowMemory, measured = previousCpu >= 0 && wall - previousWall in 1_000..60_000)
    }

    /** Sans mesure récente, la réponse est « occupé » : l'appel suivant, quelques secondes après, tranchera. */
    internal fun overloaded(cpuMs: Long, wallMs: Long, cores: Int, powerSave: Boolean, lowMemory: Boolean, measured: Boolean): Boolean {
        if (powerSave || lowMemory || !measured || wallMs <= 0) return true
        return cpuMs.toDouble() / (wallMs * cores.coerceAtLeast(1)) > 0.75
    }
}
