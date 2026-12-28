package fr.nekotv

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.ui.graphics.graphicsLayer
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.load.engine.DiskCacheStrategy
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

private val ThemeBackground = compositionLocalOf { Color(0xFF050505) }
val MotionEnabled = compositionLocalOf { true }

/** The platform's focus placement (a pivot on TV), reached without the scroll animation. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private class InstantBringIntoView(private val placement: androidx.compose.foundation.gestures.BringIntoViewSpec) :
    androidx.compose.foundation.gestures.BringIntoViewSpec {
    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override val scrollAnimationSpec: androidx.compose.animation.core.AnimationSpec<Float> = androidx.compose.animation.core.snap()
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
        placement.calculateScrollDistance(offset, size, containerSize)
}
val CompactPosters = compositionLocalOf { false }
val ProviderAvailabilityRevision = compositionLocalOf { 0 }
/** "VF" shows French titles, "VOSTFR" the original (romanised when Japanese). */
val LocalTitleLanguage = compositionLocalOf { "VF" }
val Ink: Color @Composable get() = ThemeBackground.current
val Muted = Color(0xFFB8B8B8)
val Line = Color(0xFF303030)
val SourceGreen = Color(0xFF68DE96)
val Accent = Color(0xFFC8F36B)
val Aqua = Color(0xFF71E4E8)
val Violet = Color(0xFFBCA7FF)
val Coral = Color(0xFFFF9A8B)
val Gold = Color(0xFFFFD166)

private val CATEGORY_ITEMS = listOf(
    "Tous" to Accent,
    "Films" to Coral,
    "Séries" to Aqua,
    "Animation" to Violet,
    "TV" to Gold,
    "Diffusions en direct" to Gold
)

/** Maximum decoded dimensions for poster artwork to keep the heap footprint sane on 1 GB projectors. */
private const val POSTER_DECODE_WIDTH = 320
private const val POSTER_DECODE_HEIGHT = 480

/** One readable line per source; never repeats the provider or the version twice. */
internal fun sourceLabel(video: VideoSource, fallbackLanguage: String, contentTitle: String = ""): String {
    val version = video.language.takeIf { it in listOf("VF", "VOSTFR") } ?: fallbackLanguage
    if (video.provider == "Torrentio") {
        val name = contentTitle.ifBlank { video.name.lineSequence().firstOrNull().orEmpty().take(48) }
        val availability = video.seeders.takeIf { it >= 0 }?.let { "$it pairs" } ?: "ping —"
        // Multi-audio releases are checked by the player itself: a release without the requested
        // audio is recorded (TorrentTrackVerdicts), dropped and the next source starts.
        return listOf(name, video.quality, availability, version).joinToString(" · ")
    }
    val base = if (video.name.startsWith(video.provider, ignoreCase = true) || video.provider.isBlank()) video.name
        else listOf(video.provider, video.name).filter { it.isNotBlank() }.joinToString(" · ")
    val transport = when (video.mimeType) {
        VIDRIFT_MIME_TYPE -> "Lecteur intégré"
        else -> "${video.latencyMs.takeIf { it > 0 } ?: "?"} ms"
    }
    return listOf(base, version.takeUnless { base.contains(it, true) }.orEmpty(), video.quality, transport)
        .filter { it.isNotBlank() }.joinToString(" · ")
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun SamaTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val preferences = remember { context.getSharedPreferences("tvsama_settings", 0) }
    val lowResource = LowResourceDevice.disableAnimations(context)
    var oled by remember { mutableStateOf(preferences.getBoolean("oled", false)) }
    var motion by remember { mutableStateOf(preferences.getBoolean("motion", !lowResource)) }
    var compact by remember { mutableStateOf(preferences.getString("density", "Confort") == "Compact") }
    DisposableEffect(preferences) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == "oled") oled = preferences.getBoolean("oled", false)
            if (key == null || key == "motion") motion = preferences.getBoolean("motion", !lowResource)
            if (key == null || key == "density") compact = preferences.getString("density", "Confort") == "Compact"
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    // Without animations, moving the focus scrolls in one frame: the animated scroll re-measured and
    // redrew the whole list on each of its 15–20 frames, the main cost of remote navigation on a projector.
    val focusScroll = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
    val instantScroll = remember(focusScroll) { InstantBringIntoView(focusScroll) }
    CompositionLocalProvider(ThemeBackground provides if (oled) Color.Black else Color(0xFF141414),
        MotionEnabled provides motion, CompactPosters provides compact,
        androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides if (motion) focusScroll else instantScroll) {
    MaterialTheme(colorScheme = darkColorScheme(
        primary = Color.White, onPrimary = Color.Black, background = Ink,
        surface = Ink, onSurface = Color.White, onBackground = Color.White,
        secondary = Accent, surfaceVariant = Color(0xFF141414), onSurfaceVariant = Muted,
        outline = Line
    ), typography = AppFont.apply(Typography(
        headlineLarge = androidx.compose.ui.text.TextStyle(fontFamily = AppFont.Sans, fontWeight = FontWeight.Bold, fontSize = 34.sp),
        titleLarge = androidx.compose.ui.text.TextStyle(fontFamily = AppFont.Sans, fontWeight = FontWeight.SemiBold, fontSize = 22.sp),
        bodyLarge = androidx.compose.ui.text.TextStyle(fontFamily = AppFont.Sans, fontSize = 16.sp, lineHeight = 24.sp),
        bodyMedium = androidx.compose.ui.text.TextStyle(fontFamily = AppFont.Sans, fontSize = 14.sp, lineHeight = 21.sp)
    )), content = content)
    }
}

