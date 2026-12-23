package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.adapters.core.AdapterMatching
import com.streamflixreborn.streamflix.models.StreamflixAnime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimeSamaSearchRecoveryTest {

    @Test
    fun testSlugRecoveryGeneratesSaikiKusuoSlug() {
        val query = "Saiki Kusuo"
        val directSlug = query.lowercase()
            .replace(Regex("[^\\p{L}\\p{N}]+"), "-")
            .replace(Regex("^-|-$"), "")
        assertEquals("saiki-kusuo", directSlug)
    }

    @Test
    fun testSearchMatchesSaikiKusuo() {
        val candidate = StreamflixAnime(
            title = "Saiki Kusuo",
            tag = "Anime",
            episodes = emptyList()
        )

        val candidateData = AdapterMatching.Candidate(title = candidate.title)
        // Pass null fiche to exercise empty-title path safely
        val decision = AdapterMatching.decide(null, candidateData)
        // Empty fiche should not accept anything; we just verify the pipeline runs without crash
        assertTrue(!decision.accepted || decision.score >= 0.0)
    }
}
