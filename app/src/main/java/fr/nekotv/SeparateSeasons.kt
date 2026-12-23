package fr.nekotv

/**
 * Seasons that were released, and are indexed by IMDb and Torrentio, as a series of their own.
 * Saiki "Le retour" (Reawakened, 6 episodes) is the only Saiki season with a French dub: without
 * this entry the main card stops at season 2 and never offers a VF.
 */
internal object SeparateSeasons {
    private class Entry(val title: String, val seriesImdb: String, val season: Int, val imdb: String, val episodes: Int, val label: String)
    private val entries = listOf(
        Entry("The Disastrous Life of Saiki K.", "tt6354518", 4, "tt11163352", 6, "Le retour"))

    /** The id and season under which torrents of this season are published. */
    fun release(seriesId: String?, season: Int): Pair<String?, Int> =
        entries.firstOrNull { it.seriesImdb == seriesId && it.season == season }?.let { it.imdb to 1 } ?: (seriesId to season)

    private fun entryFor(anime: Anime): Entry? = entries.firstOrNull { entry ->
        anime.tag == "Série" && anime.imdbId != entry.imdb &&
            CatalogIdentity.title(anime.title) == CatalogIdentity.title(entry.title) && !isThatSeasonsOwnCard(anime, entry)
    }

    private fun isThatSeasonsOwnCard(anime: Anime, entry: Entry) =
        TitleAliases.seasonNumber(anime.title) == entry.season || anime.title.contains(entry.label, true) || (anime.year ?: 0) >= 2019

    /** Adds the missing season to the main card; the season's own card is left alone. */
    fun complete(anime: Anime): Anime {
        val entry = entryFor(anime)?.takeIf { e -> anime.episodes.isNotEmpty() && anime.episodes.none { it.seasonNumber == e.season } } ?: return anime
        return anime.copy(episodes = anime.episodes + (1..entry.episodes).map {
            Episode("${entry.label} · Épisode $it", "", emptyList(), "separate:${entry.imdb}:$it", it, entry.season)
        })
    }

    /** Sites rarely number this season: only one that names it may serve it, never season 1 instead. */
    fun allows(anime: Anime, season: Int, reference: MediaReference): Boolean {
        if (entryFor(anime)?.season != season) return true
        return (reference.seasonHint ?: CatalogIdentity.seasonNumber(reference.id.replace('-', ' ').replace('_', ' '), anime.title)) == season
    }
}
