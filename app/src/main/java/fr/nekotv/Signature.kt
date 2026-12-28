package fr.nekotv

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** The author's GitHub page, behind the signature under the logo. */
internal const val AUTHOR_URL = "https://github.com/Leonwaar"
internal const val SIGNATURE = "Made by Leonwaar <3"
private const val AUTHOR = "Leonwaar"
private val SignaturePink = Color(0xFFFF79B9)
private val EarInside = Color(0xFFFFD3E8)

/**
 * The signature under the logo: small and pink, in bold, a link to the author's GitHub. Tapped or
 * clicked only (phone, PC): it takes no focus, so the remote never stops on it. On a strong device,
 * two pixel cat ears sit on « Leonwaar » and slowly fold and rise again (see [CatEars]).
 */
@Composable
internal fun MadeBy() {
    val context = LocalContext.current
    val ears = remember {
        CatEars.enabled(LowResourceDevice.isLowResource(context), Runtime.getRuntime().availableProcessors(), PlayerBuffers.totalMemory(context))
    }
    Signature(ears = ears, animated = MotionEnabled.current, onOpen = { openAuthorPage(context) })
}

/** The signature itself, without the device checks: [frame] fixes the ears' pose (previews, tests). */
@Composable
internal fun Signature(ears: Boolean, animated: Boolean, onOpen: () -> Unit, frame: Int? = null) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    // Read while drawing only: a new pose repaints these few pixels, nothing is recomposed.
    val step = remember { mutableIntStateOf(0) }
    if (ears && animated && frame == null) LaunchedEffect(Unit) {
        var index = 0
        while (true) {
            step.intValue = index
            delay(CatEars.STEPS[index].holdMs)
            index = (index + 1) % CatEars.STEPS.size
        }
    }
    Text(SIGNATURE, color = SignaturePink, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1,
        onTextLayout = { layout = it },
        modifier = Modifier
            .then(if (ears) Modifier.padding(top = CatEars.HEADROOM_DP.dp) else Modifier)
            .drawBehind {
                val text = layout ?: return@drawBehind
                if (!ears) return@drawBehind
                val pose = frame?.let { CatEars.Step(it, it, 0) } ?: if (animated) CatEars.STEPS[step.intValue] else CatEars.STEPS[0]
                drawEars(text, pose)
            }
            .pointerHoverIcon(PointerIcon.Hand)
            .pointerInput(Unit) { detectTapGestures { onOpen() } })
}

private fun DrawScope.drawEars(text: TextLayoutResult, pose: CatEars.Step) {
    val start = SIGNATURE.indexOf(AUTHOR)
    val left = text.getHorizontalPosition(start, true)
    val right = text.getHorizontalPosition(start + AUTHOR.length, true)
    val pixel = maxOf(1f, kotlin.math.round(CatEars.PIXEL_DP.dp.toPx()))
    val earWidth = CatEars.WIDTH * pixel
    val earHeight = CatEars.HEIGHT * pixel
    // On top of the capitals, one pixel above them.
    val base = kotlin.math.round(text.firstBaseline - 10.sp.toPx() * .72f) - pixel
    val inset = (right - left) * .06f
    val leftX = kotlin.math.round(left + inset)
    val rightX = kotlin.math.round(right - inset - earWidth)
    drawEar(CatEars.FRAMES[pose.left], Offset(leftX, base - earHeight), pixel, mirrored = false)
    drawEar(CatEars.FRAMES[pose.right], Offset(rightX, base - earHeight), pixel, mirrored = true)
}

private fun DrawScope.drawEar(rows: List<String>, origin: Offset, pixel: Float, mirrored: Boolean) {
    val size = Size(pixel, pixel)
    for ((y, row) in rows.withIndex()) for ((x, cell) in row.withIndex()) {
        val color = when (cell) { '#' -> SignaturePink; 'o' -> EarInside; else -> continue }
        val column = if (mirrored) row.length - 1 - x else x
        drawRect(color, Offset(origin.x + column * pixel, origin.y + y * pixel), size)
    }
}

internal fun openAuthorPage(context: android.content.Context) {
    runCatching {
        context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(AUTHOR_URL))
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/**
 * Two 8-bit cat ears, 8×7 pixels each, drawn as a few squares rather than an animated picture:
 * about one repaint a second (eight poses over six seconds), only where it costs nothing.
 */
internal object CatEars {
    const val WIDTH = 8
    const val HEIGHT = 7
    const val PIXEL_DP = 1.3f
    /** Room above the text for the ears (the rest overlaps the line spacing above). */
    const val HEADROOM_DP = 5

    /** Left ear, from up to folded flat (relaxed, « airplane » ears); the right one is its mirror. */
    val FRAMES: List<List<String>> = listOf(
        listOf("..#.....", "..##....", ".#o#....", ".#oo#...", "#ooo##..", "#ooooo#.", "########"),
        listOf("........", ".##.....", ".#o#....", "#oo##...", "#oooo#..", "#ooooo#.", "########"),
        listOf("........", "........", "........", "###.....", "#oo###..", "#ooooo#.", "########"),
        listOf("........", "........", "........", "........", "####....", "#oooo##.", "########"),
    )

    /** One pose: each ear's frame and how long it is held. The right ear follows a step behind. */
    data class Step(val left: Int, val right: Int, val holdMs: Long)

    val STEPS = listOf(
        Step(0, 0, 3_200), Step(1, 0, 180), Step(2, 1, 180), Step(3, 2, 180),
        Step(3, 3, 1_600), Step(2, 3, 200), Step(1, 2, 200), Step(0, 1, 200),
    )

    /** A strong device only: not the light mode, four cores or more and 4 GB of memory or more. */
    fun enabled(lowResource: Boolean, cores: Int, totalMemory: Long): Boolean =
        !lowResource && cores >= 4 && totalMemory >= 4L * 1024 * 1024 * 1024
}
