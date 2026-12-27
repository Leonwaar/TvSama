package fr.nekotv.desktop.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.ClosedCaptionDisabled
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PauseCircleFilled
import androidx.compose.material.icons.filled.PlayCircleFilled
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.nekotv.SkipSegment
import kotlinx.coroutines.delay

private val FocusAccent = Color(0xFFC8F36B)

/** État du contrôleur, comme PlayerView : visible, délai d'auto-masquage, dernière action. */
class ControllerState {
    var visible by mutableStateOf(true)
    var showTimeoutMs by mutableIntStateOf(8_000)
    var lastActivity by mutableLongStateOf(System.currentTimeMillis())
    var enabled by mutableStateOf(true)
    val playPauseFocus = FocusRequester()
    val isFullyVisible: Boolean get() = visible && enabled
    fun show() { if (!enabled) return; visible = true; lastActivity = System.currentTimeMillis() }
    fun hide() { visible = false }
    fun touch() { lastActivity = System.currentTimeMillis() }
}

/** Repère de focus des commandes (player_control_focus) : le même carré pour toutes, celles du milieu comprises. */
private fun Modifier.controlFocus(focused: Boolean): Modifier =
    if (!focused) this
    else this.clip(RoundedCornerShape(10.dp)).background(Color(0x59FFFFFF)).border(4.dp, FocusAccent, RoundedCornerShape(10.dp))

@Composable
private fun ControlButton(
    icon: ImageVector, description: String, size: Int, enabled: Boolean = true,
    mirrored: Boolean = false, label: String? = null, modifier: Modifier = Modifier, controller: ControllerState, onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(modifier.size(size.dp).controlFocus(focused)
        .clickable(interactionSource = interaction, indication = null, enabled = enabled) { controller.touch(); onClick() },
        contentAlignment = Alignment.Center) {
        Icon(icon, description, tint = Color.White.copy(alpha = if (enabled) 1f else .35f),
            modifier = Modifier.fillMaxSize().padding(if (size >= 70) 6.dp else 14.dp).scale(scaleX = if (mirrored) -1f else 1f, scaleY = 1f))
        if (label != null) Text(label, color = Color.White, fontSize = (size * .19f).sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = (size / 12).dp))
    }
}

