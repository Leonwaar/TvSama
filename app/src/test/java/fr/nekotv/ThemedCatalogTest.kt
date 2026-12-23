package fr.nekotv

import android.app.Application
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class ThemedCatalogTest {
    private val now = 1_766_000_000_000L // December 2025
    private fun card(title: String, genres: List<String>, rating: Double = 7.5, votes: Int = 5000, tag: String = "Film", id: Int = title.hashCode()) =
        Anime(title, tag, emptyList(), "tmdb:$id", "p", genres = genres, rating = rating, voteCount = votes, popularity = 50.0, tmdbId = id, provider = "TMDB")

    @Test fun publishedGenreNamesMapToCanonicalKeys() {
        assertEquals(setOf(Genres.SCIFI), Genres.ofName("Science-Fiction"))
        assertEquals(setOf(Genres.COMEDY), Genres.ofName("Comédie"))
        assertEquals(setOf(Genres.HORROR), Genres.ofName("Épouvante-horreur").intersect(setOf(Genres.HORROR)))
        assertEquals(listOf(Genres.SCIFI, Genres.FANTASY), Genres.ofTmdb(10765))
    }

    @Test fun discoverQueryCombinesGenresKeywordsAndDates() {
        val path = discoverPath("movie", DiscoverFilter(genres = setOf(27, 53), withoutGenres = setOf(35), minRating = 6.5, minVotes = 400,
            yearsBack = 3, maxRuntime = 100, language = "fr"), 2, listOf(12, 34), 2025)
        assertTrue(path.startsWith("/3/discover/movie?"))
        assertTrue("genres en ET", "with_genres=27,53" in path)
        assertTrue("mots-clés en OU", "with_keywords=12|34" in path)
        assertTrue("pas de musical", "without_genres=35,10402" in path)
        assertTrue("séries jeunesse exclues", "without_genres=10762" in discoverPath("tv", DiscoverFilter(), 1, emptyList(), 2025))
        assertTrue("familial autorisé", "10751" !in discoverPath("movie", DiscoverFilter(), 1, emptyList(), 2025))
        assertTrue(Themes.all.none { it.id == "music" || Genres.MUSIC in it.mood })
        assertTrue("with_runtime.lte=100" in path && "with_original_language=fr" in path)
        assertTrue("primary_release_date.gte=2022-01-01" in path && "page=2" in path && "include_adult=false" in path)
        val tv = discoverPath("tv", DiscoverFilter(anyGenres = setOf(16, 35), toYear = 1999), 1, emptyList(), 2025)
        assertTrue("au moins un genre", "with_genres=16|35" in tv)
        assertTrue("first_air_date.lte=1999-12-31" in tv && "region" !in tv)
    }

    @Test fun discoverResultsBecomeOpenableCards() {
        val movie = discoverCard(JSONObject("""{"id":603,"title":"Matrix","original_title":"The Matrix","poster_path":"/m.jpg",
            "release_date":"1999-03-31","genre_ids":[28,878],"vote_average":8.2,"vote_count":26000,"overview":"Neo…","original_language":"en"}"""), "movie")!!
        assertEquals("Film", movie.tag); assertEquals("TMDB", movie.provider); assertEquals(603, movie.tmdbId)
        assertEquals(listOf("Action", "Science-fiction"), movie.genres); assertEquals(1999, movie.year)
        val show = discoverCard(JSONObject("""{"id":1396,"name":"Breaking Bad","poster_path":"/b.jpg","first_air_date":"2008-01-20","genre_ids":[18,80]}"""), "tv")!!
        assertEquals("Série", show.tag); assertEquals("tmdb:tv:1396", show.id)
        assertNull("sans affiche", discoverCard(JSONObject("""{"id":1,"title":"X"}"""), "movie"))
        assertNull("adulte", discoverCard(JSONObject("""{"id":2,"title":"X","poster_path":"/x.jpg","adult":true}"""), "movie"))
    }

    @Test fun eachLaunchPicksDistinctThemesAndRotates() {
        val first = ThemeRotation.pick(Themes.all, Taste.EMPTY, emptyList(), 7, seed = 1L, month = 6)
        assertEquals(7, first.size)
        assertEquals("jamais deux fois la même catégorie", first.size, first.map { it.id }.toSet().size)
        val second = ThemeRotation.pick(Themes.all, Taste.EMPTY, listOf(first.map { it.id }.toSet()), 7, seed = 2L, month = 6)
        assertTrue("la réouverture change les catégories", second.none { it in first })
        assertTrue("Noël hors saison", ThemeRotation.pick(Themes.all, Taste.EMPTY, emptyList(), 40, 3L, month = 6).none { it.id == "christmas" })
        assertTrue("Noël en décembre", ThemeRotation.pick(Themes.all, Taste.EMPTY, emptyList(), 7, 3L, month = 12).any { it.id == "christmas" })
        assertEquals("ids uniques", Themes.all.size, Themes.all.map { it.id }.toSet().size)
        assertTrue("chaque thème a un film ou une série", Themes.all.all { it.movie != null || it.tv != null })
    }

    @Test fun tasteFollowsWhatTheViewerWatches() {
        val events = List(4) { TasteProfile.Event("Horreur $it", listOf(Genres.HORROR), "Film", 2020, "en", "WATCH", now - it * 86_400_000L) } +
            TasteProfile.Event("Comédie", listOf(Genres.COMEDY), "Film", 2020, "fr", "CLICK", now - 200 * 86_400_000L)
        val taste = Taste.from(events, now)
        assertTrue(taste.affinity(setOf(Genres.HORROR)) > taste.affinity(setOf(Genres.COMEDY)) * 5)
        assertTrue(taste.strength > .5)
        val horror = card("Peur", listOf("Horreur"), rating = 7.0, votes = 2000)
        val comedy = card("Rire", listOf("Comédie"), rating = 7.0, votes = 2000)
        assertTrue(ThemeRanker.score(horror, taste, 1) > ThemeRanker.score(comedy, taste, 1))
        assertTrue("profil vide : neutre", Taste.from(emptyList(), now).affinity(setOf(Genres.HORROR)) == 0.0)
    }

    @Test fun tonightPicksCrowdPleasersAcrossGenres() {
        val pool = List(10) { card("Action $it", listOf("Action"), id = it) } + List(3) { card("Drame $it", listOf("Drame"), id = 100 + it) } +
            card("Obscur", listOf("Drame"), rating = 8.5, votes = 40, id = 999) + card("Moyen", listOf("Comédie"), rating = 6.0, id = 998)
        val picks = ThemeRanker.tonight(pool, Taste.EMPTY, 7)
        assertTrue("peu de votes exclus", picks.none { it.title == "Obscur" })
        assertTrue("note moyenne exclue", picks.none { it.title == "Moyen" })
        assertTrue("au plus 3 par genre", picks.count { "Action" in it.genres } <= 3)
        assertEquals(3, picks.count { "Drame" in it.genres })
    }

    @Test fun mixCombinesAmbiencesAndFormats() {
        val horror = Themes.byId("horror")!!; val lovers = Themes.byId("lovers")!!; val binge = Themes.byId("binge")!!
        val (movie, tv) = MixSelection(listOf(horror, lovers)).filters(2025)
        assertEquals(setOf(27, 10749, 35), movie!!.genres)
        assertFalse("horreur exigée ne peut pas être exclue", 27 in movie.withoutGenres)
        assertNull("ces ambiances n'existent qu'en film", tv)
        val (loose, _) = MixSelection(listOf(horror, lovers)).filters(2025, relaxed = true)
        assertTrue(loose!!.genres.isEmpty() && loose.anyGenres.containsAll(setOf(27, 10749)))
        val recentShort = MixSelection(listOf(Themes.byId("laughs")!!), eras = setOf(MixEra.RECENT), short = true).filters(2025)
        assertEquals(2022, recentShort.first!!.fromYear); assertEquals(100, recentShort.first!!.maxRuntime); assertNull(recentShort.second)
        assertNull("série seulement → pas de film", MixSelection(listOf(binge), MixFormat.FILMS).filters(2025).first)
        assertNotNull(MixSelection(listOf(binge), MixFormat.SERIES).filters(2025).second)
        assertEquals("Soirée horreur + Films + Récent", MixSelection(listOf(horror), MixFormat.FILMS, setOf(MixEra.RECENT)).summary())
    }

    @Test fun aSeriesFromARowMatchesTheCatalogueSeries() {
        val release = Anime("Breaking Bad", "Série", emptyList(), "tmdb:tv:1396", provider = "TMDB", year = 2008)
        val series = Anime("Breaking Bad", "Série", emptyList(), "bb", provider = "Wiflix", year = 2008)
        val film = Anime("Breaking Bad", "Film", emptyList(), "bbf", provider = "Wiflix", year = 2008)
        assertEquals(listOf(series), cinemaCatalogueMatches(release, listOf(series, film)) { true })
        assertEquals(listOf(film), cinemaCatalogueMatches(release.copy(tag = "Film"), listOf(series, film)) { true })
    }

    @Test fun discoveryFeedLeansTowardsTheTaste() {
        val taste = Taste.from(List(5) { TasteProfile.Event("H$it", listOf(Genres.HORROR), "Film", 2020, null, "WATCH", now) }, now)
        val horror = Anime("Nuit sanglante", "Film", emptyList(), "a", genres = listOf("Horreur"), provider = "Wiflix", popularity = 10.0)
        val comedy = Anime("Joyeux bazar", "Film", emptyList(), "b", genres = listOf("Comédie"), provider = "Wiflix", popularity = 10.0)
        val ranked = Recommendations.rank(listOf(comedy, horror), emptyList(), emptyList(), emptyList(), now = now, taste = taste)
        assertEquals(horror, ranked.first())
    }

    @Test fun withoutTmdbThemesAreFoundInTheSitesCatalogue() {
        fun site(title: String, synopsis: String = "", genres: List<String> = emptyList(), year: Int = 2015, tag: String = "Film", rating: Double = 0.0) =
            Anime(title, tag, emptyList(), title, "p", description = synopsis, year = year, genres = genres, provider = "Wiflix", rating = rating)
        val pool = listOf(site("Conjuring", genres = listOf("Horreur")), site("La Casa", "Un braquage de la Fabrique de la monnaie"),
            site("Seven", "Un tueur en série terrorise la ville", listOf("Crime")), site("Interstellar", "Un astronaute quitte la Terre"),
            site("Mamma Mia", genres = listOf("Comédie musicale")), site("Dark", "Un voyage dans le temps", tag = "Série", year = 2017))
        val year = 2025
        assertEquals(listOf("Conjuring"), LocalThemes.matches(Themes.byId("horror")!!, pool, year).map { it.title })
        assertEquals(listOf("La Casa"), LocalThemes.matches(Themes.byId("heist")!!, pool, year).map { it.title })
        assertEquals(listOf("Seven"), LocalThemes.matches(Themes.byId("killers")!!, pool, year).map { it.title })
        assertEquals("film coréen", listOf("Parasite"), LocalThemes.matches(Themes.byId("korea")!!,
            listOf(site("Parasite").copy(originalLanguage = "ko"), site("Amélie").copy(originalLanguage = "fr")), year).map { it.title })
        assertEquals(listOf("Interstellar"), LocalThemes.matches(Themes.byId("scifi")!!, pool, year).map { it.title })
        assertEquals("série acceptée si le thème a des séries", listOf("Dark"), LocalThemes.matches(Themes.byId("time")!!, pool, year).map { it.title })
        assertTrue("pas de musical", LocalThemes.matches(Themes.byId("laughs")!!, pool, year).none { it.title == "Mamma Mia" })
        assertTrue("durée inconnue : pas de rangée courte", LocalThemes.matches(Themes.byId("short")!!, pool, year).isEmpty())
        assertTrue(LocalThemes.fits(pool[0], MixSelection(format = MixFormat.FILMS, eras = setOf(MixEra.Y2010)), year))
        assertFalse(LocalThemes.fits(pool[5], MixSelection(format = MixFormat.FILMS), year))
    }

    @Test fun animeIsLeftOutOfSuggestionsButNotWesternAnimation() {
        fun a(title: String, genres: List<String> = listOf("Animation"), lang: String? = null, provider: String = "Wiflix", tag: String = "Film") =
            Anime(title, tag, emptyList(), title, genres = genres, originalLanguage = lang, provider = provider)
        assertTrue(a("Le Voyage de Chihiro", lang = "ja").isAnimeTitle())
        assertTrue(a("Saiki Kusuo", genres = emptyList(), provider = "Anime-Sama", tag = "Série").isAnimeTitle())
        assertTrue(a("X", genres = listOf("Shonen")).isAnimeTitle())
        assertFalse("Pixar reste", a("Toy Story", lang = "en").isAnimeTitle())
        assertFalse(a("Inception", genres = listOf("Action"), lang = "en").isAnimeTitle())
        assertTrue("plus de rangée anime", Themes.byId("japan") == null)
        val pool = listOf(a("Totoro", genres = listOf("Animation", "Familial"), lang = "ja"), a("Le Monde de Nemo", genres = listOf("Animation", "Familial"), lang = "en"))
        assertTrue(ThemedCatalog(org.robolectric.RuntimeEnvironment.getApplication()).localMix(pool, MixSelection(), Taste.EMPTY).first.none { it.title == "Totoro" })
    }

    @Test fun severalErasCanBeCombined() {
        val two = MixSelection(eras = setOf(MixEra.CLASSIC, MixEra.Y2010))
        assertEquals("plages disjointes", listOf<Pair<Int?, Int?>>(null to 1989, 2010 to 2019), two.yearRanges(2025))
        assertEquals("voisines fusionnées", listOf<Pair<Int?, Int?>>(1990 to 2019),
            MixSelection(eras = setOf(MixEra.Y1990, MixEra.Y2010)).yearRanges(2025))
        assertEquals("2010 + récent sans trou", listOf<Pair<Int?, Int?>>(2010 to null), MixSelection(eras = setOf(MixEra.Y2010, MixEra.RECENT)).yearRanges(2022))
        assertEquals("Avant 1990 ou Années 2010", two.summary())
        val site = { y: Int -> Anime("T$y", "Film", emptyList(), "t$y", year = y) }
        assertTrue(LocalThemes.fits(site(1985), two, 2025)); assertTrue(LocalThemes.fits(site(2015), two, 2025))
        assertFalse(LocalThemes.fits(site(2000), two, 2025))
        assertEquals("Plot Twist", Themes.byId("twist")!!.title)
        assertTrue(MixQuality.GOOD.label.contains("7/10"))
        assertEquals("plus de filtre Excellent", listOf(MixQuality.ANY, MixQuality.GOOD), MixQuality.entries.toList())
    }

    @Test fun themesStayClassicAndIncludeAsianDramas() {
        listOf("zombies", "western", "road", "school", "survival", "music", "japan").forEach { assertNull(it, Themes.byId(it)) }
        val kdrama = Themes.byId("kdrama")!!
        assertNull("K-drama : séries", kdrama.movie)
        assertTrue("with_original_language=ko" in discoverPath("tv", kdrama.tv!!, 1, emptyList(), 2025))
        assertTrue("plusieurs langues", "with_original_language=ko|ja|zh|th" in discoverPath("tv", Themes.byId("asian")!!.tv!!, 1, emptyList(), 2025))
        assertTrue(Themes.all.any { it.title == "Romance" })
    }

    @Test fun homeRowsNeverRunOutAndNeverRepeat() {
        val specs = RowFeed.specs(Themes.all.filter { it.inSeason(6) }, seed = 1, currentYear = 2025, deeper = true).toList()
        assertTrue("bien plus que 7 rangées : ${specs.size}", specs.size > 100)
        assertEquals("aucun titre de rangée répété", specs.size, specs.map { it.theme.title }.distinct().size)
        assertEquals(specs.size, specs.map { it.theme.id to it.page }.distinct().size)
        val variant = specs.first { it.theme.id == "crime:series" }.theme
        assertEquals("Policiers : les séries", variant.title)
        assertNull("variante séries sans films", variant.movie)
        assertTrue("pas de variantes d'époque pour une catégorie déjà ciblée",
            specs.none { (it.theme.id.startsWith("kdrama:") || it.theme.id.startsWith("classics:")) && ":p" !in it.theme.id })
        val new = specs.first { it.theme.id == "laughs:new" }.theme
        assertEquals(3, new.movie!!.yearsBack)
    }

    @Test fun loosenedFilterKeepsTheThemeButAcceptsMoreTitles() {
        val kdrama = Themes.byId("kdrama")!!.tv!!
        val loose = kdrama.loosened()
        assertEquals(kdrama.genres, loose.genres)
        assertEquals("ko", loose.language)
        assertTrue(loose.minRating < kdrama.minRating && loose.minRating >= 5.5)
        assertTrue(loose.minVotes <= kdrama.minVotes)
        assertEquals(4, endlessStages(MixSelection(listOf(Themes.byId("horror")!!, Themes.byId("laughs")!!))))
        assertEquals(3, endlessStages(MixSelection(listOf(Themes.byId("horror")!!))))
        // Last stage: "Voir plus" keeps going instead of "tout vu".
        val broad = kdrama.broadened()
        assertEquals("ko", broad.language)
        assertTrue(broad.genres.isEmpty() && 18 in broad.anyGenres)
        assertTrue(broad.minVotes <= 5 && broad.minRating <= 5.0)
        val twist = Themes.byId("twist")!!.movie!!.broadened()
        assertTrue("sans genre obligatoire, les mots-clés restent ou les genres s'élargissent", twist.keywords.isEmpty() && twist.anyGenres.isNotEmpty())
    }

    @Test fun asianDramasAreLoveStoriesNotSabres() {
        val asian = Themes.byId("asian")!!
        val tvPath = discoverPath("tv", asian.tv!!, 1, listOf(9840), 2025)
        assertTrue(tvPath, "with_original_language=ko|ja|zh|th" in tvPath)
        assertTrue("pas d'action ni de guerre : $tvPath", "10759" in tvPath.substringAfter("without_genres=").substringBefore("&") &&
            "10768" in tvPath.substringAfter("without_genres=").substringBefore("&"))
        val moviePath = discoverPath("movie", asian.movie!!, 1, emptyList(), 2025)
        val without = moviePath.substringAfter("without_genres=").substringBefore("&").split(',')
        assertTrue(moviePath, listOf("28", "10752", "36").all { it in without })
        assertTrue("with_genres=10749" in moviePath)
        val year = 2025
        fun site(title: String, synopsis: String, genres: List<String>) =
            Anime(title, "Série", emptyList(), title, "p", description = synopsis, year = 2016, genres = genres, provider = "Wiflix")
        val love = site("Goblin", "Une histoire d'amour entre un immortel et une lycéenne", listOf("Romance", "Drame")).copy(originalLanguage = "ko")
        val samurai = site("Les Sept Samouraïs", "Des samouraïs défendent un village", listOf("Action", "Drame")).copy(originalLanguage = "ja")
        assertEquals(listOf("Goblin"), LocalThemes.matches(asian, listOf(love, samurai), year).map { it.title })
    }

    @Test fun scrollAndTitlesSurviveOpeningATitle() {
        val row = ScrollMemory.row("Policiers|tmdb:1")
        assertSame("même état de défilement au retour", row, ScrollMemory.row("Policiers|tmdb:1"))
        val grid = ScrollMemory.grid("Policiers") { GridMemory(listOf(Anime("A", "Film", emptyList(), "a")), exhausted = false) }
        grid.page = 3
        assertSame(grid, ScrollMemory.grid("Policiers") { error("ne doit pas recréer la grille") })
        assertEquals(3, ScrollMemory.peekGrid("Policiers")!!.page)
        ScrollMemory.closeGrid()
        assertNull(ScrollMemory.peekGrid("Policiers"))
        assertSame(MixMemory.state, MixMemory.state)
    }

    @Test fun localVariantsKeepTheirBaseThemeWords() {
        val seven = Anime("Mindhunter", "Série", emptyList(), "m", "p", description = "Deux agents traquent un tueur en série", year = 2017, provider = "Wiflix")
        val series = RowFeed.variants(Themes.byId("killers")!!, "series")!!
        assertEquals("killers:series", series.id)
        assertEquals(listOf("Mindhunter"), LocalThemes.matches(series, listOf(seven), 2025).map { it.title })
    }
}
