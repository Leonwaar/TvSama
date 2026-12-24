package fr.nekotv

import org.junit.Assert.assertEquals
import org.junit.Test

/** Molette sur une rangée : les deux sens, le sens dominant, la rangée inversée. */
class WheelScrollTest {
    @Test fun laMoletteVaDansLesDeuxSens() {
        assertEquals(1f, wheelDelta(0f, 1f, reverse = false))
        assertEquals(-1f, wheelDelta(0f, -1f, reverse = false))
    }

    @Test fun lePaveTactileHorizontalCompte() {
        assertEquals(-2f, wheelDelta(-2f, .5f, reverse = false))
    }

    @Test fun uneRangeeInverseeInverseLeSens() {
        assertEquals(-1f, wheelDelta(0f, 1f, reverse = true))
    }
}
