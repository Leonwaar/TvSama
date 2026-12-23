package fr.nekotv

import org.junit.Assert.*
import org.junit.Test

/** Optimisations for weak projectors must give the same answers as the code they replaced. */
class LightweightPathsTest {
    /** The previous full-matrix Damerau–Levenshtein similarity. */
    private fun reference(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + cost)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) d[i][j] = minOf(d[i][j], d[i - 2][j - 2] + cost)
        }
        return 1.0 - d[a.length][b.length].toDouble() / maxOf(a.length, b.length)
    }

    @Test fun boundedSimilarityMatchesTheFullComputation() {
        val random = java.util.Random(7)
        fun word() = String(CharArray(1 + random.nextInt(11)) { "abcdeor"[random.nextInt(7)] })
        repeat(5_000) {
            val a = word(); val b = word()
            assertEquals("$a/$b", reference(a, b), TitleAliases.similarity(a, b), 1e-9)
            val bounded = TitleAliases.similarity(a, b, atLeast = 0.78)
            assertEquals("$a/$b", reference(a, b) >= 0.78, bounded >= 0.78)
            if (bounded > 0.0) assertEquals(reference(a, b), bounded, 1e-9)
        }
        assertEquals(1.0, TitleAliases.similarity("saiki", "saiki"), 0.0)
        assertEquals(reference("onepeice", "onepiece"), TitleAliases.similarity("onepeice", "onepiece"), 1e-9)
    }

    @Test fun imdbIdsAreStillFoundBareOrInsideALink() {
        assertEquals("tt0111161", CatalogIdentity.imdbId("tt0111161"))
        assertEquals("tt0111161", CatalogIdentity.imdbId("https://www.imdb.com/title/tt0111161/"))
        assertNull(CatalogIdentity.imdbId(null))
        assertNull(CatalogIdentity.imdbId("tt123"))
        assertNull(CatalogIdentity.imdbId("https://www.example.com/title/0111161/"))
    }

    @Test fun memoisedTitlesGiveTheSameKeysAsBefore() {
        repeat(2) {
            // The alias table maps the Japanese title to its canonical (English) work.
            assertEquals("thedisastrouslifeofsaikik", CatalogIdentity.title("Saiki Kusuo no Psi-nan - Saison 2 VOSTFR"))
            assertEquals("blackclover", CatalogIdentity.title("Black Clover - Saison 1 VF"))
            assertEquals(2015, CatalogIdentity.titleYear("Forget Me Not (2015)"))
            assertNull(CatalogIdentity.titleYear("Forget Me Not"))
        }
        assertEquals(Genres.ofName("Science-Fiction"), Genres.ofName("Science-Fiction"))
        assertTrue(Genres.SCIFI in Genres.ofName("Science-Fiction"))
    }

    @Test fun entryLevelProjectorsAreTreatedAsWeakDevices() {
        val gb = 1_000_000_000L
        // 4 × Cortex-A53 at 1.5 GHz with "2 GB" (reported ~1.9 GB), Android 11.
        assertTrue(LowResourceDevice.classify(1_900_000_000L, 4, 1_500_000, false, false, 30))
        // The same chip with 4 GB still has weak cores.
        assertTrue(LowResourceDevice.classify(4 * gb, 4, 1_800_000, false, false, 30))
        // A 32-bit system image on four cores (common on cheap TV boxes).
        assertTrue(LowResourceDevice.classify(3 * gb, 4, null, false, true, 30))
        // Android's own low-RAM flag.
        assertTrue(LowResourceDevice.classify(8 * gb, 8, 2_400_000, true, false, 34))
        // A recent TV box (8 cores, 2.2 GHz, 4 GB, 64-bit) and a PC-class device are not.
        assertFalse(LowResourceDevice.classify(4 * gb, 8, 2_200_000, false, false, 33))
        assertFalse(LowResourceDevice.classify(16 * gb, 12, 4_280_985, false, false, 33))
        // Unknown frequency on a 4-core 64-bit device with 3 GB: not classed weak by guess.
        assertFalse(LowResourceDevice.classify(3 * gb, 4, null, false, false, 30))
    }
}
