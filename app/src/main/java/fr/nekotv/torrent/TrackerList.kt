package fr.nekotv.torrent

import android.content.SharedPreferences

/**
 * Trackers publics ajoutés aux torrents. Ils ferment au fil des ans : la liste communautaire
 * ngosang/trackerslist (trackers vérifiés chaque jour par ses auteurs) est relue au repos, au plus
 * une fois par semaine, et gardée sur l'appareil. La liste livrée avec la version reste en renfort ;
 * sans aucun tracker, le DHT trouve encore des pairs, plus lentement.
 */
internal object TrackerList {
    val BUILT_IN = listOf(
        "udp://tracker.opentrackr.org:1337/announce", "udp://open.stealth.si:80/announce",
        "udp://tracker.torrent.eu.org:451/announce", "udp://exodus.desync.com:6969/announce",
        "udp://open.demonii.com:1337/announce", "udp://tracker.openbittorrent.com:6969/announce",
        "udp://explodie.org:6969/announce", "udp://tracker.dler.org:6969/announce",
        "udp://open.tracker.cl:1337/announce", "udp://tracker2.dler.org:80/announce",
        "http://tracker.dler.org:6969/announce", "http://tracker.renfei.net:8080/announce")
    const val SOURCE = "https://raw.githubusercontent.com/ngosang/trackerslist/master/trackers_best.txt"
    internal const val PREF_LIST = "torrent_trackers"
    internal const val PREF_AT = "torrent_trackers_at"
    private const val MAX_FRESH = 16
    private const val WEEK = 7 * 24 * 60 * 60_000L

    @Volatile private var fresh: List<String> = emptyList()

    /** Les trackers récents d'abord (ceux qui marchent aujourd'hui), puis ceux de la version. */
    fun all(): List<String> = (fresh + BUILT_IN).distinct().take(MAX_FRESH + 4)

    @Volatile private var loaded = false

    fun load(prefs: SharedPreferences?) {
        prefs ?: return
        prefs.getString(PREF_LIST, null)?.let { fresh = parse(it) }
        loaded = true
    }

    /** Once per process, before the first magnet is built. */
    fun ensureLoaded(prefs: SharedPreferences?) { if (!loaded) load(prefs) }

    fun parse(text: String): List<String> = text.lineSequence().map { it.trim().lowercase() }
        .filter { Regex("(udp|https?)://[a-z0-9.-]+\\.[a-z][a-z0-9-]*(:\\d{1,5})?/announce").matches(it) }
        .distinct().take(MAX_FRESH).toList()

    fun maintain(prefs: SharedPreferences, fetch: (String) -> String?, now: Long = System.currentTimeMillis()) {
        load(prefs)
        val at = prefs.getLong(PREF_AT, 0)
        if (at != 0L && now - at < WEEK && now >= at) return
        val list = fetch(SOURCE)?.let(::parse) ?: return
        // Une page d'erreur ou une liste vidée ne remplace pas la précédente.
        if (list.size < 3) return
        fresh = list
        prefs.edit().putString(PREF_LIST, list.joinToString("\n")).putLong(PREF_AT, now).apply()
    }

    internal fun resetForTests() { fresh = emptyList(); loaded = false }
}
