package fr.nekotv

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Semaphore
import kotlin.coroutines.ContinuationInterceptor

/** Work given up by its caller (a search replaced by the next keystroke) finishes here, unseen. */
private val abandoned = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/**
 * Like `withPermit`, but the permit is given back as soon as the caller is cancelled. Many
 * providers make blocking calls (Jsoup, `execute()`) that ignore cancellation: with `withPermit`
 * a search replaced by a new keystroke kept its permits until those calls ended (up to 20 s), so
 * the search actually wanted waited behind it, timed out, and only "Actualiser" brought results.
 * The abandoned call still ends on its own; its result is dropped.
 */
internal suspend fun <T> Semaphore.withAbandonablePermit(block: suspend () -> T): T {
    acquire()
    val dispatcher = currentCoroutineContext()[ContinuationInterceptor] ?: Dispatchers.IO
    val work = abandoned.async(dispatcher) { block() }
    try {
        return work.await()
    } finally {
        release()
        work.cancel()
    }
}
