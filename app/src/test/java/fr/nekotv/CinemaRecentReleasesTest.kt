package fr.nekotv

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** « Au cinéma » : quelques sorties récentes populaires, films et nouvelles séries, sans surcharger. */
class CinemaRecentReleasesTest {
    private val today = LocalDate.of(2027, 1, 20)
    private fun card(title: String, tag: String, date: String, popularity: Double = 80.0, genres: List<String> = listOf("Drame"),
        language: String = "en", id: Int = title.hashCode() and 0xffff) =
        Anime(title, tag, emptyList(), if (tag == "Série") "tmdb:tv:$id" else "tmdb:$id", "https://image.tmdb.org/t/p/w342/$id.jpg",
            firstAired = date, genres = genres, popularity = popularity, provider = "TMDB", tmdbId = id, originalLanguage = language)

    @Test fun nouvellesSeriesEtFilmsRecentsAlternent() {
        val films = listOf(card("Film récent", "Film", "2027-01-02"), card("Autre film", "Film", "2026-11-30"))
        val series = listOf(card("Harry Potter", "Série", "2027-01-01", genres = listOf("Fantastique")), card("Nouvelle série", "Série", "2026-10-01"))
        assertEquals(listOf("Film récent", "Harry Potter", "Autre film", "Nouvelle série"),
            CinemaReleaseRanking.recent(films, series, today).map { it.title })
    }

    @Test fun lesTitresHorsSujetSontEcartes() {
        val films = listOf(card("Vieux film", "Film", "2025-06-01"), card("Pas encore sorti", "Film", "2027-02-10"),
            card("Obscur", "Film", "2027-01-10", popularity = 3.0), card("Déjà au cinéma", "Film", "2027-01-12"))
        val series = listOf(card("Saison 5 d'une vieille série", "Série", "2016-07-15"), card("Talk-show", "Série", "2027-01-05", genres = listOf("Talk-show")),
            card("Dessin animé jeunesse", "Série", "2027-01-05", genres = listOf("Jeunesse")), card("Téléréalité", "Série", "2027-01-05", genres = listOf("Téléréalité")),
            card("너의 그라운드", "Série", "2027-01-05", language = "ko"))
        val kept = CinemaReleaseRanking.recent(films, series, today, known = setOf(CatalogIdentity.title("Déjà au cinéma")))
        assertEquals(emptyList<String>(), kept.map { it.title })
    }

    @Test fun laSelectionResteCourte() {
        val films = (1..20).map { card("Film $it", "Film", "2027-01-0${it % 9 + 1}") }
        val series = (1..20).map { card("Série $it", "Série", "2027-01-0${it % 9 + 1}") }
        assertEquals(CinemaReleaseRanking.RECENT_LIMIT, CinemaReleaseRanking.recent(films, series, today).size)
    }

    @Test fun auCinemaPuisNouveautesPuisProchainement() {
        val rows = listOf(CinemaRow("À l'affiche", listOf(card("En salle", "Film", "2027-01-15"))),
            CinemaRow("Prochainement", listOf(card("Bientôt", "Film", "2027-03-01"))),
            CinemaRow(RECENT_RELEASES, listOf(card("Harry Potter", "Série", "2027-01-01"), card("En salle", "Film", "2027-01-15"),
                card("Film en ligne", "Film", "2027-01-08"), card("Série indienne", "Série", "2027-01-03", language = "hi"))))
        val selection = cinemaSelection(rows, today) { SuggestionGate.allows(it) }
        assertEquals(listOf("En salle", "Harry Potter", "Film en ligne", "Bientôt"), selection.films.map { it.title })
        assertEquals(mapOf(cinemaKey(selection.films[1]) to "Nouvelle série", cinemaKey(selection.films[2]) to "Nouveauté"), selection.badges)
        assertEquals("À l'affiche, nouveautés et bientôt en salle", cinemaTagline(selection))
        // Sans sorties récentes, la rangée reste celle d'avant.
        assertEquals("À l'affiche et bientôt en salle", cinemaTagline(cinemaSelection(rows.take(2), today)))
        assertTrue(cinemaTimeline(rows, today).none { it.title == "Harry Potter" })
    }
}
