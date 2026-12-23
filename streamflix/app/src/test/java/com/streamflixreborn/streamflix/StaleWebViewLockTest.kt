package com.streamflixreborn.streamflix

import org.junit.Assert.*
import org.junit.Test

class StaleWebViewLockTest {
    @Test fun readsTheOwnerWrittenByChromium() {
        assertEquals(13533, StaleWebViewLock.ownerPid("13533,fr.nekotv"))
        assertEquals(42, StaleWebViewLock.ownerPid(" 42 "))
        assertNull(StaleWebViewLock.ownerPid(""))
        assertNull(StaleWebViewLock.ownerPid("abc,fr.nekotv"))
    }

    @Test fun onlyAnOlderTvSamaMainProcessIsStopped() {
        assertTrue(StaleWebViewLock.isStale(13533, 16342, "fr.nekotv\u0000", "fr.nekotv"))
        assertFalse("soi-même", StaleWebViewLock.isStale(16342, 16342, "fr.nekotv", "fr.nekotv"))
        assertFalse("pid réutilisé par une autre app", StaleWebViewLock.isStale(13533, 16342, "com.android.launcher3", "fr.nekotv"))
        assertFalse("processus secondaire", StaleWebViewLock.isStale(13533, 16342, "fr.nekotv:remote", "fr.nekotv"))
        assertFalse("processus disparu", StaleWebViewLock.isStale(13533, 16342, null, "fr.nekotv"))
    }
}
