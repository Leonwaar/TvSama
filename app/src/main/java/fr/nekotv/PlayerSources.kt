package fr.nekotv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val TORRENT_MIME = "application/x-bittorrent"

/** Serveur, qualité et débit (ou pairs d'un torrent) d'une source, sur une ligne. */
internal fun playerSourceDetails(candidate: VideoSource, quality: String): String {
    val torrent = candidate.mimeType == TORRENT_MIME
    val reach = when {
        torrent -> candidate.seeders.takeIf { it >= 0 }?.let { "$it pairs" } ?: "pairs ?"
        candidate.mimeType == VIDRIFT_MIME_TYPE -> "Vidrift"
        else -> candidate.latencyMs.takeIf { it > 0 }?.let { "$it ms" }.orEmpty()
    }
    val name = if (torrent && !candidate.provider.contains("torrent", true)) "Torrent · ${candidate.provider}" else candidate.provider
    return listOf(name, quality, reach).filter { it.isNotBlank() }.joinToString(" · ")
}

/** Version affichée dans la carte : VF, VOSTFR, VO, ou la langue telle que la source la donne. */
internal fun playerSourceVersion(language: String): String = language.ifBlank { "?" }

private fun versionColor(language: String): Color = when (language) {
    "VF" -> Aqua
    "VOSTFR" -> Violet
    "VO" -> Coral
    else -> Muted
}

/**
 * Bandeau des sources au-dessus de l'image : une carte par source, avec sa version, son serveur,
 * sa qualité et son débit. Le bouton « Sources » l'ouvre et le referme ; il s'ouvre sur la source
 * en cours, la télécommande posée dessus.
 */
@Composable
internal fun PlayerSourceStrip(sources: List<VideoSource>, current: VideoSource?, currentQuality: String,
    focusCurrent: Boolean = false, onPick: (VideoSource) -> Unit) {
    val selectedIndex = sources.indexOfFirst { it.url == current?.url }
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (selectedIndex - 1).coerceAtLeast(0))
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(focusCurrent) {
        if (!focusCurrent || selectedIndex < 0) return@LaunchedEffect
        androidx.compose.runtime.withFrameNanos { }
        runCatching { focus.requestFocus() }
    }
    WheelLazyRow(Modifier.focusGroup(), state = state,
        horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
        itemsIndexed(sources, key = { _, video -> "${video.provider}|${video.url}|${video.fileIndex}|${video.language}" }) { index, candidate ->
            val selected = candidate.url == current?.url
            val quality = if (selected && currentQuality != "Détection…") currentQuality else candidate.quality
            PlayerSourceCard(candidate, quality, selected,
                if (index == selectedIndex) Modifier.focusRequester(focus).widthIn(min = 150.dp, max = 380.dp) else Modifier.widthIn(min = 150.dp, max = 380.dp)) {
                onPick(candidate)
            }
        }
    }
}

/**
 * What the player's « Sources » button works on: the sources found, the one playing, whether the
 * strip above the picture is open, and how to switch.
 */
internal class PlayerSourceChoice(val sources: List<VideoSource>, val current: VideoSource?, val quality: String,
    val shown: Boolean = false, val show: (Boolean) -> Unit = {},
    /** The button, to give the remote back to it when the strip closes. */
    val button: androidx.compose.ui.focus.FocusRequester? = null,
    val choose: (VideoSource) -> Unit)

/** Given by the page around the player (Android and PC); null, or a single source: no « Sources » button. */
internal val LocalPlayerSources = androidx.compose.runtime.compositionLocalOf<PlayerSourceChoice?> { null }

/** The player's « Sources » button (three bars): opens and closes the strip of sources above the picture. */
@Composable
internal fun PlayerSourcesButton() {
    val choice = LocalPlayerSources.current ?: return
    if (choice.sources.size < 2) return
    IconAction(R.drawable.ic_menu, if (choice.shown) "Masquer les sources" else "Sources : ${choice.sources.size}",
        Modifier.height(48.dp).then(choice.button?.let { Modifier.focusRequester(it) } ?: Modifier),
        label = "Sources", selected = choice.shown) { choice.show(!choice.shown) }
}

