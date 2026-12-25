package fr.nekotv

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SeriesYearsTest {
    @Test fun aSeriesGetsTheFirstAirYearOfItsExactTitleOnly() {
        val search = JSONObject("""{"results":[
            {"name":"Tulsa King: Origins","original_name":"Tulsa King: Origins","first_air_date":"2025-01-01","popularity":90},
            {"name":"Tulsa King","original_name":"Tulsa King","first_air_date":"2022-11-13","popularity":80}]}""")
        assertEquals(2022, SeriesYears.yearIn(search, "Tulsa King"))
        assertNull("homonyme approché refusé", SeriesYears.yearIn(search, "Tulsa"))
        assertNull(SeriesYears.yearIn(JSONObject("""{"results":[{"name":"X","first_air_date":""}]}"""), "X"))
    }

    @Test fun severalDatedSeriesOfTheSameNameLendNoYear() {
        val search = JSONObject("""{"results":[
            {"name":"Doctor Who","first_air_date":"2005-03-26","popularity":106},
            {"name":"Doctor Who","first_air_date":"1963-11-23","popularity":97},
            {"name":"Doctor Who","first_air_date":"2024-05-11","popularity":18},
            {"name":"Doctor Who","first_air_date":"","popularity":0.1}]}""")
        assertNull(SeriesYears.yearIn(search, "Doctor Who"))
    }

    @Test fun onlySeriesWithoutAYearAreLookedUp() {
        assertTrue(SeriesYears.needs(Anime("Tulsa King", "Série", emptyList(), "t")))
        assertFalse(SeriesYears.needs(Anime("Tulsa King", "Série", emptyList(), "t", year = 2022)))
        assertFalse("les films ont déjà une année", SeriesYears.needs(Anime("Heat", "Film", emptyList(), "h")))
    }
}
