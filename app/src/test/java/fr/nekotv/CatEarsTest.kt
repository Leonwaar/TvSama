package fr.nekotv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Les oreilles de la signature : un dessin bien formé, arrondi, et des mouvements rares. */
class CatEarsTest {
    @Test fun leBordExterieurEstArrondi() {
        // Le bord droit de l'oreille levée passe au-delà de la droite qui joint la pointe à la base :
        // une courbe, pas une hypoténuse.
        val edge = CatEars.FRAMES[CatEars.UP].map { row -> row.indexOfLast { it != '.' } }
        val (tip, base) = edge.first() to edge.last()
        val line = { y: Int -> tip + (base - tip) * y / (edge.size - 1.0) }
        // (La dernière rangée, la base, déborde d'un pixel : le bord est comparé au-dessus.)
        val above = 1 until edge.size - 2
        assertTrue(above.all { y -> edge[y] >= line(y) })
        assertTrue(above.count { y -> edge[y] >= line(y) + 1 } >= 3)
        // La pointe est émoussée (deux pixels), plus jamais un seul.
        assertEquals(2, CatEars.FRAMES[CatEars.UP].first().count { it != '.' })
    }

    @Test fun uneOreilleDeChatPasDeLapin() {
        // Levée, elle est plus large que haute, et sa pointe penche vers l'extérieur (à gauche pour
        // l'oreille gauche) sans toucher le bord : une oreille de lapin serait haute et droite.
        val up = CatEars.FRAMES[CatEars.UP]
        val height = up.count { row -> row.any { it != '.' } }
        val base = up.last().count { it != '.' }
        assertTrue(base >= height)
        val tip = up.first { row -> row.any { it != '.' } }.indexOfFirst { it != '.' }
        assertTrue(tip in 1 until base / 2)
    }

    @Test fun chaquePoseALaTailleAnnoncee() {
        for (frame in CatEars.FRAMES) {
            assertEquals(CatEars.HEIGHT, frame.size)
            assertTrue(frame.all { it.length == CatEars.WIDTH })
            assertTrue(frame.joinToString("").all { it == '.' || it in CatEars.PALETTE })
        }
    }

    @Test fun lesMouvementsSontVariesEtRevientToujoursAuRepos() {
        val random = kotlin.random.Random(42)
        val cycles = List(300) { CatEars.moves(random) }
        for (cycle in cycles) {
            assertEquals(CatEars.UP, cycle.first().first)
            assertTrue(cycle.first().second >= 2_000)          // de longs repos : très peu de dessins
            assertEquals(CatEars.UP, cycle.last().first)
            assertTrue(cycle.all { (frame, hold) -> frame in CatEars.FRAMES.indices && hold >= 60 })
        }
        // Un peu aléatoire : des petits frémissements comme des oreilles bien pliées, et des durées toutes différentes.
        assertTrue(cycles.any { it.size == 3 } && cycles.any { cycle -> cycle.any { it.first == 3 } })
        assertTrue(cycles.map { it.first().second }.toSet().size > 250)
    }
}
