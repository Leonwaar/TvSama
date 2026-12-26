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

    @Test fun unGesteDuPaveTourneLeCarrouselDUnePageSeulement() {
        val wheel = PageWheel()
        // Un balayage : une rafale de petits crans, rapprochés.
        val steps = (0 until 12).map { wheel.feed(.4f, 1_000L + it * 16) }
        assertEquals(listOf(1), steps.filter { it != 0 })
        // Après une pause, le geste suivant tourne encore d'une page, dans son sens.
        assertEquals(-1, wheel.feed(-1f, 2_000L))
        assertEquals(0, wheel.feed(-1f, 2_016L))
    }
}
