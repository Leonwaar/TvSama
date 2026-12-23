package fr.nekotv

import android.app.ActivityManager
import android.content.Context
import android.os.Build

/**
 * Détecte si l'appareil dispose de ressources limitées (projecteur d'entrée de gamme,
 * Android TV avec 1-2 Go de RAM, CPU faible).
 *
 * Quand un appareil est classé "low resource", le lecteur et le catalogue désactivent
 * les tâches lourdes en parallèle, allongent les délais de rafraîchissement et évitent
 * de saturer le CPU pour garder une interface fluide.
 */
object LowResourceDevice {
    @Volatile private var cached: Boolean? = null
    @Volatile private var detectedCache: Boolean? = null

    /** "Auto" (detection), "Oui" or "Non": the setting "Appareil peu puissant". */
    const val MODE_KEY = "light_mode"
    val MODES = listOf("Auto", "Oui", "Non")

    fun mode(context: Context): String =
        context.getSharedPreferences("tvsama_settings", Context.MODE_PRIVATE).getString(MODE_KEY, "Auto")?.takeIf { it in MODES } ?: "Auto"

    /** Takes effect at once for what reads it next; the source manager reads it at launch. */
    fun setMode(context: Context, mode: String) {
        context.getSharedPreferences("tvsama_settings", Context.MODE_PRIVATE).edit().putString(MODE_KEY, mode).apply()
        cached = null
    }

    fun isLowResource(context: Context): Boolean {
        cached?.let { return it }
        val result = when (mode(context)) { "Oui" -> true; "Non" -> false; else -> detected(context) }
        cached = result
        return result
    }

    /** What the hardware suggests, whatever the setting. */
    fun detected(context: Context): Boolean {
        detectedCache?.let { return it }
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        val cores = Runtime.getRuntime().availableProcessors()
        val result = classify(info.totalMem, cores, maxCpuKhz(cores), am.isLowRamDevice,
            Build.SUPPORTED_64_BIT_ABIS.isEmpty(), Build.VERSION.SDK_INT)
        detectedCache = result
        return result
    }

    /**
     * Entry-level projectors and TV boxes: "2 Go" of RAM (reported below 2.5 GB), at most four slow
     * cores (Cortex-A53/A55 class, 2 GHz or less), a 32-bit system image or Android's own low-RAM flag.
     */
    internal fun classify(totalMem: Long, cores: Int, maxCpuKhz: Long?, lowRamFlag: Boolean, only32Bit: Boolean, sdk: Int): Boolean =
        lowRamFlag || totalMem < 2_500_000_000L || cores <= 2 || sdk < Build.VERSION_CODES.P ||
            (cores <= 4 && maxCpuKhz != null && maxCpuKhz in 1..2_000_000) || (only32Bit && cores <= 4)

    private fun maxCpuKhz(cores: Int): Long? = (0 until cores).mapNotNull { cpu ->
        runCatching { java.io.File("/sys/devices/system/cpu/cpu$cpu/cpufreq/cpuinfo_max_freq").readText().trim().toLong() }.getOrNull()
    }.maxOrNull()

    /** Délai de rafraîchissement du catalogue/direct en ms (plus long sur basse config). */
    fun refreshIntervalMs(context: Context): Long = if (isLowResource(context)) 10_000 else 3_000

    /** Délai entre deux rafraîchissements de téléchargements en ms. */
    fun downloadsRefreshIntervalMs(context: Context): Long = if (isLowResource(context)) 8_000 else 2_000

    /** Nombre maximal de tâches réseau simultanées (réduit sur basse config). */
    fun maxConcurrentRequests(context: Context): Int = if (isLowResource(context)) 4 else 12

    /** Qualité minimale par défaut pour ne pas brider la qualité. */
    fun defaultMinQuality(context: Context): String = "1080p"

    /** Désactive les animations coûteuses sur basse config. */
    fun disableAnimations(context: Context): Boolean = isLowResource(context)

    /** Nombre maximal de connexions peers pour libtorrent (0 = défaut). */
    fun torrentPeerLimit(context: Context): Int = if (isLowResource(context)) 20 else 0
}