private fun formatTime(ms: Long): String {
    if (ms < 0) return "00:00"
    val total = ms / 1000
    val h = total / 3600; val m = (total % 3600) / 60; val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

/**
 * Vue du lecteur : image vidéo et commandes identiques à celles de PlayerView sur Android TV
 * (icônes 76 dp au centre, ±15 s, barre de progression avec repères d'intro et de générique,
 * temps, épisodes précédent/suivant, sous-titres et réglages).
 */
@Composable
fun DesktopPlayerView(
    engine: VlcEngine,
    controller: ControllerState,
    position: Long,
    duration: Long,
    playing: Boolean,
    buffering: Boolean,
    segments: List<SkipSegment>,
    subtitlesAvailable: Boolean,
    onPrevious: (() -> Unit)?,
    onNext: (() -> Unit)?,
    phone: Boolean,
    modifier: Modifier = Modifier,
) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    var settingsMenu by remember { mutableStateOf(false) }
    var subtitleMenu by remember { mutableStateOf(false) }
    var scrub by remember { mutableStateOf<Long?>(null) }
    var keyHeldSince by remember { mutableLongStateOf(0L) }
    var lastTap by remember { mutableLongStateOf(0L) }
    var seekTarget by remember { mutableLongStateOf(0L) }
    var tapDirection by remember { mutableIntStateOf(0) }

    // Auto-masquage après controllerShowTimeoutMs sans action (0 : jamais).
    LaunchedEffect(controller.visible, controller.lastActivity, controller.showTimeoutMs, playing, settingsMenu, subtitleMenu) {
        if (!controller.visible || controller.showTimeoutMs <= 0 || settingsMenu || subtitleMenu || !playing) return@LaunchedEffect
        delay(controller.showTimeoutMs.toLong())
        controller.hide()
    }

    fun togglePlay() { if (engine.playWhenReady && engine.playbackState != VlcEngine.STATE_ENDED) engine.pause() else engine.play() }
    fun seekBy(delta: Long) {
        val target = (engine.currentPosition + delta).coerceIn(0, duration.takeIf { it > 0 } ?: Long.MAX_VALUE)
        engine.seekTo(target)
    }

    Box(modifier.background(Color.Black).onSizeChanged { size = it }
        .pointerInput(engine) {
            detectTapGestures(
                onTap = { offset ->
                    val now = System.currentTimeMillis()
                    if (now - lastTap < 900 && tapDirection != 0) {
                        val direction = if (offset.x < size.width / 2) -1 else 1
                        seekTarget = (seekTarget + direction * 15_000L).coerceIn(0, duration.takeIf { it > 0 } ?: Long.MAX_VALUE)
                        lastTap = now; engine.seekTo(seekTarget); return@detectTapGestures
                    }
                    if (controller.visible) controller.hide() else controller.show()
                },
                onDoubleTap = { offset ->
                    val now = System.currentTimeMillis()
                    val direction = if (offset.x < size.width / 2) -1 else 1
                    val base = if (now - lastTap < 900 && direction == tapDirection) seekTarget else engine.currentPosition
                    seekTarget = (base + direction * 15_000L).coerceIn(0, duration.takeIf { it > 0 } ?: Long.MAX_VALUE)
                    lastTap = now; tapDirection = direction
                    engine.seekTo(seekTarget)
                })
        }
        .onPreviewKeyEvent { event ->
            val key = event.key
            // Commandes masquées : une flèche les montre (gauche/droite avancent), OK met en pause.
            if (!controller.visible && controller.enabled) {
                when (key) {
                    Key.DirectionLeft, Key.DirectionRight -> {
                        if (event.type == KeyEventType.KeyDown) {
                            if (keyHeldSince == 0L) keyHeldSince = System.currentTimeMillis()
                            val step = fr.nekotv.seekIncrement(System.currentTimeMillis() - keyHeldSince)
                            seekBy(if (key == Key.DirectionLeft) -step else step)
                            controller.show()
                        } else keyHeldSince = 0L
                        return@onPreviewKeyEvent true
                    }
                    Key.DirectionUp, Key.DirectionDown -> {
                        if (event.type == KeyEventType.KeyDown) { controller.show(); runCatching { controller.playPauseFocus.requestFocus() } }
                        return@onPreviewKeyEvent true
                    }
                    Key.Enter, Key.NumPadEnter, Key.DirectionCenter, Key.Spacebar -> {
                        if (event.type == KeyEventType.KeyDown) { togglePlay(); controller.show(); runCatching { controller.playPauseFocus.requestFocus() } }
                        return@onPreviewKeyEvent true
                    }
                    Key.MediaPlayPause -> { if (event.type == KeyEventType.KeyDown) togglePlay(); return@onPreviewKeyEvent true }
                }
            } else if (event.type == KeyEventType.KeyDown) controller.touch()
            false
        }
        .focusable()) {
        // Image vidéo, ajustée sans déformation. Lue pendant le dessin seulement : une nouvelle image
        // redessine ce Canvas sans recomposer les commandes (25 à 60 fois par seconde sinon).
        Canvas(Modifier.fillMaxSize()) {
            engine.frameVersion.longValue
            val image = engine.frame.value ?: return@Canvas
            val sw = image.width.toFloat(); val sh = image.height.toFloat()
            val aspect = if (engine.videoWidth > 0 && engine.videoHeight > 0) engine.videoWidth.toFloat() / engine.videoHeight else sw / sh
            var dw = this.size.width; var dh = dw / aspect
            if (dh > this.size.height) { dh = this.size.height; dw = dh * aspect }
            // L'image Skia du lecteur, dessinée sans copie (voir VlcEngine.frame).
            val left = ((this.size.width - dw) / 2).toInt().toFloat(); val top = ((this.size.height - dh) / 2).toInt().toFloat()
            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawImageRect(image, org.jetbrains.skia.Rect.makeWH(sw, sh),
                    org.jetbrains.skia.Rect.makeXYWH(left, top, dw.toInt().toFloat(), dh.toInt().toFloat()),
                    org.jetbrains.skia.SamplingMode.LINEAR, null, true)
            }
        }
        if (buffering && engine.playWhenReady) CircularProgressIndicator(color = Color.White, modifier = Modifier.align(Alignment.Center).size(48.dp))

        if (controller.isFullyVisible) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .6f)))
            val icon = if (phone) 56 else 76
            Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                ControlButton(Icons.Filled.Replay, "Reculer de 15 secondes", icon, label = "15", controller = controller) { seekBy(-fr.nekotv.PLAYER_SEEK_STEP_MS) }
                ControlButton(if (playing || (engine.playWhenReady && buffering)) Icons.Filled.PauseCircleFilled else Icons.Filled.PlayCircleFilled,
                    if (playing) "Pause" else "Lecture", icon, controller = controller,
                    modifier = Modifier.focusRequester(controller.playPauseFocus)) { togglePlay() }
                ControlButton(Icons.Filled.Replay, "Avancer de 15 secondes", icon, mirrored = true, label = "15", controller = controller) { seekBy(fr.nekotv.PLAYER_SEEK_STEP_MS) }
            }
            LaunchedEffect(Unit) { runCatching { controller.playPauseFocus.requestFocus() } }

            // Barre de progression : piste 4 dp, curseur 12 dp (16 dp en déplacement), repères de segments.
            val shown = scrub ?: position
            val progressInteraction = remember { MutableInteractionSource() }
            val progressFocused by progressInteraction.collectIsFocusedAsState()
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 52.dp).fillMaxWidth().height(40.dp)
                .padding(horizontal = 8.dp)
                .then(if (progressFocused) Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0x59FFFFFF)).border(4.dp, FocusAccent, RoundedCornerShape(10.dp)) else Modifier)
                .focusable(interactionSource = progressInteraction)
                .onPreviewKeyEvent { event ->
                    if (event.key != Key.DirectionLeft && event.key != Key.DirectionRight) return@onPreviewKeyEvent false
                    if (event.type == KeyEventType.KeyDown) {
                        if (keyHeldSince == 0L) keyHeldSince = System.currentTimeMillis()
                        val step = fr.nekotv.seekIncrement(System.currentTimeMillis() - keyHeldSince)
                        seekBy(if (event.key == Key.DirectionLeft) -step else step)
                        controller.touch()
                    } else keyHeldSince = 0L
                    true
                }
                .pointerInput(duration) {
                    detectTapGestures { offset ->
                        if (duration > 0) engine.seekTo((duration * (offset.x / this.size.width)).toLong().coerceIn(0, duration))
                        controller.touch()
                    }
                }
                .pointerInput(duration) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset -> if (duration > 0) scrub = (duration * (offset.x / this.size.width)).toLong().coerceIn(0, duration) },
                        onDragEnd = { scrub?.let(engine::seekTo); scrub = null },
                        onDragCancel = { scrub = null },
                        onHorizontalDrag = { change, _ ->
                            if (duration > 0) scrub = (duration * (change.position.x / this.size.width)).toLong().coerceIn(0, duration)
                            controller.touch()
                        })
                }) {
                Canvas(Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
                    val y = this.size.height / 2
                    val bar = 4.dp.toPx()
                    val w = this.size.width
                    drawRect(Color(0x33FFFFFF), Offset(0f, y - bar / 2), Size(w, bar))
                    if (duration > 0) {
                        val fraction = (shown.toFloat() / duration).coerceIn(0f, 1f)
                        val buffered = ((engine.currentPosition + engine.totalBufferedDuration).toFloat() / duration).coerceIn(0f, 1f)
                        drawRect(Color(0xCCFFFFFF), Offset(0f, y - bar / 2), Size(w * buffered, bar))
                        drawRect(Color.White, Offset(0f, y - bar / 2), Size(w * fraction, bar))
                        val cursor = w * fraction
                        val radius = (if (scrub != null) 16.dp else 12.dp).toPx() / 2
                        for (part in segments) {
                            val range = part.range
                            if (range.start < 0 || range.end <= range.start || range.start >= duration) continue
                            val left = w * (range.start.toFloat() / duration)
                            val right = w * (range.end.coerceAtMost(duration).toFloat() / duration)
                            val color = if (part.ending) Color(0xFFFFD166) else Color(0xFF71E4E8)
                            if (left < cursor - radius) drawRect(color, Offset(left, y - 2.dp.toPx()), Size(minOf(right, cursor - radius) - left, 4.dp.toPx()))
                            if (right > cursor + radius) drawRect(color, Offset(maxOf(left, cursor + radius), y - 2.dp.toPx()), Size(right - maxOf(left, cursor + radius), 4.dp.toPx()))
                        }
                        drawCircle(Color.White, radius, Offset(cursor, y))
                    }
                }
            }

            // Barre du bas : temps, épisodes, sous-titres et réglages.
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(60.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(formatTime(shown), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp))
                Text("  ·  ", color = Color(0xFFBEBEBE), fontSize = 14.sp)
                Text(formatTime(duration.takeIf { it > 0 } ?: 0), color = Color(0xFFBEBEBE), fontSize = 14.sp)
                Spacer(Modifier.width(8.dp))
                ControlButton(Icons.Filled.SkipPrevious, "Épisode précédent", 56, enabled = onPrevious != null, controller = controller) { onPrevious?.invoke() }
                ControlButton(Icons.Filled.SkipNext, "Épisode suivant", 56, enabled = onNext != null, controller = controller) { onNext?.invoke() }
                Spacer(Modifier.weight(1f))
                Box {
                    val textTracks = remember(subtitleMenu) { if (subtitleMenu) engine.textTracks() else emptyList() }
                    // Relue toutes les 50 images : derivedStateOf ne recompose le bouton que si la réponse change.
                    val trackTick by remember { derivedStateOf { engine.frameVersion.longValue / 50 } }
                    val anySelected = remember(subtitleMenu, trackTick) { engine.textTracks().any { it.selected } }
                    ControlButton(if (anySelected) Icons.Filled.ClosedCaption else Icons.Filled.ClosedCaptionDisabled, "Sous-titres", 56,
                        enabled = subtitlesAvailable || textTracks.isNotEmpty(), controller = controller) { subtitleMenu = true }
                    PlayerMenu(subtitleMenu, { subtitleMenu = false }) {
                        PlayerMenuItem("Désactivés", textTracks.none { it.selected }) { engine.disableText(); subtitleMenu = false }
                        textTracks.forEach { track ->
                            PlayerMenuItem(trackLabel(track), track.selected) { engine.selectText(track.id); subtitleMenu = false }
                        }
                    }
                }
                Box {
                    ControlButton(Icons.Filled.Settings, "Réglages", 56, controller = controller) { settingsMenu = true }
                    SettingsMenu(engine, settingsMenu) { settingsMenu = false }
                }
            }
        }
    }
}

