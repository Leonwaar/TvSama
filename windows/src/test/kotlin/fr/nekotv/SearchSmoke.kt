package fr.nekotv

import android.desktop.DesktopRuntime
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.system.exitProcess

/**
 * La vraie recherche de l'app, puis la fiche d'un résultat : args = requête [numéro du résultat à ouvrir].
 * Affiche les cartes (titre, type, année, sites), puis les saisons et le nombre d'épisodes de la fiche.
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
        if (c.tag == "Film") println("[titres $i] aliases=${c.aliases.take(6)} loc=${c.localizedTitles} orig=${c.originalLanguage}")
        println("[carte $i] $title | ${c.tag} | ${SeriesEditions.period(c)} | ${c.firstAired} | tmdb=${c.tmdbId} | ${c.references.joinToString { "${it.provider}:${it.id.takeLast(40)}" }.take(300)}")
    }
    args.getOrNull(1)?.toIntOrNull()?.let { index ->
        val card = cards.getOrNull(index) ?: return@let
        println("[canon] cachedFor=${SeriesCanon.cachedFor(card)?.imdb} forSeries=${SeriesCanon.forSeries(context, card)?.imdb} year=${CatalogIdentity.effectiveYear(card)} title=${card.title}")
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
            val episode = details.episodes.first { it.seasonNumber == season && it.number == number }
            println("[épisode] ${episode.title} id=${episode.id}")
            val film = SeriesSpecials.film(context, "tt0436992", season, number)
            println("[film lié] ${film?.title} refs=${film?.references}")
            if (film != null) {
                val direct = withTimeoutOrNull(120_000) { manager.resolveSources(film, null, "VF") }.orEmpty()
                println("[film direct VF] ${direct.size} : ${direct.take(5).joinToString { "${it.provider}/${it.name.take(30)}" }}")
            }
            for (language in listOf("VF", "VOSTFR")) {
                val sources = withTimeoutOrNull(120_000) { manager.resolveSources(details, episode, language) }.orEmpty()
                println("[sources $language] ${sources.size} : ${sources.take(8).joinToString { "${it.provider}/${it.name.take(40)}" }}")
            }
        }
    }
    exitProcess(0)
}