@Composable
fun Action(label: String, modifier: Modifier = Modifier, selected: Boolean = false, primary: Boolean = false, enabled: Boolean = true,
    tight: Boolean = false, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val motion = MotionEnabled.current
    val white = focused || pressed || primary
    val background by animateColorAsState(
        if (primary && !focused) Accent else if (white && enabled) Color.White else Color.Transparent,
        animationSpec = if (motion) tween(150) else snap(), label = "actionBackground")
    val foreground by animateColorAsState(if (!enabled) Muted.copy(alpha = .45f) else if (white) Color.Black else Color.White,
        animationSpec = if (motion) tween(150) else snap(), label = "actionForeground")
    
    val scale by animateFloatAsState(if (focused && motion) 1.03f else 1f, 
        animationSpec = if (motion) tween(150) else snap(), label = "actionScale")

    Box(modifier
        .graphicsLayer { 
            scaleX = scale
            scaleY = scale 
        }
        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
        .onFocusChanged { focused = it.isFocused }
        .clip(RoundedCornerShape(8.dp))
        .background(background)
        .border(if (focused) 3.dp else if (selected || primary) 2.dp else 1.dp,
            if (enabled && focused && primary) Accent else if (enabled && focused) Color.White else if (enabled && primary) Accent else if (enabled && selected) Color.White else Line, RoundedCornerShape(8.dp))
        .clickable(interactionSource = interaction, indication = LocalIndication.current, enabled = enabled, role = Role.Button, onClick = onClick)
        .padding(horizontal = if (tight) 4.dp else 18.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
        Text(label, color = foreground,
            fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A square icon button (menu, éclair…); with a [label], the same box widened around icon and text (« Rechercher »). */
@Composable
fun IconAction(@androidx.annotation.DrawableRes icon: Int, description: String,
               modifier: Modifier = Modifier, tint: Color = Color.White,
               iconSize: Dp = 24.dp, label: String? = null, selected: Boolean = false, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val motion = MotionEnabled.current
    val scale by animateFloatAsState(if (focused && motion) 1.06f else 1f,
        animationSpec = if (motion) tween(150) else snap(), label = "iconActionScale")
    Box(modifier
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
        .onFocusChanged { focused = it.isFocused }
        .clip(RoundedCornerShape(8.dp))
        .background(if (focused) Color(0xFF454545) else Color(0xFF171717))
        // Selected (a strip it opened, a timer it runs): the white edge of a selected Action.
        .border(if (focused) 3.dp else if (selected) 2.dp else 1.dp, if (focused || selected) Color.White else Line, RoundedCornerShape(8.dp))
        .semantics { contentDescription = description }
        .clickable(role = Role.Button, onClick = onClick)
        .then(if (label != null) Modifier.padding(horizontal = 14.dp) else Modifier), contentAlignment = Alignment.Center) {
        if (label == null) Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(iconSize))
        else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
            Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

private val tmdbSize = Regex("""(?<=/t/p/)(w\d+|original)(?=/)""")
private val kitsuPoster = Regex("""(?<=/poster_image/)(large|original|medium)(?=\.)""")

/**
 * Asks the image CDN for the smallest rendition that still covers the decoded size: a card
 * decoded at 240 px no longer downloads a 500–780 px poster (half the bytes and decode work,
 * identical pixels on screen). Other hosts are left untouched.
 */
internal fun artworkUrlFor(url: String, decodeWidth: Int, banner: Boolean): String = when {
    "/t/p/" in url && ("tmdb.org" in url || "themoviedb.org" in url) -> {
        val sizes = if (banner) listOf(300, 780, 1280) else listOf(154, 185, 342, 500, 780)
        val target = sizes.firstOrNull { it >= decodeWidth } ?: sizes.last()
        tmdbSize.replace(url) { match ->
            val current = match.value.removePrefix("w").toIntOrNull() ?: Int.MAX_VALUE
            if (current > target) "w$target" else match.value
        }
    }
    "media.kitsu" in url && "/poster_image/" in url && decodeWidth <= 284 -> kitsuPoster.replace(url, "small")
    else -> url
}

/**
 * A poster or banner. Glide fetches and decodes the bitmap (same caches, size and RGB_565 format as
 * before); Compose draws it in the draw phase. No Android view per card: an `AndroidView` with an
 * ImageView in each poster cost a view, its holder and a layout pass for every card of every row.
 */
@Composable
fun Artwork(url: String, title: String, modifier: Modifier = Modifier, crop: Boolean = true, isBanner: Boolean = false,
    /** Hides the picture's detail (an episode not yet seen): a small decode, softly blurred (StillBlur). */
    blurred: Boolean = false) {
    val context = LocalContext.current
    // Low-RAM tuning: cap the decoded bitmap to smaller dimensions and prefer RGB_565 (half the memory
    // of ARGB_8888). Banners (16:10) are decoded at 320×180, posters (2:3) at 240×360; on low-resource
    // hardware the budget is halved again. Resolved once per card, not on each recomposition.
    val request = remember(url, isBanner, blurred) {
        if (url.isBlank()) null else {
            val lowRam = LowResourceDevice.isLowResource(context)
            val (decodeW, decodeH) = if (blurred) StillBlur.DECODE_WIDTH to StillBlur.DECODE_HEIGHT else if (lowRam) {
                if (isBanner) 200 to 112 else 160 to 240
            } else if (isBanner) 320 to 180 else 240 to 360
            Triple(artworkUrlFor(com.streamflixreborn.streamflix.utils.SourceAddresses.rewrite(url), decodeW, isBanner), decodeW, decodeH)
        }
    }
    val image = remember(request) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var failed by remember(request) { mutableStateOf(false) }
    if (request != null) DisposableEffect(request) {
        val (resolvedUrl, decodeW, decodeH) = request
        val target = object : com.bumptech.glide.request.target.CustomTarget<android.graphics.Bitmap>(decodeW, decodeH) {
            override fun onResourceReady(resource: android.graphics.Bitmap, transition: com.bumptech.glide.request.transition.Transition<in android.graphics.Bitmap>?) {
                image.value = (if (blurred) StillBlur.soften(resource) else resource).asImageBitmap()
            }
            // Cleared bitmaps return to Glide's pool: stop drawing them at once.
            override fun onLoadCleared(placeholder: android.graphics.drawable.Drawable?) { image.value = null }
            override fun onLoadFailed(errorDrawable: android.graphics.drawable.Drawable?) { image.value = null; failed = true }
        }
        val requests = runCatching { Glide.with(context) }.getOrNull()
        requests?.asBitmap()?.load(resolvedUrl)?.apply(com.bumptech.glide.request.RequestOptions()
            .override(decodeW, decodeH)
            .format(DecodeFormat.PREFER_RGB_565)
            .diskCacheStrategy(DiskCacheStrategy.ALL)
            .skipMemoryCache(false))?.into(target)
        onDispose { runCatching { requests?.clear(target) } }
    }
    Box(modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xFF151515))
        .semantics { contentDescription = title }
        // Read while drawing: an arriving image repaints this card only, without recomposition.
        .drawWithContent {
            drawContent()
            val bitmap = image.value ?: return@drawWithContent
            drawArtwork(bitmap, crop)
        }, contentAlignment = Alignment.Center) {
        // The initial stands in only when there is no image to show (no address, or it failed).
        if (request == null || failed) Text(title.take(1).uppercase(), color = Line, fontSize = 56.sp, fontWeight = FontWeight.Bold)
    }
}

/** Centre-crop (or fit) of [bitmap] into the drawing area, like ImageView's CENTER_CROP / FIT_CENTER. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawArtwork(bitmap: androidx.compose.ui.graphics.ImageBitmap, crop: Boolean) {
    val sw = bitmap.width.toFloat(); val sh = bitmap.height.toFloat()
    if (sw <= 0f || sh <= 0f || size.width <= 0f || size.height <= 0f) return
    val scale = if (crop) maxOf(size.width / sw, size.height / sh) else minOf(size.width / sw, size.height / sh)
    if (crop) {
        val srcW = (size.width / scale).coerceAtMost(sw); val srcH = (size.height / scale).coerceAtMost(sh)
        drawImage(bitmap,
            srcOffset = androidx.compose.ui.unit.IntOffset(((sw - srcW) / 2).toInt(), ((sh - srcH) / 2).toInt()),
            srcSize = androidx.compose.ui.unit.IntSize(srcW.toInt().coerceAtLeast(1), srcH.toInt().coerceAtLeast(1)),
            dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt()),
            filterQuality = androidx.compose.ui.graphics.FilterQuality.Low)
    } else {
        val dw = sw * scale; val dh = sh * scale
        drawImage(bitmap,
            dstOffset = androidx.compose.ui.unit.IntOffset(((size.width - dw) / 2).toInt(), ((size.height - dh) / 2).toInt()),
            dstSize = androidx.compose.ui.unit.IntSize(dw.toInt(), dh.toInt()),
            filterQuality = androidx.compose.ui.graphics.FilterQuality.Low)
    }
}

/** Room around a poster's picture inside its card ([PosterCard]): the focus outline is drawn there. */
internal val PosterInset = 6.dp

/** How far a row or grid of posters reaches into the page margins: the inset, and room for a focused card's enlargement. */
internal val PosterBleed = 10.dp

/**
 * Widens a row, grid or card by [by] on each side without moving it: its edges, and its clipping,
 * reach into the page margins. Rows and grids of posters use it so that the pictures, not the
 * cards around them, line up with the titles and buttons of the page.
 *
 * - a row of posters: `bleed()` with a content padding of [PosterBleed] − [PosterInset];
 * - a grid: `bleed()` with a content padding of [PosterBleed] (its items stay on the page's edges),
 *   each poster `bleed(PosterInset)` in its cell, the cells spaced 2 × [PosterInset] more.
 */
internal fun Modifier.bleed(by: Dp = PosterBleed): Modifier = layout { measurable, constraints ->
    if (!constraints.hasBoundedWidth) {
        val placeable = measurable.measure(constraints)
        return@layout layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
    val extra = by.roundToPx()
    val width = constraints.maxWidth + 2 * extra
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra, 0) }
}

/** The content padding of a row of posters under [bleed]: the first picture on the page's edge. */
internal val PosterRowPadding = PaddingValues(horizontal = PosterBleed - PosterInset)

/** Width of a card in a row of [count] posters (a fraction: the next one peeks in), the row under [bleed]. */
internal fun posterCardWidth(maxWidth: Dp, count: Float, gap: Dp): Dp = (maxWidth + PosterInset * 2 - gap * count) / count

@Composable
fun PosterCard(anime: Anime, modifier: Modifier = Modifier, query: String = "", selected: Boolean = false,
    /** Another series of the results bears the same name: its year is part of its title. */
    homonym: Boolean = false,
    /** A short label beside the F / S square (« Actuellement », « Dans 3 jours »…), same height, in the card. */
    label: String? = null, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val motion = MotionEnabled.current
    val currentLanguage = LocalTitleLanguage.current
    val shown = remember(anime.id, anime.provider, currentLanguage, homonym, anime.year) {
        anime.displayTitle(currentLanguage).let { title ->
            CatalogIdentity.effectiveYear(anime)?.takeIf { homonym && !title.contains(it.toString()) }?.let { "$title ($it)" } ?: title
        }
    }
    val highlightedTitle = remember(shown, query) { SearchHighlighting.highlight(shown, query) }

    val scale by animateFloatAsState(if ((focused || selected) && motion) 1.04f else 1f,
        animationSpec = if (motion) spring(dampingRatio = 0.75f, stiffness = 350f) else snap(), label = "posterFocusScale")
    val borderColor = animateColorAsState(if (focused || selected) Accent else Color.Transparent,
        animationSpec = if (motion) tween(150) else snap(), label = "posterBorderColor")

    Column(modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .defaultMinSize(minHeight = 48.dp)
        .onFocusChanged { focused = it.isFocused }
        .clip(RoundedCornerShape(8.dp))
        // The fading border is read while drawing: its frames repaint the outline only, instead of
        // recomposing the whole card (artwork, titles) for each animation frame.
        .drawWithContent {
            drawContent()
            val color = borderColor.value
            if (color.alpha > 0f) {
                val stroke = 3.dp.toPx()
                drawRoundRect(color, topLeft = androidx.compose.ui.geometry.Offset(stroke / 2, stroke / 2),
                    size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(8.dp.toPx() - stroke / 2),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
            }
        }
        .clickable(onClick = onClick)
        .padding(PosterInset)) {
        Box {
            Artwork(anime.poster, shown, Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(6.dp)))
            val badgeColor = when (anime.tag) {
                "Film" -> Coral
                "Série" -> Aqua
                "Animation" -> Violet
                else -> Color.Transparent
            }
            if (badgeColor != Color.Transparent || label != null) Row(Modifier.align(Alignment.TopStart).padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (badgeColor != Color.Transparent) Box(
                    modifier = Modifier.size(20.dp).clip(RoundedCornerShape(5.dp)).background(badgeColor),
                    contentAlignment = Alignment.Center
                ) {
                    Text(anime.tag.take(1), color = if (anime.tag == "Film") Color.Black else Ink, style = PosterBadgeText)
                }
                if (label != null) Box(
                    modifier = Modifier.height(20.dp).clip(RoundedCornerShape(5.dp)).background(Accent).padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(label, color = Ink, style = PosterLabelText, maxLines = 1)
                }
            }
        }
        // The year right under the title, and the block always as tall as a two-line title (an empty
        // two-line text, measured, never drawn): a row never grows or shrinks while scrolling.
        // Plain text when nothing is highlighted: lighter to lay out than an annotated string.
        Layout(content = {
            if (query.isBlank()) Text(shown, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
            else Text(highlightedTitle, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
            Text(SeriesEditions.period(anime).orEmpty(), color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp))
            Text("", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, minLines = 2, maxLines = 2)
        }, modifier = Modifier.padding(top = 10.dp)) { measurables, constraints -> titleAndYear(measurables, constraints) }
    }
}

/** The F / S letter: its line exactly the size of the font, so that it sits in the middle of its square. */
private val PosterBadgeText = TextStyle(fontSize = 11.sp, lineHeight = 11.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None))
private val PosterLabelText = PosterBadgeText.copy(fontWeight = FontWeight.Medium)

/** [PosterCard]'s title, year and two-line reserve: the year follows the title, the height is the reserve's. */
private fun MeasureScope.titleAndYear(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
    val loose = constraints.copy(minWidth = 0, minHeight = 0)
    val (title, year, reserve) = measurables.map { it.measure(loose) }
    val width = if (constraints.hasBoundedWidth) constraints.maxWidth else maxOf(title.width, year.width)
    val height = (maxOf(title.height, reserve.height) + year.height).coerceIn(constraints.minHeight, constraints.maxHeight)
    return layout(width, height) {
        title.place(0, 0)
        year.place(0, title.height)
    }
}

/** Shared provider-enabled check so Ui.kt does not depend on StreamFlixProviderManager internals directly. */
internal fun managerIsProviderEnabled(provider: String): Boolean =
    StreamFlixProviderManager.getInstance().isProviderEnabled(provider)

@Composable
fun ResumeCard(entry: SavedPlayback, modifier: Modifier = Modifier.width(230.dp), large: Boolean = false, backdrop: String? = null, onRemove: () -> Unit, onClick: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val currentLanguage = LocalTitleLanguage.current
    val shown = remember(entry.anime.id, entry.anime.provider, currentLanguage) { entry.anime.displayTitle(currentLanguage) }
    if (menu) AlertDialog(onDismissRequest = { menu = false }, title = { Text(shown) },
        text = { Text("Retirer ce titre de Reprendre ? La progression des épisodes sera conservée.") },
        confirmButton = { TextButton(onClick = { onRemove(); menu = false }) { Text("Retirer") } },
        dismissButton = { TextButton(onClick = { menu = false }) { Text("Annuler") } })
    var focused by remember { mutableStateOf(false) }
    val motion = MotionEnabled.current
    val scale by animateFloatAsState(if (focused && motion) 1.03f else 1f,
        animationSpec = if (motion) tween(150) else snap(), label = "resumeCardScale")
    Column(modifier.graphicsLayer { scaleX = scale; scaleY = scale }.defaultMinSize(minHeight = 48.dp)
        .onFocusChanged { focused = it.isFocused }.clip(RoundedCornerShape(8.dp))
        .border(if (focused) 3.dp else 1.dp, if (focused) Color.White else Line, RoundedCornerShape(8.dp))
        .combinedClickable(onClick = onClick, onLongClick = { menu = true }).padding(8.dp)) {
        // A landscape image fills the frame; a poster is shown whole, never cut to its top.
        val landscape = backdrop?.takeIf { it.isNotBlank() } ?: entry.anime.banner.takeIf { it.startsWith("http") }
        if (landscape != null) Artwork(landscape, shown, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(6.dp)), isBanner = true)
        else Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(6.dp)).background(Color(0xFF151515)), contentAlignment = Alignment.Center) {
            Artwork(entry.anime.poster, shown, Modifier.fillMaxHeight().aspectRatio(2f / 3f))
        }
        Text(shown, color = Color.White, fontSize = if (large) 16.sp else 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp))
        Text(if (entry.anime.tag == "Film") "Film" else if (entry.season > 0) "S${entry.season} · E${entry.number} — ${episodeDisplayTitle(Episode(entry.episodeTitle, "", emptyList(), "", entry.number, entry.season))}" else entry.episodeTitle, color = Muted, fontSize = if (large) 13.sp else 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        androidx.compose.material3.LinearProgressIndicator(progress = { (entry.position.toFloat() / entry.duration.coerceAtLeast(1)).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(top = 10.dp), color = Accent, trackColor = Line)
    }
}

