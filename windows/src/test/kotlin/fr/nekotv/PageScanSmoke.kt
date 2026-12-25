package fr.nekotv

import com.streamflixreborn.streamflix.providers.PlayerPageScan
import org.jsoup.Jsoup
import kotlin.system.exitProcess

/**
 * La lecture de secours des pages de lecteur sur de vraies pages publiques : arguments = pages à lire
 * (lecture seule). Affiche les lecteurs reconnus et leur langue.
 */
fun main(args: Array<String>) {
    android.desktop.DesktopRuntime.application()
    var found = 0
    for (page in args) {
        val doc = runCatching {
            Jsoup.connect(page).userAgent("Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0 Safari/537.36")
                .timeout(15_000).get()
        }.getOrElse { println("[page] $page : ${it.message}"); continue }
        val servers = PlayerPageScan.servers(doc)
        found += servers.size
        println("[page] $page : ${servers.size} lecteurs")
        servers.forEach { println("[lecteur] ${it.name} ${it.src.take(90)}") }
    }
    exitProcess(if (found > 0) 0 else 1)
}