/**
 * The strip, while the button has it open (full screen too): OK on a source switches to it and
 * closes the strip, Back closes it as it was.
 */
@Composable
internal fun PlayerSourcesBar(choice: PlayerSourceChoice?) {
    if (choice == null || !choice.shown || choice.sources.size < 2) return
    androidx.activity.compose.BackHandler { choice.show(false) }
    PlayerSourceStrip(choice.sources, choice.current, choice.quality, focusCurrent = true) { picked ->
        choice.show(false)
        if (picked.url != choice.current?.url) choice.choose(picked)
    }
}

/**
 * The sleep timer among the player's buttons: the same box, the time left written in it while it
 * runs, and its menu in the same dark style.
 */
@Composable
internal fun SleepTimerButton(remainingMs: Long, open: Boolean, onOpen: (Boolean) -> Unit, onSet: (Int) -> Unit) {
    val left = if (remainingMs > 0) sleepTimeLeft(remainingMs) else null
    Box {
        IconAction(R.drawable.ic_sleep_timer, left?.let { "Minuterie de veille : $it" } ?: "Minuterie de veille",
            Modifier.height(48.dp), label = left, selected = left != null) { onOpen(true) }
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { onOpen(false) },
            shape = RoundedCornerShape(8.dp), containerColor = Color(0xFF171717),
            border = androidx.compose.foundation.BorderStroke(1.dp, Line)) {
            Text("Mise en veille dans", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            SleepTimer.options.forEach { minutes ->
                androidx.compose.material3.DropdownMenuItem(text = { Text(sleepDuration(minutes), color = Color.White, fontSize = 14.sp) },
                    onClick = { onSet(minutes) })
            }
            if (left != null) androidx.compose.material3.DropdownMenuItem(
                text = { Text("Arrêter la minuterie", color = Color.White, fontSize = 14.sp) }, onClick = { onSet(0) })
        }
    }
}

/** « 30 min », « 1 h », « 1 h 30 ». */
internal fun sleepDuration(minutes: Int): String =
    if (minutes < 60) "$minutes min" else "${minutes / 60} h${if (minutes % 60 != 0) " ${minutes % 60}" else ""}"

/** The time left, rounded up to the minute: « 12 min », « 1 h 05 ». */
internal fun sleepTimeLeft(remainingMs: Long): String {
    val minutes = ((remainingMs + 59_999) / 60_000).toInt().coerceAtLeast(1)
    return if (minutes < 60) "$minutes min" else "${minutes / 60} h ${(minutes % 60).toString().padStart(2, '0')}"
}

@Composable
private fun PlayerSourceCard(candidate: VideoSource, quality: String, selected: Boolean, modifier: Modifier = Modifier.widthIn(min = 150.dp, max = 380.dp),
    onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val lit = focused || selected
    val tag = versionColor(candidate.language)
    val shape = RoundedCornerShape(8.dp)
    Row(modifier.height(48.dp)
        .onFocusChanged { focused = it.isFocused }
        .clip(shape)
        .background(when { focused -> Color.White; selected -> Accent; else -> Color(0xE6141414) })
        .border(if (focused) 3.dp else 1.dp, if (focused) Color.White else if (selected) Accent else Line, shape)
        .clickable(role = Role.Button, onClick = onClick)
        .padding(start = 8.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.clip(RoundedCornerShape(4.dp)).background(if (lit) Color(0xFF141414) else tag.copy(alpha = .16f))
            .padding(horizontal = 7.dp, vertical = 4.dp)) {
            Text(playerSourceVersion(candidate.language), color = tag, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
        Text(playerSourceDetails(candidate, quality), color = if (lit) Color.Black else Color.White,
            fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
