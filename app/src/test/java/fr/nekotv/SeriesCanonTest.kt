package fr.nekotv

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Séries homonymes (Doctor Who 1963, 2005, 2024) : saisons complètes d'un bloc avec leurs années,
 * spéciaux rangés dans la série plutôt qu'en films, cartes qui ne disent pas quelle série elles sont
 * retirées de la recherche.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SeriesCanonTest {
    private val context get() = RuntimeEnvironment.getApplication()

    private val search = """{"metas":[
        {"id":"tt0436992","imdb_id":"tt0436992","type":"series","name":"Doctor Who","releaseInfo":"2005–2022"},
        {"id":"tt0056751","imdb_id":"tt0056751","type":"series","name":"Doctor Who","releaseInfo":"1963–1989"},
        {"id":"tt31433814","imdb_id":"tt31433814","type":"series","name":"Doctor Who","releaseInfo":"2023–2025"},
        {"id":"tt0211167","imdb_id":"tt0211167","type":"series","name":"Doctor Who Confidential","releaseInfo":"2005–2011"}]}"""

    private fun video(season: Int, episode: Int, name: String, date: String) =
        """{"season":$season,"episode":$episode,"name":"$name","released":"${date}T00:00:00.000Z","id":"tt0436992:$season:$episode"}"""
    private val meta = """{"meta":{"imdb_id":"tt0436992","name":"Doctor Who","releaseInfo":"2005–2022","videos":[
        ${video(1, 1, "Rose", "2005-03-26")}, ${video(1, 2, "The End of the World", "2005-04-02")},
        ${video(2, 1, "New Earth", "2006-04-15")}, ${video(2, 2, "Tooth and Claw", "2006-04-22")},
        ${video(0, 83, "The Day of the Doctor", "2013-11-23")}, ${video(0, 92, "The Afterparty", "2013-11-23")},
        ${video(0, 142, "Last Christmas", "2014-12-25")}, ${video(0, 143, "Doctor Who Extra: Last Christmas", "2014-12-25")},
        ${video(0, 149, "The Return of Doctor Mysterio", "2016-12-25")},
        ${video(8, 1, "Deep Breath", "2014-08-23")},
        ${video(14, 1, "Pas encore sorti", "2099-01-01")}]}}"""
    private val fetch: (String) -> String? = { url -> if ("/catalog/" in url) search else if ("tt0436992" in url) meta else null }
    private val entry get() = SeriesCanon.parseMeta(meta)!!

    private fun episode(season: Int, number: Int, language: String = "VF") =
        Episode("Épisode $number $language", "", emptyList(), "site:$season:$number:$language", number, season, "", language)

    @Test fun theOfficialListGivesEverySeasonAndItsFirstAirDate() {
        assertEquals(2005 to 2022, SeriesCanon.years("2005–2022"))
        assertEquals(2023 to null, SeriesCanon.years("2023-"))
        assertEquals("2005-03-26", entry.seasonDates[1])
        assertEquals("2006-04-15", entry.seasonDates[2])
        assertEquals("2013-11-23", entry.seasonDates[0])
    }

    @Test fun aHomonymIsChosenByItsYearNeverByPopularity() {
        val candidates = SeriesCanon.parseSearch(search)
        assertEquals("tt0436992", SeriesCanon.choose(candidates, "Doctor Who", 2005)?.imdb)
        assertEquals("tt31433814", SeriesCanon.choose(candidates, "Doctor Who", 2024)?.imdb)
        assertEquals("l'année ajoutée par un site ne gêne pas", "tt0436992", SeriesCanon.choose(candidates, "Doctor Who 2005", 2005)?.imdb)
        assertNull("sans année, trois séries possibles : aucune", SeriesCanon.choose(candidates, "Doctor Who", null))
        assertNull(SeriesCanon.choose(candidates, "Doctor Who", 1999))
    }

    @Test fun everySeasonAndTheSpecialsShowAtOnceWhenTheSiteNumbersLikeTheList() {
        val site = Anime("Doctor Who", "Série", listOf(episode(1, 1), episode(1, 2), episode(1, 1, "VOSTFR")), "s", year = 2005)
        val done = SeriesCanon.complete(site, entry, today = "2026-12-25")
        assertEquals(listOf(0, 1, 2, 8), done.episodes.map { it.seasonNumber }.distinct())
        assertEquals("tt0436992", done.imdbId)
        assertEquals("les épisodes des sites restent", 3, done.episodes.count { it.seasonNumber == 1 })
        val special = done.episodes.first { it.seasonNumber == 0 && it.number == 83 }
        assertEquals("The Day of the Doctor", special.title)
        assertEquals(Triple("tt0436992", 0, 83), SeriesCanon.parts(special.id))
        assertTrue("un épisode pas encore diffusé n'est pas proposé", done.episodes.none { it.seasonNumber == 14 })
    }

    @Test fun anEpisodeASitePublishedWithoutAStillGetsTheListOne() {
        val still = "https://episodes.metahub.space/tt0436992/1/2/w780.jpg"
        val listed = SeriesCanon.parseMeta(meta.replace(""""name":"The End of the World",""", """"name":"The End of the World","thumbnail":"$still","""))!!
        val own = episode(1, 1).copy(poster = "https://site/own.jpg")
        val site = Anime("Doctor Who", "Série", listOf(own, episode(1, 2), episode(1, 2, "VOSTFR")), "s", year = 2005)
        val done = SeriesCanon.complete(site, listed, today = "2026-12-25")
        assertEquals("l'image du site reste", own.poster, done.episodes.first { it.id == own.id }.poster)
        assertEquals(listOf(still, still), done.episodes.filter { it.seasonNumber == 1 && it.number == 2 }.map { it.poster })
    }

    @Test fun aSiteThatCountsFromTheFirstEpisodeKeepsItsOwnSeasons() {
        val absolute = Anime("Doctor Who", "Série", (1..40).map { episode(1, it) }, "s", year = 2005)
        assertEquals(absolute, SeriesCanon.complete(absolute, entry))
        val unknownSeason = Anime("Doctor Who", "Série", listOf(episode(30, 1)), "s", year = 2005)
        assertEquals(unknownSeason, SeriesCanon.complete(unknownSeason, entry))
    }

    @Test fun specialsNumberedByASiteAreNeverMixedWithTheList() {
        val site = Anime("Doctor Who", "Série", listOf(episode(1, 1), episode(0, 1)), "s", year = 2005)
        val done = SeriesCanon.complete(site, entry, today = "2026-12-25")
        assertEquals(listOf(1), done.episodes.filter { it.seasonNumber == 0 }.map { it.number })
    }

    @Test fun aSeriesCardWithoutIdIsFoundByNameAndYear() = kotlinx.coroutines.runBlocking {
        val card = Anime("Doctor Who", "Série", emptyList(), "s", year = 2005)
        assertEquals("tt0436992", SeriesCanon.forSeries(context, card, fetch)?.imdb)
        assertEquals("tt0436992", SeriesCanon.cachedFor(card)?.imdb)
        assertNull("homonyme sans année : aucune liste", SeriesCanon.forSeries(context, card.copy(year = null), fetch))
    }

    private val series2005 = Anime("Doctor Who", "Série", emptyList(), "s", year = 2005, imdbId = "tt0436992")
    private fun film(title: String, original: String, year: Int, date: String? = null) =
        Anime(title, "Film", emptyList(), title, provider = "Movix", year = year, aliases = listOf(title, original), firstAired = date,
            references = listOf(MediaReference("Movix", title, "Film")))

    @Test fun aSpecialPublishedAsAFilmIsFoundByItsOriginalTitle() {
        assertEquals(142, SeriesSpecials.matchFilm(film("Doctor Who : Douce nuit", "Doctor Who: Last Christmas", 2014), series2005, entry)?.episode)
        assertEquals(149, SeriesSpecials.matchFilm(film("Doctor Who - Le Retour du Docteur Mysterio", "Doctor Who: The Return of Doctor Mysterio", 2016), series2005, entry)?.episode)
        val deepBreath = SeriesSpecials.matchFilm(film("Doctor Who: Deep Breath", "Doctor Who: Deep Breath", 2014), series2005, entry)
        assertEquals(8 to 1, deepBreath?.season to deepBreath?.episode)
        assertNull("une autre année : pas cet épisode", SeriesSpecials.matchFilm(film("Doctor Who : Douce nuit", "Doctor Who: Last Christmas", 2019), series2005, entry))
        assertNull("un téléfilm sans nom d'épisode reste un film", SeriesSpecials.matchFilm(film("Doctor Who : Le Seigneur du temps", "Doctor Who", 1996), series2005, entry))
        assertNull("un film d'un autre nom n'est pas concerné", SeriesSpecials.matchFilm(film("Last Christmas", "Last Christmas", 2014), series2005, entry))
    }

    @Test fun aReleaseDayAloneIsNotEnoughWhenSeveralSpecialsCameOutThatDay() {
        assertNull(SeriesSpecials.matchFilm(film("Doctor Who : Un titre inconnu", "Doctor Who: Unknown", 2013, "2013-11-23"), series2005, entry))
        assertEquals(149, SeriesSpecials.matchFilm(film("Doctor Who : Un titre inconnu", "Doctor Who: Unknown", 2016, "2016-12-25"), series2005, entry)?.episode)
    }

    @Test fun theSpecialLeavesTheFilmsAndKeepsItsSources() {
        val special = film("Doctor Who : Douce nuit", "Doctor Who: Last Christmas", 2014)
        val other = film("Doctor Who : Le Seigneur du temps", "Doctor Who", 1996)
        val (kept, links) = SeriesSpecials.fold(listOf(series2005, special, other)) { if (it.imdbId == "tt0436992") entry else null }
        assertEquals(listOf(series2005, other), kept)
        SeriesSpecials.remember(context, links)
        val remembered = SeriesSpecials.film(context, "tt0436992", 0, 142)
        assertEquals("Doctor Who : Douce nuit", remembered?.title)
        assertEquals(listOf(MediaReference("Movix", "Doctor Who : Douce nuit", "Film")), remembered?.references)
    }

    @Test fun aCardThatCannotSayWhichSeriesItIsLeavesTheSearch() {
        val stub = Anime("Doctor Who", "Série", emptyList(), "336982", provider = "Movix", tmdbId = 336982)
        val dated = listOf(series2005, Anime("Doctor Who", "Série", emptyList(), "2024", year = 2024), Anime("Doctor Who", "Série", emptyList(), "1963", year = 1963))
        val shown = SeriesEditions.tidy(dated + stub)
        assertEquals(dated, shown)
        assertEquals(setOf(SeriesCanon.name("Doctor Who")), SeriesEditions.homonyms(shown))
        val alone = Anime("Severance", "Série", emptyList(), "s")
        assertEquals("sans homonyme daté, la carte reste", listOf(alone), SeriesEditions.tidy(listOf(alone)))
        val withId = stub.copy(imdbId = "tt9999999")
        assertTrue("un identifiant IMDb dit quelle série c'est", withId in SeriesEditions.tidy(dated + withId))
    }

    @Test fun aFinishedSeriesShowsItsYearsOfBroadcast() {
        assertEquals("2005 – 2021", SeriesEditions.period(series2005.copy(lastAired = "2021-12-05")))
        assertEquals("2024", SeriesEditions.period(Anime("X", "Série", emptyList(), "x", year = 2024)))
        assertEquals("1996", SeriesEditions.period(Anime("X", "Film", emptyList(), "x", year = 1996, lastAired = "2000-01-01")))
    }

    @Test fun frembedCardsCarryTheirTmdbIdSoHomonymsStayApart() {
        assertEquals(57243, providerTmdbId("Frembed", "57243"))
        assertNull(providerTmdbId("Wiflix", "16990-doctor-who-2005.html"))
        val a = Anime("Doctor Who", "Série", emptyList(), "57243", provider = "Frembed", tmdbId = 57243)
        val b = Anime("Doctor Who", "Série", emptyList(), "239770", provider = "Frembed", tmdbId = 239770)
        assertEquals(2, CatalogIdentity.merge(listOf(a, b)).size)
    }
}