@Composable
fun SectionTitle(title: String, subtitle: String = "") {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.width(4.dp).height(24.dp).clip(RoundedCornerShape(2.dp)).background(Accent))
        Text(title, style = MaterialTheme.typography.headlineLarge, color = Color.White)
    }
    if (subtitle.isNotBlank()) Text(subtitle, color = Muted, modifier = Modifier.padding(top = 6.dp, bottom = 12.dp))
}

@Composable
fun EmptyState(title: String, explanation: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 36.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        Text(explanation, color = Muted)
    }
}

@Composable
fun CategoryRail(selected: String, firstItemFocus: androidx.compose.ui.focus.FocusRequester? = null, onSelected: (String) -> Unit) {
    WheelLazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
        items(CATEGORY_ITEMS) { (label, color) ->
            var focused by remember { mutableStateOf(false) }
            Box(Modifier.widthIn(min = 80.dp).defaultMinSize(minHeight = 48.dp)
                .then(if (label == CATEGORY_ITEMS.first().first && firstItemFocus != null) Modifier.focusRequester(firstItemFocus) else Modifier)
                .onFocusChanged { focused = it.isFocused }
                .clip(RoundedCornerShape(8.dp)).background(if (selected == label || focused) color else Color.Transparent)
                .border(if (selected == label || focused) 2.dp else 1.dp, color, RoundedCornerShape(8.dp))
                .clickable { onSelected(label) }.padding(horizontal = 14.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
                Text(label, color = if (selected == label || focused) Ink else Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1)
            }
        }
    }
}

