package fr.nekotv

import org.junit.Assert.*
import org.junit.Test

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [28], application = android.app.Application::class)
class ScannerAndDatesTest {
    @Test fun aYearOnlyCatalogueDateNeverHidesTheRealReleaseDate() {
        assertEquals("2026-03-18", preciseReleaseDate("2026-01-01", "2026-03-18"))
        assertEquals("2026-03-18", preciseReleaseDate("2026", "2026-03-18"))
        assertEquals("2025-12-03", preciseReleaseDate("2025-12-03", "2025-11-01"))
        assertEquals("2026-01-01", preciseReleaseDate(null, "2026-01-01"))
        assertNull(preciseReleaseDate(null, " ", "null"))
        val film = Anime("Film", "Film", emptyList(), firstAired = "2026-01-01")
        assertEquals("2026", ReleaseInfoFormatter.formatReleaseInfo(film))
        assertTrue(ReleaseInfoFormatter.formatReleaseInfo(film.copy(firstAired = "2026-03-18")).contains("18 mars 2026"))
    }

    @Test fun portraitPreviewIsCroppedNotStretched() {
        // 1280x720 sensor image turned upright on a 1080x2340 portrait screen.
        val (x, y) = PairQrScannerActivity.centerCropScale(1280, 720, 1080, 2340, 90)
        assertEquals("proportions du capteur conservées", 720f / 1280f, 1080f * x / (2340f * y), 0.001f)
        assertTrue(x >= 1f && y >= 1f - 1e-4f)
        assertEquals(90, PairQrScannerActivity.cameraDisplayOrientation(90, 0, false))
        assertEquals(0, PairQrScannerActivity.cameraDisplayOrientation(90, 90, false))
        assertEquals(90, PairQrScannerActivity.cameraDisplayOrientation(270, 0, true))
    }

    @Test fun previewSizeMatchesTheScreenShape() {
        val sizes = listOf(640 to 480, 1280 to 720, 1440 to 1080, 1920 to 1080, 4000 to 3000)
        assertEquals(1280 to 720, PairQrScannerActivity.choosePreviewSize(sizes, 1080, 1920, 90))
        assertEquals(1440 to 1080, PairQrScannerActivity.choosePreviewSize(sizes, 1080, 1440, 90))
    }

    @Test fun touchedPointFocusesTheSameSpotOfTheSensor() {
        val centre = PairQrScannerActivity.focusArea(540f, 960f, 1080, 1920, 1280, 720, 90)
        assertEquals(0, centre.centerX()); assertEquals(0, centre.centerY())
        // Top of a portrait screen is the sensor's left side once rotated by 90°.
        val top = PairQrScannerActivity.focusArea(540f, 100f, 1080, 1920, 1280, 720, 90)
        assertTrue(top.centerX() < -500); assertEquals(0, top.centerY())
        val right = PairQrScannerActivity.focusArea(1000f, 960f, 1080, 1920, 1280, 720, 90)
        assertEquals(0, right.centerX()); assertTrue(right.centerY() < -300)
        assertTrue(top.left >= -1000 && top.right <= 1000)
    }

    @Test fun continuousFocusIsPreferred() {
        assertEquals("continuous-picture", PairQrScannerActivity.preferredFocusMode(listOf("auto", "continuous-video", "continuous-picture")))
        assertEquals("auto", PairQrScannerActivity.preferredFocusMode(listOf("fixed", "auto")))
        assertNull(PairQrScannerActivity.preferredFocusMode(listOf("fixed")))
    }
}
