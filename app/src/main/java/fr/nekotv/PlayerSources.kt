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
 * Bandeau des sources du lecteur : une carte par source, avec sa version, son serveur, sa qualité
 * et son débit. Il reste affiché tant que le focus (télécommande, manette, clavier) y est, et
 * s'ouvre sur la source en cours.
 */
@Composable
internal fun PlayerSourceStrip(sources: List<VideoSource>, current: VideoSource?, currentQuality: String,
    onFocusInside: (Boolean) -> Unit, onPick: (VideoSource) -> Unit) {
    val state = rememberLazyListState()
    val selectedIndex = sources.indexOfFirst { it.url == current?.url }
    LaunchedEffect(selectedIndex) { if (selectedIndex > 0) state.scrollToItem((selectedIndex - 1).coerceAtLeast(0)) }
    WheelLazyRow(Modifier.onFocusChanged { onFocusInside(it.hasFocus) }, state = state,
        horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
        itemsIndexed(sources, key = { _, video -> "${video.provider}|${video.url}|${video.fileIndex}|${video.language}" }) { _, candidate ->
            val selected = candidate.url == current?.url
            val quality = if (selected && currentQuality != "Détection…") currentQuality else candidate.quality
            PlayerSourceCard(candidate, quality, selected) { onPick(candidate) }
        }
    }
}

@Composable
private fun PlayerSourceCard(candidate: VideoSource, quality: String, selected: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val lit = focused || selected
    val tag = versionColor(candidate.language)
    val shape = RoundedCornerShape(6.dp)
    Row(Modifier.height(48.dp).widthIn(min = 150.dp, max = 380.dp)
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
