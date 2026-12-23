package fr.nekotv

import org.junit.Assert.*
import org.junit.Test

/** IMDb's dataset becomes a compact index read by binary search. */
class ImdbRatingsTest {
    @Test fun theDatasetBecomesASortedIndexOfWellRatedTitles() {
        // IMDb sorts ids as text: tt10… comes before tt2….
        val tsv = "tconst\taverageRating\tnumVotes\n" +
            "tt0111161\t9.3\t3000000\n" +
            "tt10872600\t8\t1200\n" +
            "tt0000001\t5.7\t42\n" +          // too few votes
            "tt0468569\t10.0\t2900000\n" +
            "bad line\n" +
            "tt2911666\t7.4\t650000"           // no final newline
        val index = java.io.File.createTempFile("imdb", ".bin")
        try {
            val count = index.outputStream().use { ImdbRatings.convert(tsv.byteInputStream(), it, minVotes = 100) }
            assertEquals(4, count)
            assertEquals(32L, index.length())
            java.io.RandomAccessFile(index, "r").use { file ->
                assertEquals(ImdbRatings.Rating(9.3, 3_000_000), ImdbRatings.find(file, 111161))
                assertEquals(ImdbRatings.Rating(8.0, 1200), ImdbRatings.find(file, 10872600))
                assertEquals(ImdbRatings.Rating(10.0, 2_900_000), ImdbRatings.find(file, 468569))
                assertEquals(ImdbRatings.Rating(7.4, 650_000), ImdbRatings.find(file, 2911666))
                assertNull(ImdbRatings.find(file, 1))
                assertNull(ImdbRatings.find(file, 999))
            }
        } finally { index.delete() }
    }

    @Test fun idsAndLabels() {
        assertEquals(111161, ImdbRatings.number("tt0111161"))
        assertEquals(10872600, ImdbRatings.number("tt10872600"))
        assertNull(ImdbRatings.number("nm0000001"))
        assertNull(ImdbRatings.number(null))
        assertEquals("8,1", ImdbRatings.label(ImdbRatings.Rating(8.1, 10)))
    }

    @Test fun tvmazeAndTmdbEnrichmentsAreMerged() {
        val base = Anime("Breaking Bad", "Série", emptyList(), year = 2008, description = "Synopsis du site")
        val series = base.copy(imdbId = "tt0903747", lastAired = "2013-09-29", status = "terminee", metadataUrl = "https://www.tvmaze.com/shows/169")
        val tmdb = base.copy(tmdbId = 1396, imdbId = "tt0903747", genres = listOf("Drame", "Crime"), firstAired = "2008-01-20",
            lastAired = "2013-09-29", status = "terminee", metadataUrl = "https://www.themoviedb.org/tv/1396", originalLanguage = "en")
        val merged = mergeEnrichments(base, series, tmdb)
        assertEquals(listOf("Drame", "Crime"), merged.genres)
        assertEquals(1396, merged.tmdbId)
        assertEquals("2008-01-20", merged.firstAired)
        assertEquals("TVmaze garde ce qu'il a changé", "https://www.tvmaze.com/shows/169", merged.metadataUrl)
        assertEquals("Synopsis du site", merged.description)
        assertEquals("en", merged.originalLanguage)
    }

    @Test fun aSiteBlurbIsNotASynopsis() {
        assertEquals("", SynopsisResolver.clean("Voir Inception Film Complet En Ligne,✓ Regardez vos films en ligne en version French"))
        assertEquals("", SynopsisResolver.clean("Regarder Dune en streaming VF gratuit"))
        val real = "Dom Cobb est un voleur expérimenté, le meilleur dans l'art dangereux de l'extraction."
        assertEquals(real, SynopsisResolver.clean(real))
    }

    @Test fun genresStayBesideTheDateInTheirOwnText() {
        val show = Anime("Breaking Bad", "Série", emptyList(), firstAired = "2008-01-20", lastAired = "2013-09-29", status = "terminee",
            genres = listOf("Drame", "Crime", "Drame", "Thriller", "Western"))
        assertEquals("2008 – 2013", ReleaseInfoFormatter.detailPeriod(show))
        assertEquals(listOf("Drame", "Crime", "Thriller"), ReleaseInfoFormatter.detailGenres(show))
        assertEquals("2008 – 2013 · Drame · Crime · Thriller", ReleaseInfoFormatter.detailLine(show))
    }
}
