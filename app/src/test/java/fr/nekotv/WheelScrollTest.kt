package fr.nekotv

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Molette sur une rangée : la molette verticale reste à la page (elle ne s'arrête plus sur chaque
 * rangée survolée), un geste horizontal ou Maj + molette fait défiler la rangée.
 */
class WheelScrollTest {
    @Test fun laMoletteVerticaleResteALaPage() {
        assertEquals(0f, wheelDelta(0f, 1f, shift = false, reverse = false))
        assertEquals(0f, wheelDelta(.2f, -1f, shift = false, reverse = false))
    }

    @Test fun unGesteHorizontalFaitDefilerLaRangee() {
        assertEquals(-2f, wheelDelta(-2f, .5f, shift = false, reverse = false))
        assertEquals(1f, wheelDelta(1f, 0f, shift = false, reverse = false))
    }

    @Test fun majEtMoletteFontDefilerLaRangee() {
        assertEquals(1f, wheelDelta(0f, 1f, shift = true, reverse = false))
        assertEquals(-1f, wheelDelta(0f, -1f, shift = true, reverse = false))
    }

    @Test fun uneRangeeInverseeInverseLeSens() {
        assertEquals(-1f, wheelDelta(1f, 0f, shift = false, reverse = true))
    }
}
