package fr.nekotv

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ForYouTest {
    private val now = 1_700_000_000_000L
    private fun film(title: String, rating: Double = 8.0, votes: Int = 5000, genres: List<String> = listOf("Drame"), tag: String = "Film") =
        Anime(title, tag, emptyList(), "tmdb:$title", "p", genres = genres, provider = "TMDB", rating = rating, voteCount = votes, year = 2015)

    @Test fun seedsComeFromWatchedListedAndDownloadedNotFromClicks() {
        val watched = SavedPlayback(film("Interstellar"), "e", "", position = 9_000, duration = 10_000, updatedAt = now)
        val events = listOf(
            TasteProfile.Event("Breaking Bad", listOf("drama"), "Série", 2008, "en", "DOWNLOAD", now),
            TasteProfile.Event("Juste cliqué", listOf("drama"), "Film", 2020, "en", "CLICK", now),
            TasteProfile.Event("Un anime", listOf("animation"), "Série", 2020, "ja", "WATCH", now))
        val seeds = ForYou.seeds(listOf(watched), listOf(film("Parasite")), events, now)
        assertEquals(setOf("Interstellar", "Parasite", "Breaking Bad"), seeds.map { it.title }.toSet())
        assertEquals("un film fini compte le plus", "Interstellar", seeds.first().title)
    }

    @Test fun onlyAcclaimedTitlesThatSeveralFavouritesAgreeOn() {
        val a = ForYou.Seed("Interstellar", "Film", 2014, 1, 3.0)
        val b = ForYou.Seed("Parasite", "Film", 2019, 2, 2.5)
        val shared = film("Inception", genres = listOf("Science-Fiction"))
        val pool = (1..20).map { film("Banger $it", rating = 7.6, votes = 3000, genres = listOf(listOf("Action", "Comédie", "Thriller", "Drame")[it % 4])) }
        val ranked = ForYou.rank(listOf(
            a to listOf(film("Moyen", rating = 6.1), shared, film("Déjà vu")) + pool.take(10),
            b to listOf(shared, film("Peu de votes", votes = 40)) + pool.drop(10)), known = setOf(CatalogIdentity.title("Déjà vu")))
        assertEquals("recommandé par les deux", "Inception", ranked.first().title)
        assertTrue(ranked.none { it.title in setOf("Moyen", "Peu de votes", "Déjà vu") })
        assertTrue("plusieurs genres en tête", ranked.take(6).flatMap { it.genres }.toSet().size >= 3)
    }

    @Test fun noAnimeKidsOrMusicAmongTheBangers() {
        val seed = ForYou.Seed("Heat", "Film", 1995, 3, 3.0)
        val list = listOf(film("Comédie musicale", genres = listOf("Musique")), film("Polar"),
            film("Shonen", genres = listOf("Animation")).copy(originalLanguage = "ja")) + (1..16).map { film("Film $it") }
        val ranked = ForYou.rank(listOf(seed to list), emptySet())
        assertTrue(ranked.none { it.title == "Comédie musicale" || it.title == "Shonen" })
        assertTrue(ranked.any { it.title == "Polar" })
    }

    @Test fun bangerThresholdsAndReason() {
        assertTrue(ForYou.isBanger(film("A", 7.4, 2000)))
        assertFalse(ForYou.isBanger(film("B", 7.4, 300)))
        assertTrue("les séries ont moins de votes", ForYou.isBanger(film("C", 7.6, 500, tag = "Série")))
        val seeds = listOf("Interstellar", "Breaking Bad", "Parasite", "Heat").map { ForYou.Seed(it, "Film", null, null, 1.0) }
        assertEquals("D'après Interstellar, Breaking Bad et 2 autres titres", ForYou.reason(seeds))
        assertEquals("D'après Interstellar", ForYou.reason(seeds.take(1)))
    }
}
