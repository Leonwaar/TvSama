package fr.nekotv

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Page de rangées sous la souris, dans une vraie scène Compose de bureau : la molette verticale
 * fait défiler la page même au-dessus d'une rangée ; un geste horizontal, Maj + molette ou un
 * glisser fait défiler la rangée ; une carte glissée ne s'ouvre pas.
 */
@OptIn(ExperimentalComposeUiApi::class)
class WheelRowSceneTest {
    private lateinit var page: LazyListState
    private lateinit var row: LazyListState
    private var clicks = 0

    private fun scene() = ImageComposeScene(800, 600, Density(1f)) {
        page = androidx.compose.foundation.lazy.rememberLazyListState()
        row = androidx.compose.foundation.lazy.rememberLazyListState()
        LazyColumn(state = page) {
            items(8) { index ->
                if (index == 0) WheelLazyRow(Modifier.height(200.dp), state = row) {
                    items(30) { Box(Modifier.size(150.dp, 200.dp).clickable { clicks++ }) }
                } else Box(Modifier.size(800.dp, 200.dp))
            }
        }
    }

    private fun ImageComposeScene.settle() { repeat(40) { render(it * 16L * 1_000_000) } }
    private fun ImageComposeScene.wheel(x: Float, y: Float, shift: Boolean = false) {
        sendPointerEvent(PointerEventType.Scroll, Offset(300f, 100f), scrollDelta = Offset(x, y), type = PointerType.Mouse,
            keyboardModifiers = PointerKeyboardModifiers(isShiftPressed = shift))
        settle()
    }
    private fun rowOffset() = row.firstVisibleItemIndex * 150 + row.firstVisibleItemScrollOffset

    @Test fun laMoletteVerticaleFaitDefilerLaPageAuDessusDUneRangee() {
        val scene = scene(); scene.settle()
        repeat(3) { scene.wheel(0f, 1f) }
        assertEquals(0, rowOffset())
        assertTrue("la page a défilé", page.firstVisibleItemIndex > 0 || page.firstVisibleItemScrollOffset > 0)
        scene.close()
    }

    @Test fun unGesteHorizontalOuMajMoletteFaitDefilerLaRangee() {
        val scene = scene(); scene.settle()
        scene.wheel(1f, 0f)
        val afterSwipe = rowOffset()
        assertTrue("geste horizontal : $afterSwipe", afterSwipe > 0)
        scene.wheel(0f, 1f, shift = true)
        assertTrue("Maj + molette", rowOffset() > afterSwipe)
        assertEquals("la page n'a pas bougé", 0, page.firstVisibleItemIndex)
        scene.close()
    }

    @Test fun glisserLaRangeeLaDeplaceSansOuvrirLaCarte() {
        val scene = scene(); scene.settle()
        val primary = PointerButtons(isPrimaryPressed = true)
        scene.sendPointerEvent(PointerEventType.Press, Offset(400f, 100f), type = PointerType.Mouse, buttons = primary, button = PointerButton.Primary)
        for (x in 390 downTo 200 step 10) scene.sendPointerEvent(PointerEventType.Move, Offset(x.toFloat(), 102f), type = PointerType.Mouse, buttons = primary)
        scene.sendPointerEvent(PointerEventType.Release, Offset(200f, 102f), type = PointerType.Mouse, buttons = PointerButtons(), button = PointerButton.Primary)
        scene.settle()
        assertTrue("la rangée a suivi la souris : ${rowOffset()}", rowOffset() in 150..250)
        assertEquals("pas d'ouverture de carte", 0, clicks)
        scene.sendPointerEvent(PointerEventType.Press, Offset(400f, 100f), type = PointerType.Mouse, buttons = primary, button = PointerButton.Primary)
        scene.sendPointerEvent(PointerEventType.Release, Offset(400f, 100f), type = PointerType.Mouse, buttons = PointerButtons(), button = PointerButton.Primary)
        scene.settle()
        assertEquals("un simple clic ouvre toujours la carte", 1, clicks)
        scene.close()
    }
}
