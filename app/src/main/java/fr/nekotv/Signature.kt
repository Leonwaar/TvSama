package fr.nekotv

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.Image
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import kotlin.math.roundToInt
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay

/** The author's GitHub page, behind the signature under the logo. */
internal const val AUTHOR_URL = "https://github.com/Leonwaar"
internal const val SIGNATURE = "Made by Leonwaar <3"
private const val AUTHOR = "Leonwaar"
private val SignaturePink = Color(0xFFFF79B9)

/**
 * The logo: the witch (a vector, sharp at every size) and beside her the name, with the signature
 * set just above « TvSama », both starting at the T; the cat ears sit on top of everything. The
 * signature is small and pink, in bold, a link to the author's GitHub: tapped or clicked only
 * (phone, PC), it takes no focus, so the remote never stops on it. Two pixel cat ears sit at the
 * ends of « Leonwaar » and twitch or fold now and then (see [CatEars]), on every device: light
 * enough for a weak projector. [frame] fixes the ears' pose (previews, tests).
 */
@Composable
internal fun BrandLockup(compact: Boolean = false, modifier: Modifier = Modifier, frame: Int? = null) {
    val context = LocalContext.current
    val size = if (compact) 20.sp else 25.sp
    val gap = if (compact) 5.dp else 7.dp
    // Placed from the letters' own lines (baselines), the same with every font and platform: the
    // name's capitals [NAME_GAP] under the signature's baseline, and the witch sized and placed so
    // that her hat reaches the top of « Made by » and her broom rests on the name's baseline. The
    // block ends at that baseline (the name has no descender), so the header centres what is seen.
    Layout(modifier = modifier, content = {
        Image(painterResource(R.drawable.tvsama_brand), contentDescription = null)
        Signature(ears = true, animated = true, onOpen = { openAuthorPage(context) }, frame = frame)
        Text("TvSama", color = Color.White, fontSize = size, fontWeight = FontWeight.Black, maxLines = 1)
    }) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val signature = measurables[1].measure(loose)
        val name = measurables[2].measure(loose)
        val signatureBaseline = signature[LastBaseline].takeIf { it != AlignmentLine.Unspecified } ?: signature.height
        val nameBaseline = name[FirstBaseline].takeIf { it != AlignmentLine.Unspecified } ?: name.height
        val capTop = nameBaseline - (size.toPx() * CAP_HEIGHT).roundToInt()
        val nameY = signatureBaseline + NAME_GAP.roundToPx() - capTop
        // From the top of « Made by » to the name's baseline: the drawing's own height.
        val drawingTop = signatureBaseline - (SIGNATURE_SIZE.toPx() * CAP_HEIGHT).roundToInt()
        val drawingBottom = nameY + nameBaseline
        val icon = ((drawingBottom - drawingTop) / (WITCH_BOTTOM - WITCH_TOP)).roundToInt().coerceAtLeast(1)
        val witch = measurables[0].measure(androidx.compose.ui.unit.Constraints.fixed(icon, icon))
        val iconY = drawingBottom - (icon * WITCH_BOTTOM).roundToInt()
        val textX = icon + gap.roundToPx()
        val width = (textX + maxOf(signature.width, name.width)).coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = maxOf(signature.height, drawingBottom + 1.dp.roundToPx()).coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(width, height) {
            witch.place(0, iconY)
            signature.place(textX, 0)
            name.place(textX, nameY)
        }
    }
}

/** Size of « Made by Leonwaar <3 ». */
private val SIGNATURE_SIZE = 10.sp
/** Where the witch's drawing starts and ends in her 176-unit square (tvsama_brand.xml): hat tip, broom. */
private const val WITCH_TOP = 33.8f / 176f
private const val WITCH_BOTTOM = 149.2f / 176f

/** From the signature's baseline to the top of the name's capitals. */
private val NAME_GAP = 4.dp
/** Height of a capital, as a share of the font size (Roboto, Noto Sans: about 0.71). */
private const val CAP_HEIGHT = .71f

