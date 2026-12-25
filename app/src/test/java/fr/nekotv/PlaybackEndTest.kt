package fr.nekotv

import org.junit.Assert.assertEquals
import org.junit.Test

/** La fin d'un contenu : épisode suivant, copie suivante, ou retour à la fiche (sortie du plein écran). */
class PlaybackEndTest {
    @Test fun aFilmOrTheLastEpisodeGoesBackToTheSheet() {
        assertEquals(PlaybackEnd.Next.LEAVE, PlaybackEnd.decide("Film", autoplay = true, nextCopy = false, index = 0, episodes = 1))
        assertEquals(PlaybackEnd.Next.LEAVE, PlaybackEnd.decide("Série", autoplay = true, nextCopy = false, index = 9, episodes = 10))
        assertEquals("lecture auto coupée", PlaybackEnd.Next.LEAVE, PlaybackEnd.decide("Série", autoplay = false, nextCopy = false, index = 2, episodes = 10))
    }

    @Test fun theNextEpisodeOrCopyStillFollows() {
        assertEquals(PlaybackEnd.Next.EPISODE, PlaybackEnd.decide("Série", autoplay = true, nextCopy = false, index = 2, episodes = 10))
        assertEquals(PlaybackEnd.Next.COPY, PlaybackEnd.decide("Série", autoplay = true, nextCopy = true, index = 2, episodes = 10))
    }

    @Test fun aLiveStreamThatStopsStays() {
        assertEquals(PlaybackEnd.Next.STAY, PlaybackEnd.decide("Direct", autoplay = true, nextCopy = false, index = -1, episodes = 0))
    }
}
