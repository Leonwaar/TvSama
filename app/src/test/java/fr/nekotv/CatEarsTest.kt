package fr.nekotv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Les oreilles de la signature : seulement sur un appareil puissant, et un dessin bien formé. */
class CatEarsTest {
    private val gb = 1024L * 1024 * 1024

    @Test fun seulementSurLesAppareilsPuissants() {
        assertTrue(CatEars.enabled(lowResource = false, cores = 8, totalMemory = 8 * gb))
        assertFalse(CatEars.enabled(lowResource = true, cores = 8, totalMemory = 8 * gb))
        assertFalse(CatEars.enabled(lowResource = false, cores = 2, totalMemory = 8 * gb))
        assertFalse(CatEars.enabled(lowResource = false, cores = 4, totalMemory = 2 * gb))
    }

    @Test fun chaquePoseALaTailleAnnoncee() {
        for (frame in CatEars.FRAMES) {
            assertEquals(CatEars.HEIGHT, frame.size)
            assertTrue(frame.all { it.length == CatEars.WIDTH })
        }
        assertTrue(CatEars.STEPS.all { it.left in CatEars.FRAMES.indices && it.right in CatEars.FRAMES.indices })
        // Une boucle lente : quelques secondes par cycle, donc très peu de dessins.
        assertTrue(CatEars.STEPS.sumOf { it.holdMs } >= 5_000)
        assertTrue(CatEars.STEPS.all { it.holdMs >= 150 })
    }
}