@Composable
fun PreferenceCard(title: String, description: String, color: Color, content: @Composable RowScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(color.copy(alpha = .10f)).border(1.dp, color.copy(alpha = .45f), RoundedCornerShape(8.dp)).padding(16.dp)) {
        if (maxWidth < 600.dp) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(description, color = Muted, fontSize = 12.sp)
            Row(Modifier.fillMaxWidth().wheelHorizontalScroll(), content = content)
        } else Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) { Text(title, fontWeight = FontWeight.SemiBold); Text(description, color = Muted, fontSize = 12.sp) }
            Row(Modifier.widthIn(max = 460.dp).wheelHorizontalScroll(), content = content)
        }
    }
}

/** The IMDb score alone, "8,1/10": no logo, the score in white beside the muted date and genres. */
@Composable
internal fun ImdbScore(rating: ImdbRatings.Rating) {
    Text("${ImdbRatings.label(rating)}/10", color = Color.White, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.semantics { contentDescription = "Note IMDb ${ImdbRatings.label(rating)} sur 10" })
}

/**
 * Indeterminate progress. With animations off (weak projectors), a segment steps four times a
 * second and only the bar is redrawn: Material's bar repaints every frame for as long as a load lasts.
 */
@Composable
fun BusyBar(modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    val tint = if (color == Color.Unspecified) MaterialTheme.colorScheme.primary else color
    if (MotionEnabled.current) { LinearProgressIndicator(modifier, color = tint); return }
    val step = remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(250); step.intValue = (step.intValue + 1) % 8 } }
    Box(modifier.height(4.dp).drawBehind {
        drawRect(tint.copy(alpha = 0.2f))
        val segment = size.width / 4
        val x = (size.width + segment) * step.intValue / 8f - segment
        drawRect(tint, topLeft = androidx.compose.ui.geometry.Offset(x, 0f), size = androidx.compose.ui.geometry.Size(segment, size.height))
    })
}

