package fr.nekotv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.time.LocalDate

class MetadataUtilsTest {

    @Test
    fun `test synopsis fallback chain`() {
        // 1. Native French
        val animeNative = Anime(title = "T1", tag = "Film", episodes = emptyList(), description = "Ceci est un synopsis français.")
        assertEquals("Ceci est un synopsis français.", SynopsisResolver.resolveOverview(animeNative).text)
        assertEquals("native", SynopsisResolver.resolveOverview(animeNative).source)

        // 2. False French (English in description)
        val animeFalseFr = Anime(title = "T2", tag = "Film", episodes = emptyList(), description = "This is an English synopsis")
        // No translation service: the original text is shown and labelled, never claimed translated.
        assertEquals("This is an English synopsis", SynopsisResolver.resolveOverview(animeFalseFr).text)
        assertEquals("original", SynopsisResolver.resolveOverview(animeFalseFr).source)
        // Text persisted by older versions loses the fake prefix, even when stacked.
        val legacy = animeFalseFr.copy(description = "Traduction automatique de : Traduction automatique de : The boy and his powers")
        assertEquals("The boy and his powers", SynopsisResolver.resolveOverview(legacy).text)
        // "un an" is French, not an English "an".
        assertEquals("native", SynopsisResolver.resolveOverview(animeFalseFr.copy(description = "Il y a un an, il est parti en Corée.")).source)

        // 3. Fallback to descriptions map (merged sources)
        val animeMerged = Anime(
            title = "T3", tag = "Film", episodes = emptyList(), 
            description = "English primary", 
            descriptions = mapOf("ProviderB" to "Synopsis français secondaire")
        )
        assertEquals("Synopsis français secondaire", SynopsisResolver.resolveOverview(animeMerged).text)
        assertEquals("native", SynopsisResolver.resolveOverview(animeMerged).source)

        // 4. No French available
        val animeEmpty = Anime(title = "T4", tag = "Film", episodes = emptyList(), description = "")
        assertEquals("", SynopsisResolver.resolveOverview(animeEmpty).text)
        assertEquals("none", SynopsisResolver.resolveOverview(animeEmpty).source)
    }

    @Test
    fun `test release info formatting`() {
        // Film
        val movie = Anime(title = "M1", tag = "Film", episodes = emptyList(), firstAired = "2024-02-14")
        assertEquals("Sortie le 14 février 2024", ReleaseInfoFormatter.formatReleaseInfo(movie))

        val movieYear = Anime(title = "M2", tag = "Film", episodes = emptyList(), firstAired = "2024")
        assertEquals("2024", ReleaseInfoFormatter.formatReleaseInfo(movieYear)) // Year-only shows just the year

        // Series - Ongoing
        val seriesOngoing = Anime(title = "S1", tag = "Série", episodes = emptyList(), firstAired = "2022-01-01", status = "en_cours")
        assertEquals("2022 – en cours", ReleaseInfoFormatter.formatReleaseInfo(seriesOngoing))

        // Series - Terminated
        val seriesTerminated = Anime(title = "S2", tag = "Série", episodes = emptyList(), firstAired = "2011-04-17", endDate = "2019-05-19", status = "terminee")
        assertEquals("Du 17 avril 2011 au 19 mai 2019", ReleaseInfoFormatter.formatReleaseInfo(seriesTerminated, "full"))
        assertEquals("2011 – 2019", ReleaseInfoFormatter.formatReleaseInfo(seriesTerminated, "compact"))

        // Series - Canceled
        val seriesCanceled = Anime(title = "S3", tag = "Série", episodes = emptyList(), firstAired = "2016-01-01", endDate = "2018-12-31", status = "annulee")
        assertEquals("2016 · Annulée", ReleaseInfoFormatter.formatReleaseInfo(seriesCanceled))

        // Series - Upcoming
        val seriesUpcoming = Anime(title = "S4", tag = "Série", episodes = emptyList(), firstAired = "2027-03-03", status = "a_venir")
        assertEquals("Prévue le 3 mars 2027", ReleaseInfoFormatter.formatReleaseInfo(seriesUpcoming))

        // Unknown
        val seriesUnknown = Anime(title = "S5", tag = "Série", episodes = emptyList(), firstAired = null)
        assertEquals("Date non communiquée", ReleaseInfoFormatter.formatReleaseInfo(seriesUnknown))
    }

    @Test fun spanishItalianAndGermanSynopsesAreNotTakenForFrench() {
        val spanish = "Un joven descubre que su padre es el líder de una banda criminal y decide enfrentarse a los hombres que controlan la ciudad."
        val italian = "Un giovane scopre che il padre è il capo di una banda criminale e decide di affrontare gli uomini della città."
        val german = "Ein junger Mann entdeckt, dass sein Vater der Anführer einer Bande ist, und stellt sich den Männern, die die Stadt beherrschen."
        val french = "Un jeune homme découvre que son père est le chef d'un gang et décide d'affronter les hommes qui contrôlent la ville."
        for (foreign in listOf(spanish, italian, german)) assertFalse(foreign, SynopsisResolver.isFrench(foreign))
        assertTrue(SynopsisResolver.isFrench(french))
        val anime = Anime("Film", "Film", emptyList(), description = spanish)
        assertNotEquals("un synopsis espagnol n'est jamais affiché comme français", "native", SynopsisResolver.resolveOverview(anime).source)
    }

    @Test fun catalogueDatesInOtherFormatsAreStillRead() {
        fun film(date: String) = ReleaseInfoFormatter.formatReleaseInfo(Anime("Film", "Film", emptyList(), firstAired = date))
        assertEquals("Sortie le 5 novembre 2014", film("2014-11-05T00:00:00Z"))
        assertEquals("Sortie le 5 novembre 2014", film("05/11/2014"))
        assertEquals("2014", film("2014"))
        assertEquals("Date non communiquée", film("bientôt"))
    }
}
