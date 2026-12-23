package fr.nekotv

import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.Video
import com.streamflixreborn.streamflix.providers.CineAndStreamProvider
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Opt-in audit: every film must lead to a native French stream, or say why it does not. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CineAndStreamNetworkTest {
    @Test fun publishedFilmsResolveToNativeFrenchMedia() = runBlocking<Unit> {
        assumeTrue(System.getProperty("tvsama.networkAudit") == "true")
        val films = generateSequence(1) { it + 1 }.map { runBlocking { CineAndStreamProvider.getMovies(it) } }
            .takeWhile(List<Movie>::isNotEmpty).flatten().toList()
        val limit = Semaphore(4)
        val failures = films.map { film -> async { limit.withPermit {
            val started = System.nanoTime()
            runCatching { withTimeout(30_000) {
                val type = Video.Type.Movie(film.id, film.title, "", "", null)
                val video = CineAndStreamProvider.getVideo(CineAndStreamProvider.getServers(film.id, type).single())
                checkNotNull(validateLiveSource(VideoSource("test", video.source, "VF", "Auto", "CineAndStream", video.headers.orEmpty()),
                    25_000, true) { println("AUDIT ${film.title}: $it") }) { "flux rejeté" }
            } }.also { println("AUDIT ${film.title} ${if (it.isSuccess) "OK" else "ECHEC ${it.exceptionOrNull()?.message}"} ${(System.nanoTime() - started) / 1_000_000} ms") }
                .exceptionOrNull()?.let { film.title }
        } } }.awaitAll().filterNotNull()
        println("AUDIT ${films.size - failures.size}/${films.size} lisibles ; échecs : $failures")
        assertTrue(films.isNotEmpty() && failures.size * 10 < films.size)
    }
}
