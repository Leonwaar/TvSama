package fr.nekotv.torrent

import kotlin.system.exitProcess

/**
 * Les mécanismes d'adaptation sur le vrai réseau : extensions de torrents (collection Stremio
 * et sondage), trackers communautaires, wiki FMHY lu depuis GitHub. Lecture seule de pages publiques.
 */
fun main() {
    val context = android.desktop.DesktopRuntime.application()
    val prefs = context.getSharedPreferences("tvsama_settings", 0)
    val fetch = { url: String ->
        runCatching {
            StremioManifestParser.client.newCall(okhttp3.Request.Builder().url(url).header("User-Agent", "TvSama/1.0").build())
                .execute().use { if (it.isSuccessful) it.body?.string()?.take(2_000_000) else null }
        }.getOrNull()
    }
    StremioAddons.maintain(prefs, fetch)
    val health = StremioAddons.load(prefs)
    health.forEach { (url, h) -> println("[extensions] $url ok=${h.okAt > 0} échecs=${h.failures} découverte=${h.discovered}") }
    println("[extensions] ordre = ${StremioAddons.order(StremioAddons.SEEDS[0], health).take(4)}")
    TrackerList.maintain(prefs, fetch)
    println("[trackers] ${TrackerList.all().size} : ${TrackerList.all().take(3)}")
    val wiki = fr.nekotv.SourceDirectory.parseWikiMarkdown(fetch(fr.nekotv.SourceDirectory.WIKI_SOURCE).orEmpty())
    wiki.forEach { println("[wiki] ${it.name} ${it.url}") }
    val ok = health.values.any { it.okAt > 0 } && TrackerList.all().size > TrackerList.BUILT_IN.size && wiki.size >= 5
    exitProcess(if (ok) 0 else 1)
}
