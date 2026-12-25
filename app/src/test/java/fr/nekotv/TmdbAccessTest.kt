package fr.nekotv

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** Une clé TMDb révoquée est mise de côté ; une clé saisie dans les réglages prend le relais. */
class TmdbAccessTest {
    private val day = TmdbAccess.REST_MS

    @After fun reset() = TmdbAccess.resetForTests()

    @Test fun aRefusedKeyRestsADayAndTheSettingsKeyTakesOver() {
        assertEquals("integree", TmdbAccess.usable(listOf(" integree ", "reglages"), 0))
        TmdbAccess.refused("integree", 1_000)
        assertEquals("reglages", TmdbAccess.usable(listOf("integree", "reglages"), 2_000))
        assertEquals("integree", TmdbAccess.usable(listOf("integree", "reglages"), 1_000 + day))
    }

    @Test fun withoutAnyUsableKeyTmdbIsNotAsked() {
        TmdbAccess.refused("integree", 0)
        assertEquals("", TmdbAccess.usable(listOf("integree", ""), 10))
        assertEquals("", TmdbAccess.usable(listOf("", "  "), 10))
    }
}
