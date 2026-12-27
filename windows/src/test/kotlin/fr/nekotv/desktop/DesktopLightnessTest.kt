package fr.nekotv.desktop

import fr.nekotv.desktop.player.FramePool
import fr.nekotv.desktop.player.PlayerTicks
import fr.nekotv.desktop.player.Vlc
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Réglages qui allègent la version PC selon la machine (Windows et Linux). */
class DesktopLightnessTest {
    private val mb = 1L shl 20

    @Test fun imageCacheAndDecodersFollowTheMachine() {
        assertEquals((32 * mb).toInt(), com.bumptech.glide.RequestManager.memoryBudget(128 * mb))
        assertEquals((128 * mb).toInt(), com.bumptech.glide.RequestManager.memoryBudget(1024 * mb * 4))
        assertEquals(2, com.bumptech.glide.RequestManager.decoders(2))
        assertEquals(4, com.bumptech.glide.RequestManager.decoders(12))
    }

    @Test fun videoIsDecodedWithACoreLeftAndPicturesSizedToTheScreen() {
        assertTrue("--avcodec-threads=11" in Vlc.decodingOptions(12, lowEnd = false))
        assertTrue("--avcodec-threads=1" in Vlc.decodingOptions(1, lowEnd = false))
        assertTrue("--avcodec-skiploopfilter=1" in Vlc.decodingOptions(4, lowEnd = true))
        assertFalse("--avcodec-skiploopfilter=1" in Vlc.decodingOptions(4, lowEnd = false))
        assertEquals(1366 to 768, Vlc.frameLimit(1366, 768, lowEnd = false))
        assertEquals(1920 to 1080, Vlc.frameLimit(3840, 2160, lowEnd = false))
        assertEquals(1280 to 720, Vlc.frameLimit(1920, 1080, lowEnd = true))
        assertEquals(1920 to 1080, Vlc.frameLimit(0, 0, lowEnd = false))
    }

    @Test fun aModestPcIsRecognised() {
        assertTrue(android.app.ActivityManager.lowEndPc(4L shl 30, false))
        assertTrue(android.app.ActivityManager.lowEndPc(16L shl 30, true))
        assertFalse(android.app.ActivityManager.lowEndPc(16L shl 30, false))
    }

    @Test fun chromiumStaysWithinTwoRenderers() {
        val normal = fr.nekotv.desktop.web.JcefWeb.resourceArgs(lowEnd = false)
        val modest = fr.nekotv.desktop.web.JcefWeb.resourceArgs(lowEnd = true)
        assertTrue("--renderer-process-limit=2" in normal && "--disable-component-update" in normal)
        assertTrue("--renderer-process-limit=1" in modest && modest.any { it.startsWith("--js-flags=") })
    }

    @Test fun positionShownToTheSecondWhileControlsAreHidden() {
        assertEquals(10_000, PlayerTicks.displayed(10_750, 10_000, controlsVisible = false))
        assertEquals(11_000, PlayerTicks.displayed(11_000, 10_000, controlsVisible = false))
        assertEquals(10_750, PlayerTicks.displayed(10_750, 10_000, controlsVisible = true))
        // A seek back within the same second shows at once.
        assertEquals(10_100, PlayerTicks.displayed(10_100, 10_900, controlsVisible = false))
    }

    @Test fun videoMemoryIsReusedOnceItsPictureIsClosed() {
        val pool = FramePool(keep = 2)
        val first = pool.take(64)
        pool.give(first)
        assertSame(first, pool.take(64))
        pool.give(first)
        // A new picture size gives back the old slots.
        val other = pool.take(128)
        assertNotSame(first, other)
        assertEquals(0, pool.reserved)
        pool.give(first)
        assertEquals(0, pool.reserved)
        pool.give(other)
        assertEquals(1, pool.reserved)
        pool.drain()
        assertEquals(0, pool.reserved)
    }

    @Test fun journalSkipsHostNamesAndShortensTraces() {
        assertFalse(DesktopJournal.kept(android.util.Log.DEBUG, "DnsResolver"))
        assertTrue(DesktopJournal.kept(android.util.Log.WARN, "DnsResolver"))
        assertTrue(DesktopJournal.kept(android.util.Log.DEBUG, "TvSamaTorrent"))
        assertFalse(DesktopJournal.kept(android.util.Log.VERBOSE, "TvSamaTorrent"))
        val trace = buildString {
            append("java.io.IOException: boom\n")
            repeat(20) { append("\tat a.B.c$it(B.kt:$it)\n") }
            append("Caused by: java.net.SocketTimeoutException: lent\n")
            repeat(10) { append("\tat d.E.f$it(E.kt:$it)\n") }
        }
        val short = android.util.Log.shorten(trace)
        assertTrue(short.contains("java.io.IOException: boom") && short.contains("Caused by: java.net.SocketTimeoutException"))
        assertTrue(short.lines().count { it.startsWith("\tat ") } <= 12)
        assertTrue(short.length < trace.length)
    }

    @Test fun watchdogNamesTheAppFrameNotTheToolkit() {
        val stack = arrayOf(
            StackTraceElement("java.util.zip.Inflater", "inflate", null, 0),
            StackTraceElement("fr.nekotv.desktop.IconExport", "image", null, 0),
            StackTraceElement("java.awt.EventQueue", "dispatchEvent", null, 0))
        assertEquals("IconExport.image", UiWatchdog.where(stack))
        assertEquals("inconnu", UiWatchdog.where(emptyArray()))
    }
}
