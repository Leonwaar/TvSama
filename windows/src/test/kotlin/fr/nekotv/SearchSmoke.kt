package fr.nekotv

import android.desktop.DesktopRuntime
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.system.exitProcess

/**
 * La vraie recherche de l'app sur le vrai réseau (lecture seule), puis la fiche d'un résultat et les
 * sources d'un épisode : args = requête [numéro du résultat à ouvrir] [saison:épisode].
 * Affiche les spéciaux rangés dans leur série, les cartes (titre, type, période, sites), les saisons
 * de la fiche dès chaque réponse partielle, puis les sources VF et VOSTFR de l'épisode.
 */
fun main(args: Array<String>): Unit = runBlocking {
    fr.nekotv.desktop.SystemTrust.install()
    DesktopRuntime.startApplication()
    val manager = StreamFlixProviderManager.getInstance()
    val query = args[0]
    val context = DesktopRuntime.application()
    SeriesCanon.prefetch(context, query)
    val raw = withTimeoutOrNull(60_000) { manager.searchAllProviders(query, "Tous") }.orEmpty()
    val (kept, links) = SeriesSpecials.fold(SeriesEditions.tidy(CatalogIdentity.merge(raw.filter { isCatalogueMatch(it, query) })), SeriesCanon::cachedFor)
    SeriesSpecials.remember(context, links)
    links.forEach { println("[spécial] ${it.film.title} (${it.film.firstAired}) → ${it.imdb} S${it.season}E${it.episode}") }
    val cards = Recommendations.rankSearchResults(kept, query)
    val homonyms = SeriesEditions.homonyms(cards)
    cards.forEachIndexed { i, c ->
        val title = if (SeriesCanon.name(c.title) in homonyms) "${c.title} (${c.year})" else c.title
        println("[carte $i] $title | ${c.tag} | ${SeriesEditions.period(c)} | ${c.firstAired} | tmdb=${c.tmdbId} | ${c.references.joinToString { "${it.provider}:${it.id.takeLast(40)}" }.take(300)}")
    }
    args.getOrNull(1)?.toIntOrNull()?.let { index ->
        val card = cards.getOrNull(index) ?: return@let
        var partials = 0
        val details = withTimeoutOrNull(90_000) {
            manager.loadDetails(card) { partial ->
                partials++
                println("[partiel $partials] saisons=${partial.episodes.map { it.seasonNumber }.distinct().sorted()}")
            }
        } ?: card
        println("[fiche] ${details.title} ${details.year} tmdb=${details.tmdbId} imdb=${details.imdbId} first=${details.firstAired}")
        details.episodes.groupBy { it.seasonNumber }.toSortedMap().forEach { (s, eps) ->
            println("[saison $s] ${eps.size} épisodes, langues=${eps.map { it.language }.distinct()} ex=${eps.take(2).joinToString { it.title.take(40) }}")
        }
        println("[références] ${details.references.joinToString { "${it.provider}:${it.tag}:${it.seasonHint}:${it.id.takeLast(60)}" }}")
        args.getOrNull(2)?.let { wanted ->
            val (season, number) = wanted.split(':').map(String::toInt)
            details.episodes.filter { it.seasonNumber == season }.sortedBy { it.number }.forEach {
                println("  [S${season}E${it.number}] ${it.title.take(50)} | ${it.language} | id=${it.id.take(70)} | aperçu=${it.poster.isNotBlank()}")
            }
            val episode = details.episodes.first { it.seasonNumber == season && it.number == number }
            println("[épisode] ${episode.title} id=${episode.id}")
            val imdb = SeriesCanon.parts(episode.id)?.first ?: details.imdbId
            imdb?.let { SeriesSpecials.film(context, it, season, number) }?.let { println("[film lié] ${it.title} refs=${it.references}") }
            for (language in listOf("VF", "VOSTFR")) {
                val sources = withTimeoutOrNull(120_000) { manager.resolveSources(details, episode, language) }.orEmpty()
                println("[sources $language] ${sources.size} : ${sources.take(8).joinToString { "${it.provider}/${it.name.take(40)}" }}")
                sources.filter { it.mimeType == "application/x-bittorrent" }.forEach {
                    println("  [torrent] ${it.quality} ${if (it.sizeBytes > 0) "${it.sizeBytes shr 20} Mo" else "taille ?"} sources=${it.seeders} clients=${it.leechers} " +
                        "tenue=${it.playability} | ${it.name.lineSequence().first().take(70)}")
                }
            }
        }
    }
    exitProcess(0)
}
