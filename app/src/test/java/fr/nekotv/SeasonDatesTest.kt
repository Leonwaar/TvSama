package fr.nekotv

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class)
class SeasonDatesTest {
    private val details = JSONObject("""{"id":1396,"seasons":[
        {"season_number":0,"air_date":"2009-02-17","episode_count":9},
        {"season_number":1,"air_date":"2008-01-20","episode_count":7},
        {"season_number":2,"air_date":"2009-03-08","episode_count":13},
        {"season_number":3,"air_date":null,"episode_count":0},
        {"season_number":6,"air_date":"2027-03-12","episode_count":0}]}""")

    @Test fun eachSeasonGetsItsYearInItsButton() {
        val dates = SeasonDates.parse(details)
        assertEquals(setOf(0, 1, 2, 6), dates.keys)
        assertEquals("Saison 1 · 2008", SeasonDates.chip(1, dates[1]))
        assertEquals("Saison 2 · 2009", SeasonDates.chip(2, dates[2]))
        assertEquals("an undated season keeps its plain name", "Saison 3", SeasonDates.chip(3, dates[3]))
        assertEquals("Épisodes spéciaux", SeasonDates.chip(0, dates[0]))
    }

    @Test fun onlyASeasonStillToComeShowsItsFullDate() {
        val today = LocalDate.of(2026, 12, 23)
        assertEquals("Sortie prévue le 12 mars 2027", SeasonDates.upcoming("2027-03-12", today))
        assertNull(SeasonDates.upcoming("2009-03-08", today))
        assertNull(SeasonDates.upcoming(null, today))
    }

    @Test fun theDatesAreKeptAWeek() {
        val dates = SeasonDates.parse(details)
        val now = 1_000_000_000L
        val stored = SeasonDates.encode(dates, now)
        assertEquals(dates, SeasonDates.decode(stored, now + 60_000))
        assertNull(SeasonDates.decode(stored, now + 8L * 24 * 60 * 60_000))
        assertNull(SeasonDates.decode(null, now))
    }
}
