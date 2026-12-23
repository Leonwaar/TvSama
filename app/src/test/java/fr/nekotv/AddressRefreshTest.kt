package fr.nekotv

import org.junit.Assert.*
import org.junit.Test

/** The sites' addresses are refreshed in the background, rarely, and only while the app rests. */
class AddressRefreshTest {
    private val hour = 60 * 60_000L

    @Test fun aSweepIsDueEveryThreeHoursAndAfterAClockChange() {
        val now = 100 * hour
        assertTrue("never checked", AddressRefresh.due(0, now))
        assertFalse(AddressRefresh.due(now - 2 * hour, now))
        assertTrue(AddressRefresh.due(now - 3 * hour, now))
        assertTrue("a date in the future (clock moved back) does not block it", AddressRefresh.due(now + hour, now))
    }

    @Test fun anythingHeavierKeepsItWaiting() {
        assertTrue(AddressRefresh.quiet(false, false, false, false, false, false, false, false, false))
        val busy = listOf(
            AddressRefresh.quiet(playing = true, launching = false, resolving = false, refreshingSources = false, verifying = false, validating = false, catalogueLoading = false, pageLoading = false, loadingMore = false),
            AddressRefresh.quiet(playing = false, launching = false, resolving = true, refreshingSources = false, verifying = false, validating = false, catalogueLoading = false, pageLoading = false, loadingMore = false),
            AddressRefresh.quiet(playing = false, launching = false, resolving = false, refreshingSources = false, verifying = false, validating = false, catalogueLoading = true, pageLoading = false, loadingMore = false),
            AddressRefresh.quiet(playing = false, launching = false, resolving = false, refreshingSources = false, verifying = false, validating = true, catalogueLoading = false, pageLoading = false, loadingMore = false))
        assertTrue(busy.none { it })
    }
}
