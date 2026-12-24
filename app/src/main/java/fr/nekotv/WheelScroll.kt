package fr.nekotv

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/**
 * Molette verticale d'une souris (PC, ou Android TV avec une souris) sur une rangée horizontale :
 * elle fait défiler la rangée quand rien autour ne l'a utilisée. Dans une page qui défile, la
 * molette garde la page ; dans la barre du lecteur ou un sélecteur, elle fait défiler la rangée.
 */
fun Modifier.horizontalWheel(state: ScrollableState, reverse: Boolean = false): Modifier = pointerInput(state, reverse) {
    val step = 64.dp.toPx()
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Final)
            if (event.type != PointerEventType.Scroll || event.keyboardModifiers.isCtrlPressed) continue
            val change = event.changes.firstOrNull() ?: continue
            val delta = change.scrollDelta
            if (change.isConsumed || abs(delta.y) <= abs(delta.x)) continue
            val used = state.dispatchRawDelta((if (reverse) -delta.y else delta.y) * step)
            if (used != 0f) change.consume()
        }
    }
}

/** horizontalScroll avec la molette verticale (voir [horizontalWheel]). */
fun Modifier.wheelHorizontalScroll(): Modifier = composed {
    val state = rememberScrollState()
    horizontalWheel(state).horizontalScroll(state)
}

/** LazyRow qui défile aussi avec la molette verticale (voir [horizontalWheel]). */
@Composable
fun WheelLazyRow(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    reverseLayout: Boolean = false,
    horizontalArrangement: Arrangement.Horizontal = if (!reverseLayout) Arrangement.Start else Arrangement.End,
    verticalAlignment: Alignment.Vertical = Alignment.Top,
    content: LazyListScope.() -> Unit,
) = LazyRow(modifier.horizontalWheel(state, reverseLayout), state, contentPadding, reverseLayout, horizontalArrangement, verticalAlignment, content = content)
