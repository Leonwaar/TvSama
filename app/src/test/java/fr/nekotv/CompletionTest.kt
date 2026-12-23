package fr.nekotv

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CompletionTest {
    private val min = 60_000L

    @Test fun knownCreditsMarkTheEndOneMinuteBefore() {
        val episode = 24 * min; val credits = 22 * min
        assertFalse(Completion.finished(credits - 61_000, episode, film = false, creditsAt = credits))
        assertTrue("moins d'une minute avant le générique : vu", Completion.finished(credits - 59_000, episode, film = false, creditsAt = credits))
        // A film whose credits roll 9 min before the end: watched before the rough 7 % estimate would say.
        val film = 130 * min
        assertTrue(Completion.finished(120 * min + 30_000, film, film = true, creditsAt = 121 * min))
        assertFalse("un générique au début du fichier est ignoré", Completion.finished(60 * min, film, film = true, creditsAt = 10 * min))
    }

    @Test fun withoutCreditsFilmsAndEpisodesUseRealisticEnds() {
        assertEquals("film de 2 h : ~8 min 24", 504_000L, Completion.endMargin(120 * min, film = true))
        assertEquals("film très long : 10 min au plus", 600_000L, Completion.endMargin(180 * min, film = true))
        assertEquals("film de 80 min : 5 min 36", 336_000L, Completion.endMargin(80 * min, film = true))
        assertEquals("film court : 4 min au moins", 240_000L, Completion.endMargin(50 * min, film = true))
        assertEquals("épisode d'anime de 24 min : ~1 min 55", 115_200L, Completion.endMargin(24 * min, film = false))
        assertEquals("épisode de 50 min : 2 min 30 au plus", 150_000L, Completion.endMargin(50 * min, film = false))
        assertEquals("épisode de 2 min : 30 s", 30_000L, Completion.endMargin(2 * min, film = false))
        assertTrue(Completion.finished(112 * min, 120 * min, film = true))
        assertFalse("12 min avant la fin d'un film de 2 h : pas encore vu", Completion.finished(108 * min, 120 * min, film = true))
    }

    @Test fun creditsTimecodeIsKeptWithTheProgress() {
        val store = LibraryStore(RuntimeEnvironment.getApplication())
        val show = Anime("Série crédits", "Série", listOf(Episode("E1", "", emptyList(), "e1", 1, 1), Episode("E2", "", emptyList(), "e2", 2, 1)))
        store.save(show, show.episodes[0], 21 * min + 30_000, 24 * min, creditsAt = 22 * min)
        assertEquals(22 * min, store.history().first().creditsAt)
        assertEquals("vu grâce au générique : l'épisode suivant est proposé", "e2", store.continuing().first().episodeId)
    }
}
