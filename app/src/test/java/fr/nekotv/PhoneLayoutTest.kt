package fr.nekotv

import android.app.Application
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
class PhoneLayoutTest {
    @get:Rule val compose = createAndroidComposeRule<PlaybackTestActivity>()

    private fun showRow(compact: Boolean) {
        compose.runOnUiThread { compose.activity.setContent {
            SamaTheme { CompositionLocalProvider(LocalCompactSettings provides compact) {
                androidx.compose.foundation.layout.Box(Modifier.wrapContentWidth(androidx.compose.ui.Alignment.Start, unbounded = true).requiredWidth(if (compact) 360.dp else 1000.dp)) {
                    SettingRow("Mise en veille", "") {
                        SettingChoice(listOf("Non", "30 min", "1 h", "2 h"), "Non") {}
                    }
                }
            } }
        } }
        compose.waitForIdle()
    }

    @Test fun phoneSettingsStackChoicesUnderTheTitleWithinTheScreen() {
        showRow(compact = true)
        val title = compose.onNodeWithText("Mise en veille").getBoundsInRoot()
        val last = compose.onNodeWithText("2 h").getBoundsInRoot()
        // Choices sit below the title and the fourth one still ends inside the 360 dp screen.
        assertTrue(last.top >= title.bottom)
        assertTrue("dernier choix hors écran : ${last.right}", last.right <= 360.dp)
    }

    @Test fun tvSettingsKeepChoicesOnTheTitleLine() {
        showRow(compact = false)
        val title = compose.onNodeWithText("Mise en veille").getBoundsInRoot()
        val first = compose.onNodeWithText("Non").getBoundsInRoot()
        assertTrue(first.top < title.bottom)
    }
}
