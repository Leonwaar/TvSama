package fr.nekotv.torrent

import android.content.SharedPreferences

/**
 * Débit que les torrents ont réellement atteint sur cet appareil, appris lecture après lecture.
 *
 * Chaque lecture torrent note son meilleur débit soutenu (5 s). La moyenne monte vite (une bonne
 * connexion se voit dès la première lecture d'un torrent bien partagé) et descend lentement (un
 * essaim faible ne fait pas croire que la connexion a baissé). Sans mesure, on suppose 20 Mbit/s,
 * une connexion ordinaire : la première lecture corrige.
 */
internal object TorrentBandwidth {
    internal const val PREF = "torrent_rate_bps"
    const val DEFAULT_BYTES_PER_SECOND = 2_500_000L
    /** Une lecture qui n'a jamais dépassé ce débit n'apprend rien (aucun pair, arrêt immédiat). */
    private const val MIN_SAMPLE = 32_000L

    fun estimate(prefs: SharedPreferences?): Long =
        prefs?.getLong(PREF, -1L)?.takeIf { it > 0 } ?: DEFAULT_BYTES_PER_SECOND

    internal fun blend(previous: Long, peak: Long): Long = when {
        previous <= 0 -> peak
        peak > previous -> (previous + peak) / 2
        else -> (previous * 4 + peak) / 5
    }

    /** Below this many peers at once, a slow torrent is the swarm's limit, not the connection's. */
    internal const val PEERS_FOR_A_SLOWER_CONNECTION = 10

    /** Whether a reading lowers the estimate: only a well-shared torrent can show the connection is slower. */
    internal fun learns(previous: Long, peak: Long, peers: Int) = previous <= 0 || peak > previous || peers >= PEERS_FOR_A_SLOWER_CONNECTION

    fun record(prefs: SharedPreferences?, peakBytesPerSecond: Long, peers: Int = PEERS_FOR_A_SLOWER_CONNECTION) {
        prefs ?: return
        if (peakBytesPerSecond < MIN_SAMPLE) return
        val previous = prefs.getLong(PREF, -1L)
        if (!learns(previous, peakBytesPerSecond, peers)) return
        prefs.edit().putLong(PREF, blend(previous, peakBytesPerSecond)).apply()
    }
}
