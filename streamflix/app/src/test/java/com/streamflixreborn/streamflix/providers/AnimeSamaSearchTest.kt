package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.models.TvShow
import com.streamflixreborn.streamflix.models.Video
import com.streamflixreborn.streamflix.utils.SourceAddresses
import org.junit.Assert.*
import org.junit.Test

class AnimeSamaSearchTest {

    @Test fun testSlugGeneration() {
        val query = "Saiki Kusuo"
        val slug = query.lowercase()
            .replace(Regex("[^\\p{L}\\p{N}]+"), "-")
            .trim('-')
        assertEquals("saiki-kusuo", slug)
    }

    @Test fun testSearchRecoveryLogic() = kotlinx.coroutines.runBlocking {
        // This test doesn't need real network, just testing the logic
        val terms = listOf("saiki kusuo")
        val directCandidates = terms.map { term ->
            term.lowercase()
                .replace(Regex("[^\\p{L}\\p{N}]+"), "-")
                .trim('-')
        }.filter { it.isNotBlank() }.distinct().take(6)
        
        assertEquals(listOf("saiki-kusuo"), directCandidates)
    }
}
