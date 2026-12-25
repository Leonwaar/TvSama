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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Souris (PC, ou Android TV avec une souris) sur une rangée horizontale :
 * - la molette verticale reste à la page, qui défile sans s'arrêter sur les rangées ;
 * - un geste horizontal (pavé tactile, molette inclinable, Maj + molette) fait défiler la rangée
 *   avec une glissade douce ; à son bout, il est laissé à la page ;
 * - glisser la rangée bouton enfoncé la déplace au pas de la souris, sans ouvrir la carte lâchée.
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
                val delta = wheelDelta(change.scrollDelta.x, change.scrollDelta.y, event.keyboardModifiers.isShiftPressed, reverse) * step
                if (delta == 0f || !(if (delta > 0) state.canScrollForward else state.canScrollBackward)) continue
                change.consume()
                glide.add(delta, scope)
            }
        }
    }.pointerInput(state, reverse) {
        val slop = viewConfiguration.touchSlop
        awaitPointerEventScope {
            while (true) {
                val press = awaitPointerEvent(PointerEventPass.Initial)
                if (press.type != PointerEventType.Press || !press.buttons.isPrimaryPressed) continue
                val down = press.changes.firstOrNull()?.takeIf { it.type == PointerType.Mouse } ?: continue
                var travelled = Offset.Zero
                var dragging = false
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) { if (dragging) change.consume(); break }
                    val move = change.positionChange()
                    if (!dragging) {
                        travelled += move
                        dragging = abs(travelled.x) > slop && abs(travelled.x) > abs(travelled.y)
                        if (!dragging && abs(travelled.y) > slop) break // a vertical drag is not ours
                        if (!dragging) continue
                    }
                    change.consume()
                    state.dispatchRawDelta(if (reverse) move.x else -move.x)
                }
            }
        }
    }
}

/** Pas d'un cran de molette : un peu plus d'une affiche sur huit. */
internal const val WHEEL_STEP_DP = 120

/**
 * Cran de molette vers le défilement d'une rangée : seulement un geste horizontal (le sens
 * dominant est horizontal), ou Maj + molette ; une molette verticale reste à la page (0).
 */
internal fun wheelDelta(x: Float, y: Float, shift: Boolean, reverse: Boolean): Float {
    val d = when {
        abs(x) > abs(y) -> x
        shift -> y
        else -> 0f
    }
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

/** horizontalScroll avec les gestes horizontaux de la souris (voir [horizontalWheel]). */
fun Modifier.wheelHorizontalScroll(): Modifier = composed {
    val state = rememberScrollState()
    horizontalWheel(state).horizontalScroll(state)
}

/** LazyRow qui défile aussi avec les gestes horizontaux de la souris (voir [horizontalWheel]). */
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