/** The signature itself, without the device checks: [frame] fixes the ears' pose (previews, tests). */
@Composable
internal fun Signature(ears: Boolean, animated: Boolean, onOpen: () -> Unit, frame: Int? = null) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    // Read while drawing only: a new pose repaints these few pixels, nothing is recomposed.
    val left = remember { mutableIntStateOf(0) }
    val right = remember { mutableIntStateOf(0) }
    if (ears && animated && frame == null) {
        // Only while the app is on screen: in the background, or a window minimised, nothing wakes up.
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        var shown by remember { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
        DisposableEffect(lifecycle) {
            val observer = LifecycleEventObserver { _, _ -> shown = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) }
            lifecycle.addObserver(observer)
            onDispose { lifecycle.removeObserver(observer) }
        }
        if (shown) {
            // Each ear on its own, at its own random pace: never the same move at the same time.
            LaunchedEffect(Unit) { CatEars.live(left, kotlin.random.Random(System.nanoTime())) }
            LaunchedEffect(Unit) { CatEars.live(right, kotlin.random.Random(System.nanoTime() xor 0x5DEECE66DL)) }
        }
    }
    Box {
        // The ears in a layer of their own: a new pose redraws two small pictures, not the text
        // nor the screen around it; nothing is measured or recomposed.
        if (ears) Spacer(Modifier.matchParentSize().earRoom().graphicsLayer().drawBehind {
            drawEars(layout ?: return@drawBehind, frame ?: left.intValue, frame ?: right.intValue)
        })
        Text(SIGNATURE, color = SignaturePink, fontSize = SIGNATURE_SIZE, fontWeight = FontWeight.Bold, maxLines = 1,
            onTextLayout = { layout = it },
            modifier = Modifier
                .then(if (ears) Modifier.padding(top = CatEars.HEADROOM_DP.dp) else Modifier)
                .pointerHoverIcon(PointerIcon.Hand)
                .pointerInput(Unit) { detectTapGestures { onOpen() } })
    }
}

/** Whole device pixels per ear pixel: sharp squares at every density. */
private fun Density.earPixel(): Int = maxOf(1, kotlin.math.round(CatEars.PIXEL_DP.dp.toPx()).toInt())

/**
 * The ears' layer reaches a whole ear above the signature (the layout keeps the signature's size):
 * all it draws lies inside it, so a partial redraw of the screen never leaves an old pose behind.
 */
private fun Modifier.earRoom() = layout { measurable, constraints ->
    val room = CatEars.HEIGHT * earPixel()
    val placeable = measurable.measure(Constraints.fixed(constraints.maxWidth, constraints.maxHeight + room))
    layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(0, -room) }
}

/** One ear at each end of « Leonwaar », just above its capitals, mirror images of each other. */
private fun DrawScope.drawEars(text: TextLayoutResult, leftFrame: Int, rightFrame: Int) {
    val start = SIGNATURE.indexOf(AUTHOR)
    val left = text.getHorizontalPosition(start, true)
    val right = text.getHorizontalPosition(start + AUTHOR.length, true)
    // Whole positions too; the text starts below the layer's room and the headroom.
    val pixel = earPixel()
    val size = IntSize(CatEars.WIDTH * pixel, CatEars.HEIGHT * pixel)
    val textTop = size.height + CatEars.HEADROOM_DP.dp.roundToPx()
    val top = textTop + kotlin.math.round(text.firstBaseline - 10.sp.toPx() * .72f).toInt() - pixel - size.height
    // Centred on the word: the same margin on both sides, whatever the rounding of the glyphs.
    val margin = kotlin.math.round(pixel * .5f).toInt()
    val leftX = kotlin.math.round(left).toInt() + margin
    val rightX = kotlin.math.round(right).toInt() - margin - size.width
    drawEar(CatEars.picture(leftFrame, mirrored = false), IntOffset(leftX, top), size)
    drawEar(CatEars.picture(rightFrame, mirrored = true), IntOffset(rightX, top), size)
}

/** One ear: its picture, enlarged without smoothing (each of its pixels stays a sharp square). */
private fun DrawScope.drawEar(picture: ImageBitmap, origin: IntOffset, size: IntSize) =
    drawImage(picture, dstOffset = origin, dstSize = size, filterQuality = FilterQuality.None)

