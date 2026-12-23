package fr.nekotv

import android.app.Application
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, qualifiers = "w960dp-h540dp-land")
class DiscoverGridFocusTest {
    @get:Rule val compose = createAndroidComposeRule<PlaybackTestActivity>()

    @OptIn(ExperimentalTestApi::class)
    @Test fun downLeavesACinemaBandFromTheMiddleAndWalksTheGridRowByRow() {
        var focused = ""
        fun film(i: Int, row: String) = Anime("$row$i", "Film", emptyList(), "$row-$i", year = 2026)
        compose.runOnUiThread { compose.activity.setContent {
            LazyVerticalGrid(GridCells.Adaptive(175.dp), Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                for (row in listOf("A", "B")) item(span = { GridItemSpan(maxLineSpan) }) {
                    ReleaseCarousel(row, (0 until 12).map { film(it, row) }, true, onOpen = {})
                }
                item(span = { GridItemSpan(maxLineSpan) }) { Text("À découvrir") }
                items((0 until 60).toList()) { PosterCard(film(it, "P"), Modifier.onFocusChanged { s -> if (s.hasFocus) focused = "P$it" }) {} }
            }
        } }
        compose.waitForIdle()
        for (start in listOf("A1")) {
            compose.onAllNodes(hasClickAction()).filter(hasAnyDescendant(hasText(start)) or hasText(start)).onFirst().requestFocus()
            compose.waitForIdle()
            val trail = mutableListOf<String>()
            repeat(5) {
                compose.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
                compose.waitForIdle()
                trail += compose.onAllNodes(isFocused()).fetchSemanticsNodes().joinToString { n ->
                    (n.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription) { null }?.joinToString()
                        ?: n.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }?.joinToString()).orEmpty().take(30) } + "/" + focused
            }
            val posters = trail.map { it.substringAfterLast('/') }.filter { it.startsWith("P") }.map { it.drop(1).toInt() }
            org.junit.Assert.assertEquals("depuis $start : $trail", 0, posters.first())
            org.junit.Assert.assertTrue("une ligne par appui : $trail", posters.zipWithNext().all { (a, b) -> b > a })
        }
    }
}
