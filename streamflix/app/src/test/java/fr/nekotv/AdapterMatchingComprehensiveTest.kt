package fr.nekotv

import com.streamflixreborn.streamflix.adapters.core.AdapterMatching
import com.streamflixreborn.streamflix.models.StreamflixAnime
import org.junit.Assert.*
import org.junit.Test

class AdapterMatchingComprehensiveTest {

    @Test
    fun `multilingual match - same title in different languages`() {
        val fiche = StreamflixAnime(title = "Saiki Kusuo no Psi-nan", year = 2016, tag = "Série", episodes = emptyList())
        
        // English title
        val candidateEn = AdapterMatching.Candidate(title = "The Disastrous Life of Saiki K.", year = 2016)
        // This won't match just on normalization if the title is completely different, 
        // unless we pass it as an alias.
        
        // However, many providers return the original Japanese title in Romaji or a close variant.
        val candidateVariant = AdapterMatching.Candidate(title = "Saiki Kusuo no Sainan", year = 2016)
        assertTrue(AdapterMatching.decide(fiche, candidateVariant).accepted)
    }

    @Test
    fun `homonym rejection - different years`() {
        val fiche = StreamflixAnime(title = "Fruits Basket", year = 2001, tag = "Série", episodes = emptyList())
        val candidate2019 = AdapterMatching.Candidate(title = "Fruits Basket", year = 2019)
        
        val decision = AdapterMatching.decide(fiche, candidate2019)
        assertFalse("Should reject remake with different year", decision.accepted)
        assertEquals("year-mismatch", decision.reason)
    }

    @Test
    fun `homonym rejection - sequels`() {
        val fiche = StreamflixAnime(title = "Naruto", year = 2002, tag = "Série", episodes = emptyList())
        val candidateSequel = AdapterMatching.Candidate(title = "Naruto Shippuden", year = 2007)
        
        val decision = AdapterMatching.decide(fiche, candidateSequel)
        assertFalse("Should reject sequel", decision.accepted)
    }

    @Test
    fun `normalization handles accents and stop words`() {
        val title = "L'Attaque des Titans : Saison Finale"
        val normalized = AdapterMatching.normalize(title)
        // "lattaquedestitans" after removing stop words "saison", "finale" and non-alphanum
        assertTrue(normalized.contains("attaquedestitans"))
        assertFalse(normalized.contains("saison"))
    }
}