internal fun openAuthorPage(context: android.content.Context) {
    runCatching {
        context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(AUTHOR_URL))
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/**
 * Two 8-bit cat ears, 11×10 pixels each, rounded on the outside: a mauve-grey outline, grey fur
 * with a light edge, a two-tone pink inside and a white tuft, in the signature's colours. Each
 * pose is drawn once into a tiny picture (11×10 pixels, a few hundred bytes), then only shown:
 * two picture draws in a layer of their own per change. Each ear lives on its own: long rests,
 * little twitches, now and then a fold; about one repaint a second, only while the app is shown.
 */
internal object CatEars {
    const val WIDTH = 11
    const val HEIGHT = 9
    const val PIXEL_DP = .75f
    /** Room above the text for the ears (the rest overlaps the line spacing above). */
    const val HEADROOM_DP = 5
    /** The pose of an ear at rest. */
    const val UP = 0

    /** d outline, g fur, l light fur, p pink, P deep pink, w tuft. */
    val PALETTE: Map<Char, Color> = mapOf(
        'd' to Color(0xFF6B5F70), 'g' to Color(0xFFA99CAD), 'l' to Color(0xFFD8CEDB),
        'p' to Color(0xFFFFB3D4), 'P' to SignaturePink, 'w' to Color(0xFFFFF1F7),
    )

    /**
     * Left ear, from up to folded flat (it bends sideways, like relaxed ears); the right one is its
     * mirror. A cat's ear, wider than tall: a blunt tip leaning out, the inner edge widening into the base.
     */
    val FRAMES: List<List<String>> = listOf(
        listOf(
            "...dd......", "...dld.....", "..dlgpd....", "..dlppgd...", ".dlpPPpgd..",
            ".dgpPPPpgd.", "dlgpPPPpwgd", "dgppPPpwwgd", "dgggggggggd",
        ),
        listOf(
            "...........", "..dd.......", "..dlgd.....", ".dlgppgd...", ".dlpPPpgd..",
            "dgpPPPppgd.", "dgppPPpwwgd", "dgppPPpwwgd", "dgggggggggd",
        ),
        listOf(
            "...........", "...........", "...........", "...........", ".ddd.......",
            "dlggddd....", "dgpPPpggdd.", "dgppPPpwwgd", "dgggggggggd",
        ),
        listOf(
            "...........", "...........", "...........", "...........", "...........",
            "...........", ".dddd......", "dlgpPpgdddd", "dgggggggggd",
        ),
    )

    /** Each pose, then its mirror, drawn the first time it is shown (on the UI thread, which alone draws). */
    private val pictures = arrayOfNulls<ImageBitmap>(FRAMES.size * 2)

    fun picture(frame: Int, mirrored: Boolean): ImageBitmap {
        val pose = frame.coerceIn(FRAMES.indices)
        val index = pose * 2 + if (mirrored) 1 else 0
        return pictures[index] ?: draw(FRAMES[pose], mirrored).also { pictures[index] = it }
    }

    private fun draw(rows: List<String>, mirrored: Boolean): ImageBitmap {
        val picture = ImageBitmap(WIDTH, HEIGHT)
        val canvas = androidx.compose.ui.graphics.Canvas(picture)
        val paint = Paint().apply { isAntiAlias = false }
        for ((y, row) in rows.withIndex()) for ((x, cell) in row.withIndex()) {
            paint.color = PALETTE[cell] ?: continue
            val column = if (mirrored) WIDTH - 1 - x else x
            canvas.drawRect(column.toFloat(), y.toFloat(), column + 1f, y + 1f, paint)
        }
        return picture
    }

    /**
     * One ear's next moves after a rest, as (pose, how long it is held) pairs, back up at the end:
     * a twitch (sometimes twice), half a fold, or a full fold held for a while.
     */
    fun moves(random: kotlin.random.Random): List<Pair<Int, Long>> {
        val rest = UP to random.nextLong(2_200, 7_000)
        val quick = { random.nextLong(70, 130) }
        val slow = { random.nextLong(110, 190) }
        val gesture = when (random.nextInt(10)) {
            in 0..3 -> listOf(1 to quick(), UP to quick())
            in 4..5 -> listOf(1 to quick(), UP to random.nextLong(90, 160), 1 to quick(), UP to quick())
            in 6..7 -> listOf(1 to slow(), 2 to random.nextLong(300, 900), 1 to slow(), UP to slow())
            else -> listOf(1 to slow(), 2 to slow(), 3 to random.nextLong(700, 2_000), 2 to slow(), 1 to slow(), UP to slow())
        }
        return listOf(rest) + gesture
    }

    /** Plays [moves] on [pose] for as long as the signature is on screen, starting at a random moment. */
    suspend fun live(pose: androidx.compose.runtime.MutableIntState, random: kotlin.random.Random) {
        pose.intValue = UP
        delay(random.nextLong(300, 3_000))
        while (true) for ((frame, hold) in moves(random)) { pose.intValue = frame; delay(hold) }
    }
}
