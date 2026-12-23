package fr.nekotv

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class AbandonablePermitTest {
    @Test fun aReplacedSearchGivesItsPermitBackAtOnce() = runBlocking {
        val permits = Semaphore(1)
        val started = CompletableDeferred<Unit>()
        // A provider stuck in a blocking call that ignores cancellation (Jsoup, execute()).
        val stale = launch(Dispatchers.IO) {
            permits.withAbandonablePermit { started.complete(Unit); Thread.sleep(2_000); "ancienne" }
        }
        started.await()
        stale.cancel()
        val begin = System.nanoTime()
        // The next keystroke's search must not wait for the stale call to end.
        val result = withTimeout(1_000) { permits.withAbandonablePermit { "nouvelle" } }
        assertEquals("nouvelle", result)
        assertTrue("attente ${(System.nanoTime() - begin) / 1_000_000} ms", System.nanoTime() - begin < 500_000_000L)
    }

    @Test fun resultsAndErrorsAreUnchanged() = runBlocking {
        val permits = Semaphore(2)
        assertEquals(3, permits.withAbandonablePermit { 1 + 2 })
        val error = runCatching { permits.withAbandonablePermit<Int> { error("site en panne") } }.exceptionOrNull()
        assertEquals("site en panne", error?.message)
        assertEquals("permis rendus", 2, permits.availablePermits)
    }

    @Test fun searchWaitsLongEnoughForAFastTypist() {
        assertTrue(StreamFlixProviderManager.SEARCH_DEBOUNCE_MS >= 400)
        assertTrue(StreamFlixProviderManager.SEARCH_DEBOUNCE_LOW_RESOURCE_MS > StreamFlixProviderManager.SEARCH_DEBOUNCE_MS)
    }
}

class CameraSupportTest {
    @org.junit.Test fun waydroidCameraIsNotPreviewedButPhonesAre() {
        assertTrue(cameraPreviewUnsupported("waydroid_x86_64", "lineage_waydroid_x86_64"))
        assertFalse(cameraPreviewUnsupported("panther", "panther"))
        assertFalse(cameraPreviewUnsupported("a52q", "a52qnsxx"))
    }
}
