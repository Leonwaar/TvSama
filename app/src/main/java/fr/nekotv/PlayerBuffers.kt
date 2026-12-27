package fr.nekotv

/**
 * Tampon de lecture (ExoPlayer) selon l'appareil. Un projecteur de 1 à 2 Go garde 30 s plafonnées
 * à 32 Mo ; un appareil de moins de 4 Go, 50 s et 64 Mo ; au-delà, 90 s et 128 Mo, pour passer les
 * hoquets d'un hébergeur sans s'arrêter. Un torrent lu en local garde plus d'avance : chaque
 * morceau demandé loin devant est réclamé aux pairs plus tôt.
 */
internal object PlayerBuffers {
    data class Plan(val minMs: Int, val maxMs: Int, val playbackMs: Int, val rebufferMs: Int, val bytes: Int)

    private const val MB = 1024 * 1024

    fun plan(totalMem: Long, lowResource: Boolean, torrent: Boolean): Plan = when {
        lowResource -> Plan(12_000, 30_000, 1_500, 3_000, 32 * MB)
        totalMem in 1 until 4L * 1024 * MB -> Plan(20_000, if (torrent) 60_000 else 50_000, 2_000, 4_000, 64 * MB)
        else -> Plan(30_000, if (torrent) 120_000 else 90_000, 2_000, 4_000, 128 * MB)
    }

    fun totalMemory(context: android.content.Context): Long = runCatching {
        val info = android.app.ActivityManager.MemoryInfo()
        (context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(info)
        info.totalMem
    }.getOrDefault(0L)
}
