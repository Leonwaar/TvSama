package fr.nekotv

import org.junit.Assert.assertEquals
import org.junit.Test

class ArtworkSizingTest {
    @Test
    fun `posters are fetched at the smallest size covering the decode`() {
        assertEquals("https://image.tmdb.org/t/p/w342/a.jpg", artworkUrlFor("https://image.tmdb.org/t/p/w500/a.jpg", 240, false))
        assertEquals("https://image.tmdb.org/t/p/w185/a.jpg", artworkUrlFor("https://image.tmdb.org/t/p/w780/a.jpg", 160, false))
        assertEquals("https://image.tmdb.org/t/p/w342/a.jpg", artworkUrlFor("https://image.tmdb.org/t/p/original/a.jpg", 240, false))
        // Never upgraded, never touched when already small enough.
        assertEquals("https://image.tmdb.org/t/p/w154/a.jpg", artworkUrlFor("https://image.tmdb.org/t/p/w154/a.jpg", 240, false))
        assertEquals("https://media.themoviedb.org/t/p/w94_and_h141_face/a.jpg", artworkUrlFor("https://media.themoviedb.org/t/p/w94_and_h141_face/a.jpg", 240, false))
    }

    @Test
    fun `banners keep enough width and other hosts are untouched`() {
        assertEquals("https://image.tmdb.org/t/p/w780/b.jpg", artworkUrlFor("https://image.tmdb.org/t/p/w1280/b.jpg", 320, true))
        assertEquals("https://image.tmdb.org/t/p/w300/b.jpg", artworkUrlFor("https://image.tmdb.org/t/p/w780/b.jpg", 200, true))
        assertEquals("https://media.kitsu.app/anime/1/poster_image/small.jpg", artworkUrlFor("https://media.kitsu.app/anime/1/poster_image/large.jpg", 240, false))
        assertEquals("https://media.kitsu.app/anime/1/cover_image/large.jpg", artworkUrlFor("https://media.kitsu.app/anime/1/cover_image/large.jpg", 240, true))
        assertEquals("https://example.com/poster.jpg", artworkUrlFor("https://example.com/poster.jpg", 160, false))
    }
}