internal fun trackLabel(track: EngineTrack): String {
    val language = track.language?.let { code ->
        runCatching { java.util.Locale.forLanguageTag(code).getDisplayLanguage(java.util.Locale.FRENCH) }.getOrNull()
            ?.takeIf { it.isNotBlank() && it != code }?.replaceFirstChar { it.uppercase() }
    }
    val description = track.label.replace(Regex("^Track \\d+ - |^Piste \\d+ - "), "").replace(Regex("\\s*-\\s*\\[[a-zA-Z]+]"), "").trim()
    return when {
        language != null && description.isNotBlank() && !description.contains(language, true) -> "$language · $description"
        language != null -> language
        description.isNotBlank() -> description
        else -> "Piste ${track.id}"
    }
}

@Composable
private fun PlayerMenu(expanded: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss, containerColor = Color(0xFF1F1F1F), content = content)
}

@Composable
private fun PlayerMenuItem(text: String, selected: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(text, color = Color.White) }, onClick = onClick,
        leadingIcon = { if (selected) Icon(Icons.Filled.Check, null, tint = Color.White) else Spacer(Modifier.size(24.dp)) })
}

@Composable
private fun SettingsMenu(engine: VlcEngine, expanded: Boolean, onDismiss: () -> Unit) {
    var page by remember(expanded) { mutableStateOf("") }
    val speeds = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
    fun speedLabel(value: Float) = if (value == 1f) "Normale" else "${value.toString().trimEnd('0').trimEnd('.')}x".replace('.', ',')
    PlayerMenu(expanded, onDismiss) {
        when (page) {
            "speed" -> speeds.forEach { value ->
                PlayerMenuItem(speedLabel(value), kotlin.math.abs(engine.speed - value) < .01f) { engine.speed = value; onDismiss() }
            }
            "audio" -> engine.audioTracks().forEach { track ->
                PlayerMenuItem(trackLabel(track), track.selected) { engine.selectAudio(track.id); onDismiss() }
            }
            else -> {
                DropdownMenuItem(text = { Column {
                    Text("Vitesse de lecture", color = Color.White)
                    Text(speedLabel(engine.speed), color = Color(0xFFBEBEBE), fontSize = 12.sp)
                } }, leadingIcon = { Icon(Icons.Filled.Speed, null, tint = Color.White) }, onClick = { page = "speed" })
                val audio = engine.audioTracks()
                DropdownMenuItem(text = { Column {
                    Text("Audio", color = Color.White)
                    Text(audio.firstOrNull { it.selected }?.let(::trackLabel) ?: "Automatique", color = Color(0xFFBEBEBE), fontSize = 12.sp)
                } }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.VolumeUp, null, tint = Color.White) }, enabled = audio.size > 1, onClick = { page = "audio" })
            }
        }
    }
}

/** Position montrée par l'écran du lecteur, relevée quatre fois par seconde. */
internal object PlayerTicks {
    /**
     * Commandes masquées, seuls le compteur de la télécommande et les boutons « Passer » lisent la
     * position : elle ne change alors qu'à la seconde, au lieu de recomposer l'écran à chaque relevé.
     * Un saut (changement de position) est montré tout de suite.
     */
    fun displayed(current: Long, shown: Long, controlsVisible: Boolean): Long =
        if (controlsVisible || current / 1_000 != shown / 1_000 || current < shown) current else shown
}