@Composable
fun LoadingDialog(message: String, onClose: () -> Unit) {
    val closeFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { withFrameNanos { }; closeFocus.requestFocus() }
    AlertDialog(onDismissRequest = {},
        properties = androidx.compose.ui.window.DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = { Text("Chargement en cours") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            BusyBar(Modifier.fillMaxWidth(), color = Accent)
            Text(message)
        } },
        confirmButton = { TextButton(onClick = onClose, modifier = Modifier.focusRequester(closeFocus)) { Text("Fermer") } })
}

@Composable
fun TvSettings(language: String, onLanguage: (String) -> Unit, autoplay: Boolean, onAutoplay: (Boolean) -> Unit,
    hasHistoryBackup: Boolean, onClearHistory: () -> Unit, onRestoreHistory: () -> Unit, onOpenSources: () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("tvsama_settings", Context.MODE_PRIVATE) }
    val pairedDevice = prefs.getString("paired_tv_device", null)
    var startup by remember { mutableStateOf(prefs.getString("startup", "Accueil") ?: "Accueil") }
    var density by remember { mutableStateOf(prefs.getString("density", "Confort") ?: "Confort") }
    var motion by remember { mutableStateOf(prefs.getBoolean("motion", !LowResourceDevice.disableAnimations(context))) }
    var lightMode by remember { mutableStateOf(LowResourceDevice.mode(context)) }
    var subtitles by remember { mutableStateOf(prefs.getBoolean("subtitles", true)) }
    val timer = remember { SleepTimer(context) }
    var sleepMinutes by remember { mutableIntStateOf(timer.minutes()) }
    var showUnavailable by remember { mutableStateOf(prefs.getBoolean("show_unavailable_startup", true)) }
    var autoDim by remember { mutableStateOf(prefs.getBoolean("pause_dimming", true)) }
    var audioBoost by remember { mutableStateOf(prefs.getBoolean("audio_boost", true)) }
    var confirmReset by remember { mutableStateOf(false) }
    var confirmClearHistory by remember { mutableStateOf(false) }
    var historyMessage by remember { mutableStateOf("") }
    fun restoreHistory() {
        historyMessage = runCatching { onRestoreHistory(); "Historique restauré." }
            .getOrElse { "Restauration impossible : ${it.localizedMessage.orEmpty()}" }
    }
    if (confirmClearHistory) AlertDialog(
        onDismissRequest = { confirmClearHistory = false },
        title = { Text("Effacer l’historique ?") },
        text = { Text("La progression de lecture sera supprimée. Vous pourrez restaurer cette copie depuis les réglages jusqu’au prochain effacement.") },
        confirmButton = { Button(onClick = {
            historyMessage = runCatching { onClearHistory(); "Historique effacé." }
                .getOrElse { "Effacement impossible : ${it.localizedMessage.orEmpty()}" }
            confirmClearHistory = false
        }) { Text("Effacer") } },
        dismissButton = { TextButton(onClick = { confirmClearHistory = false }) { Text("Annuler") } }
    )
    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false },
        title = { Text("Réinitialiser les préférences ?") },
        text = { Text("Les réglages de l’interface, des sources et l’association à la TV seront réinitialisés. Votre historique et vos favoris seront conservés.") },
        confirmButton = {
            Button(onClick = {
                confirmReset = false
                scope.launch {
                    try {
                        RemoteLink.resetPreferences(context)
                        timer.configure(0)
                        startup = "Accueil"; density = "Confort"; motion = true; subtitles = true
                        sleepMinutes = 0; showUnavailable = true; autoDim = true; audioBoost = true
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (e: Exception) { historyMessage = e.message.orEmpty() }
                }
            }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB3261E), contentColor = Color.White)) {
                Text("Réinitialiser")
            }
        },
        dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Annuler") } }
    )
    var alternate by remember { mutableStateOf(PlaybackPrefs.alternateVersion(context)) }
    var autoDownload by remember { mutableStateOf(PlaybackPrefs.autoDownloadSource(context)) }
    var oled by remember { mutableStateOf(prefs.getBoolean("oled", false)) }
    var torrents by remember { mutableStateOf(prefs.getBoolean("torrents_enabled", true)) }
    var showLogs by remember { mutableStateOf(false) }
    var showKeys by remember { mutableStateOf(false) }
    fun save(key: String, value: Boolean) = prefs.edit().putBoolean(key, value).apply()
    // Phones (< 600 dp): rows stack and buttons share the width instead of overflowing.
    BoxWithConstraints(Modifier.fillMaxWidth()) { CompositionLocalProvider(LocalCompactSettings provides (maxWidth < 600.dp)) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("Réglages")

        SettingsCard("Lecture") {
            SettingRow("Version par défaut", "Pour chaque nouveau titre.") {
                SettingChoice(listOf("VF", "VOSTFR"), language, onLanguage)
            }
            SettingRow("Autre version si absente", "VOSTFR si pas de VF, et inversement.", inline = true) {
                SettingToggle(alternate) { alternate = it; PlaybackPrefs.setAlternateVersion(context, it) }
            }
            SettingRow("Épisode suivant automatique", "", inline = true) {
                SettingToggle(autoplay, onAutoplay)
            }
            SettingRow("Égaliseur de volume", "Volume plus fort et plus régulier.", inline = true) {
                SettingToggle(audioBoost) { audioBoost = it; save("audio_boost", it) }
            }
            SettingRow("Sous-titres français", "", inline = true) {
                SettingToggle(subtitles) { subtitles = it; save("subtitles", it) }
            }
            SettingRow("Mise en veille", "") {
                val choices = listOf(0, 30, 60, 120)
                SettingChoice(choices.map { if (it == 0) "Non" else SleepTimer.label(it) },
                    if (sleepMinutes == 0) "Non" else SleepTimer.label(sleepMinutes)) { label ->
                    val minutes = choices.first { (if (it == 0) "Non" else SleepTimer.label(it)) == label }
                    sleepMinutes = minutes; timer.configure(minutes)
                }
            }
            SettingRow("Assombrir en pause", "", inline = true) {
                SettingToggle(autoDim) { autoDim = it; save("pause_dimming", it) }
            }
        }
        SettingsCard("Téléchargements et sources") {
            SettingRow("Sources", "Sites, adresses, catalogues et test des lecteurs.") {
                Action("Gérer les sources ›", settingWide(), onClick = onOpenSources)
            }
            SettingRow("Source automatique", "Meilleure qualité, puis la plus rapide.", inline = true) {
                SettingToggle(autoDownload) { autoDownload = it; PlaybackPrefs.setAutoDownloadSource(context, it) }
            }
            SettingRow("Torrents", "", inline = true) {
                SettingToggle(torrents) { torrents = it; save("torrents_enabled", it) }
            }
        }
        SettingsCard("Affichage") {
            SettingRow("Page d’ouverture", "") {
                SettingChoice(listOf("Accueil", "Reprendre", "Ma liste"), startup) { startup = it; prefs.edit().putString("startup", it).apply() }
            }
            SettingRow("Taille des affiches", "") {
                SettingChoice(listOf("Confort", "Compact"), density) { density = it; prefs.edit().putString("density", it).apply() }
            }
            SettingRow("Fond", "") {
                SettingChoice(listOf("Sombre", "Noir"), if (oled) "Noir" else "Sombre") { oled = it == "Noir"; save("oled", oled) }
            }
            SettingRow("Animations", "", inline = true) {
                SettingToggle(motion) { motion = it; save("motion", it) }
            }
            SettingRow("Appareil peu puissant", if (lightMode == "Auto") (if (LowResourceDevice.detected(context)) "Détecté" else "Non détecté")
                else "Complet au prochain lancement") {
                SettingChoice(LowResourceDevice.MODES, lightMode) { choice ->
                    lightMode = choice
                    LowResourceDevice.setMode(context, choice)
                    // Light mode also turns the animations off (they can be turned back on above).
                    if (choice == "Oui" && motion) { motion = false; save("motion", false) }
                }
            }
        }
        SettingsCard("Téléphone et Cast") {
            SettingBlock {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    CastRouteButton(Modifier.size(52.dp))
                    Text(if (pairedDevice.isNullOrBlank()) "Associer un téléphone (QR, même Wi-Fi)" else "Associé : $pairedDevice", color = Muted, fontSize = 13.sp)
                }
            }
        }
        SettingsCard("Bibliothèque") {
            SettingBlock {
                SettingButtons {
                    Action("Effacer l’historique", settingWide()) { confirmClearHistory = true }
                    if (hasHistoryBackup) Action("Restaurer l’historique", settingWide()) { restoreHistory() }
                    Action("Réinitialiser les réglages", settingWide()) { confirmReset = true }
                }
                if (historyMessage.isNotBlank()) Text(historyMessage, color = Muted, fontSize = 13.sp)
                AdvancedSettings()
                UpdatePrompt(manual = true)
            }
        }
        SettingsCard("Avancé") {
            SettingBlock {
                SettingButtons {
                    Action(if (showKeys) "Masquer les clés API" else "Clés API", settingWide(), selected = showKeys) { showKeys = !showKeys }
                    Action(if (showLogs) "Masquer le journal" else "Journal", settingWide(), selected = showLogs) { showLogs = !showLogs }
                }
                if (showKeys) {
                    var subKey by remember { mutableStateOf(prefs.getString("opensubtitles_api_key", null) ?: fr.nekotv.torrent.OpenSubtitlesService.DEFAULT_PUBLIC_API_KEY) }
                    var manifestUrl by remember { mutableStateOf(prefs.getString("torrentio_manifest_url", null) ?: fr.nekotv.torrent.StremioManifestParser.DEFAULT_TORRENTIO_MANIFEST_URL) }
                    var tmdbKey by remember { mutableStateOf("") }
                    KeyField("OpenSubtitles", subKey, secret = true, onChange = { subKey = it }) {
                        fr.nekotv.torrent.OpenSubtitlesService(context).setApiKey(subKey.takeIf { it.isNotBlank() })
                    }
                    KeyField("Manifeste Torrentio", manifestUrl, secret = false, onChange = { manifestUrl = it }) {
                        prefs.edit().putString("torrentio_manifest_url", manifestUrl.takeIf { it.isNotBlank() }
                            ?: fr.nekotv.torrent.StremioManifestParser.DEFAULT_TORRENTIO_MANIFEST_URL).apply()
                    }
                    KeyField("TMDB (facultative)", tmdbKey, secret = true, onChange = { tmdbKey = it }) {
                        com.streamflixreborn.streamflix.utils.UserPreferences.tmdbApiKey = tmdbKey.trim(); tmdbKey = ""
                    }
                }
                if (showLogs) {
                    var logs by remember { mutableStateOf(CrashLog.snapshot()) }
                    LaunchedEffect(Unit) { while (true) { delay(1500); val fresh = CrashLog.snapshot(); if (fresh.size != logs.size) logs = fresh } }
                    if (logs.isEmpty()) Text("Journal vide.", color = Muted, fontSize = 12.sp)
                    else LazyColumn(modifier = Modifier.fillMaxWidth().height(180.dp)) {
                        items(items = logs, key = { entry -> entry.id }) { entry ->
                            Column(Modifier.fillMaxWidth().padding(vertical = 3.dp).background(Color(0xFF1E1E1E)).padding(horizontal = 8.dp, vertical = 4.dp)) {
                                Text("${entry.timestamp} [${entry.tag}]", color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                Text(entry.message.take(200), color = Color(0xFFE0E0E0), fontSize = 12.sp, maxLines = 2)
                            }
                        }
                    }
                    SettingButtons {
                        Action("Effacer", settingWide()) { CrashLog.clear(); logs = CrashLog.snapshot() }
                        Action("Copier", settingWide()) {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("TvSama_logs", CrashLog.dump()))
                        }
                    }
                }
            }
        }
        Text("TvSama · intégrations de fournisseurs issues de StreamFlix Reborn (Apache 2.0).", color = Muted, fontSize = 11.sp)
        Spacer(Modifier.height(24.dp))
    }
    } }
}

