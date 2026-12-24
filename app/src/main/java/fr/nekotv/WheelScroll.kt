package fr.nekotv

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.MutatePriority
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Molette d'une souris (PC, ou Android TV avec une souris) sur une rangée horizontale : sous le
 * pointeur, la rangée défile d'abord, dans les deux sens, avec une glissade douce. Arrivée à son
 * bout dans ce sens, elle laisse la molette à la page, qui défile alors normalement.
 */
fun Modifier.horizontalWheel(state: ScrollableState, reverse: Boolean = false): Modifier = composed {
    val scope = rememberCoroutineScope()
    val glide = remember(state) { WheelGlide(state) }
    pointerInput(state, reverse) {
        val step = WHEEL_STEP_DP.dp.toPx()
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type != PointerEventType.Scroll || event.keyboardModifiers.isCtrlPressed) continue
                val change = event.changes.firstOrNull() ?: continue
                if (change.isConsumed) continue
                val delta = wheelDelta(change.scrollDelta.x, change.scrollDelta.y, reverse) * step
                if (delta == 0f || !(if (delta > 0) state.canScrollForward else state.canScrollBackward)) continue
                change.consume()
                glide.add(delta, scope)
            }
        }
    }
}

/** Pas d'un cran de molette : un peu plus d'une affiche sur huit. */
internal const val WHEEL_STEP_DP = 120

/** Cran de molette vers le défilement horizontal : le sens dominant, inversé pour une rangée inversée. */
internal fun wheelDelta(x: Float, y: Float, reverse: Boolean): Float {
    val d = if (abs(x) > abs(y)) x else y
    return if (reverse) -d else d
}

/** Les crans s'additionnent : une seule glissade vers la somme, relancée à chaque cran. */
private class WheelGlide(private val state: ScrollableState) {
    private var remaining = 0f
    private var job: Job? = null

    fun add(delta: Float, scope: CoroutineScope) {
        // Changement de sens : on repart de zéro au lieu de finir l'élan précédent.
        if (remaining != 0f && (remaining > 0) != (delta > 0)) remaining = 0f
        remaining += delta
        job?.cancel()
        job = scope.launch {
            val target = remaining
            state.scroll(MutatePriority.UserInput) {
                var previous = 0f
                animate(0f, target, animationSpec = tween(220, easing = LinearOutSlowInEasing)) { value, _ ->
                    val wanted = value - previous
                    val used = scrollBy(wanted)
                    previous = value
                    remaining -= wanted
                    if (abs(used - wanted) > .5f) { remaining = 0f; throw CancellationException() }
                }
            }
            remaining = 0f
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
