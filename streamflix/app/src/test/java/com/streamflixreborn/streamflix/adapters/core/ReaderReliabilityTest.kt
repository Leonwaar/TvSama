package com.streamflixreborn.streamflix.adapters.core

import com.streamflixreborn.streamflix.models.Video
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class ReaderReliabilityTest {

    @Before
    fun setUp() {
        ReaderReliability.clear()
    }

    @Test
    fun scoreStartsAtPriorForUnknownReader() {
        val server = Video.Server("https://a.example/v", "VF", "https://a.example/v")
        assertEquals(ReaderReliability.PRIOR_SUCCESS, ReaderReliability.score(server), 0.001)
    }

    @Test
    fun successRaisesScoreAndConfidence() {
        val server = Video.Server("https://a.example/v", "VF", "https://a.example/v")
        ReaderReliability.recordSuccess(server, 100)
        ReaderReliability.recordSuccess(server, 100)
        ReaderReliability.recordSuccess(server, 100)
        val state = ReaderReliability.stateOf(server)
        assertEquals(3, state.samples)
        assertTrue(state.successRate > 0.5)
        assertTrue(ReaderReliability.confidence(server) > 0.0)
    }

    @Test
    fun failureSinksScoreBelowPrior() {
        val server = Video.Server("https://a.example/v", "VF", "https://a.example/v")
        ReaderReliability.recordFailure(server, "403")
        val state = ReaderReliability.stateOf(server)
        assertEquals(1, state.samples)
        assertTrue(state.successRate < ReaderReliability.PRIOR_SUCCESS)
    }

    @Test
    fun rankPutsReliableFirst() {
        val good = Video.Server("https://good.example/v", "VF", "https://good.example/v")
        val bad = Video.Server("https://bad.example/v", "VF", "https://bad.example/v")
        ReaderReliability.recordSuccess(good, 50)
        ReaderReliability.recordFailure(bad, "timeout")
        val ranked = ReaderReliability.rank(listOf(bad, good))
        assertEquals(good.src, ranked.first().src)
    }

    @Test
    fun qualityRanks1080Above720() {
        val hd = Video.Server("https://a.example/v", "VF 1080p", "https://a.example/v")
        val sd = Video.Server("https://a.example/v", "VF 720p", "https://a.example/v")
        assertTrue(ReaderReliability.qualityRank(hd) > ReaderReliability.qualityRank(sd))
    }

    @Test
    fun languageRanksVfAboveVostfr() {
        val vf = Video.Server("https://a.example/v", "VF", "https://a.example/v")
        val vostfr = Video.Server("https://a.example/v", "VOSTFR", "https://a.example/v")
        assertTrue(ReaderReliability.languageRank(vf.name) > ReaderReliability.languageRank(vostfr.name))
    }
}