/** Every settings button has one of these widths, so rows line up. */
internal val SETTING_CHIP = 132.dp
internal val SETTING_WIDE = 240.dp

@Composable
internal fun SettingsCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title.uppercase(), color = Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.6.sp,
            modifier = Modifier.padding(start = 4.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF161616))
            .border(1.dp, Color(0xFF262626), RoundedCornerShape(12.dp)), content = content)
    }
}

/** True on phone-width settings: rows stack, buttons share the width. */
internal val LocalCompactSettings = compositionLocalOf { false }

@Composable
internal fun settingWide(): Modifier = if (LocalCompactSettings.current) Modifier.fillMaxWidth() else Modifier.width(SETTING_WIDE)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingButtons(content: @Composable () -> Unit) =
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }

@Composable
internal fun SettingRow(title: String, description: String, inline: Boolean = false, control: @Composable RowScope.() -> Unit) {
    val compact = LocalCompactSettings.current
    // Hairline above every row; the first one falls on the card border and disappears.
    Column(Modifier.fillMaxWidth().drawBehind { drawLine(Color(0xFF262626), androidx.compose.ui.geometry.Offset(0f, 0f), androidx.compose.ui.geometry.Offset(size.width, 0f), 1.dp.toPx()) }
        .padding(horizontal = if (compact) 14.dp else 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, fontWeight = FontWeight.Medium, fontSize = 15.sp, color = Color.White)
                if (description.isNotBlank()) Text(description, color = Muted, fontSize = 12.sp, maxLines = if (compact) 2 else 1)
            }
            if (!compact || inline) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), content = control)
        }
        if (compact && !inline) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), content = control)
    }
}

@Composable
internal fun RowScope.SettingChoice(options: List<String>, selected: String, onSelect: (String) -> Unit) {
    val compact = LocalCompactSettings.current
    val chip = if (compact) Modifier.weight(1f) else Modifier.width(SETTING_CHIP)
    options.forEach { option -> Action(option, chip, selected = option == selected, tight = compact) { if (option != selected) onSelect(option) } }
}

/** TV-friendly switch: the whole control takes focus (ring around it) and OK flips it. */
@Composable
internal fun SettingToggle(on: Boolean, onChange: (Boolean) -> Unit) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val track by androidx.compose.animation.animateColorAsState(if (on) Accent else Color(0xFF2A2A2A), label = "track")
    val thumbColor by androidx.compose.animation.animateColorAsState(if (on) Color(0xFF0E0E0E) else Color(0xFF8A8A8A), label = "thumb")
    val offset by androidx.compose.animation.core.animateDpAsState(if (on) 22.dp else 0.dp, label = "offset")
    val ring = RoundedCornerShape(50)
    Box(if (LocalCompactSettings.current) Modifier else Modifier.width(SETTING_CHIP), contentAlignment = Alignment.CenterEnd) {
        // Focus ring sits 3 dp outside the track, so the track itself keeps its shape.
        Box(Modifier.border(2.dp, if (focused) Color.White else Color.Transparent, ring).padding(3.dp)
            .toggleable(value = on, interactionSource = interaction, indication = null, role = androidx.compose.ui.semantics.Role.Switch) { onChange(it) }) {
            Box(Modifier.size(52.dp, 30.dp).clip(ring).background(track)
                .border(1.dp, if (on) Color.Transparent else Color(0xFF4A4A4A), ring).padding(4.dp),
                contentAlignment = Alignment.CenterStart) {
                Box(Modifier.offset(x = offset).size(22.dp).shadow(2.dp, CircleShape).clip(CircleShape).background(thumbColor))
            }
        }
    }
}

/** Free-form content inside a settings card, aligned with the rows. */
@Composable
internal fun SettingBlock(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)

@Composable
private fun KeyField(label: String, value: String, secret: Boolean, onChange: (String) -> Unit, onSave: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = true, modifier = Modifier.weight(1f),
            visualTransformation = if (secret) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None)
        Action("Enregistrer", Modifier.width(SETTING_CHIP), onClick = onSave)
    }
}
