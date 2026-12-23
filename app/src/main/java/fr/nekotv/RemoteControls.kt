package fr.nekotv

import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import kotlinx.coroutines.delay
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** "12:05" or "1:02:05". */
internal fun remoteClock(ms: Long): String {
    val seconds = (ms.coerceAtLeast(0) / 1000)
    val h = seconds / 3600; val m = (seconds % 3600) / 60; val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/**
 * The phone's remote for the paired TV. What is playing and its controls first; when nothing
 * plays, the titles to resume there. Sources are always found on this phone, never on the TV.
 */
@Composable
internal fun RemoteControls(onBack: () -> Unit, resume: List<SavedPlayback> = emptyList(), busy: String = "",
    onEpisode: (Boolean) -> Unit = {}, onResume: (SavedPlayback) -> Unit = {}, onSearch: () -> Unit = {}) {
    val context = LocalContext.current
    val target by RemoteLink.target.collectAsState()
    val reachable by RemoteLink.reachable.collectAsState()
    val state by RemoteLink.snapshot.collectAsState()
    val playback = state.playback
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf("") }
    var dragging by remember { mutableStateOf<Float?>(null) }
    if (target == null) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionTitle("Télécommande", "Scannez le QR code affiché par la télévision.")
            CastRouteButton(Modifier.size(56.dp))
            Action("Retour", onClick = onBack)
        }
        return
    }
    fun command(action: String, position: Long = 0, key: String = "") { scope.launch {
        try { RemoteLink.send(context, RemoteCommand(action = action, position = position, query = key)); error = "" }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = "Télévision injoignable. Vérifiez le Wi-Fi et que TvSama est ouvert." }
    } }
    val status = when (reachable) {
        false -> "Télévision injoignable · même Wi-Fi et TvSama ouvert ?"
        true -> "Télévision connectée"
        null -> "Connexion à la télévision…"
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)) {
        RowHeading("Télécommande", status, large = true)
        if (busy.isNotBlank()) Text(busy, color = Accent)
        if (error.isNotBlank()) Text(error, color = Coral)
        if (playback.title.isNotBlank()) {
            Column(Modifier.fillMaxWidth().background(Color(0xFF171717), RoundedCornerShape(16.dp))
                .border(1.dp, Line, RoundedCornerShape(16.dp)).padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(playback.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    playback.episode?.takeIf { playback.anime?.tag == "Série" }?.let { current ->
                        Text("Saison ${current.seasonNumber} · Épisode ${current.number}", color = Muted, fontSize = 13.sp, maxLines = 1)
                    }
                }
                if (playback.duration > 0) Column(Modifier.fillMaxWidth()) {
                    Slider(value = (dragging ?: playback.position.toFloat()).coerceIn(0f, playback.duration.toFloat()),
                        onValueChange = { dragging = it }, valueRange = 0f..playback.duration.toFloat(),
                        colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Accent, inactiveTrackColor = Line),
                        onValueChangeFinished = { dragging?.let { command("seek", it.toLong()) }; dragging = null })
                    Row(Modifier.fillMaxWidth()) {
                        Text(remoteClock(dragging?.toLong() ?: playback.position), color = Muted, fontSize = 13.sp)
                        Spacer(Modifier.weight(1f))
                        Text("−" + remoteClock(playback.duration - (dragging?.toLong() ?: playback.position)), color = Muted, fontSize = 13.sp)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    RemoteSeekKey("Reculer de 15 secondes, maintenir pour accélérer", R.drawable.ic_seek_back) { command("seek_by", -it) }
                    IconAction(if (playback.playing) R.drawable.ic_remote_pause else R.drawable.ic_remote_play,
                        if (playback.playing) "Pause" else "Lecture", Modifier.size(80.dp), iconSize = 34.dp) { command("toggle") }
                    RemoteSeekKey("Avancer de 15 secondes, maintenir pour accélérer", R.drawable.ic_seek_forward) { command("seek_by", it) }
                }
                if (playback.hasPrevious || playback.hasNext) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Action("‹ Épisode précédent", enabled = playback.hasPrevious && busy.isBlank()) { onEpisode(false) }
                    Action("Épisode suivant ›", enabled = playback.hasNext && busy.isBlank()) { onEpisode(true) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                IconAction(R.drawable.ic_volume_down, "Baisser le son", Modifier.size(56.dp)) { command("key", key = "volume_down") }
                IconAction(R.drawable.ic_volume_up, "Monter le son", Modifier.size(56.dp)) { command("key", key = "volume_up") }
                Spacer(Modifier.weight(1f))
                Action("Arrêter") { command("key", key = "back") }
            }
            val servers = playback.sources.orEmpty()
            if (servers.size > 1) RemoteChoice("Source", servers.getOrNull(playback.sourceIndex) ?: "Choisir", servers, playback.sourceIndex) { index ->
                command("source", position = index.toLong(), key = servers[index])
            }
            // One list, the TV's current setting shown: choosing replaces it.
            val sleepChoices = listOf(0) + SleepTimer.options
            RemoteChoice("Mise en veille", if (playback.sleepLeft > 0) "Arrêt dans ${(playback.sleepLeft / 60_000L) + 1} min" else "Désactivée",
                sleepChoices.map { if (it == 0) "Désactivée" else SleepTimer.label(it) }, if (playback.sleepLeft > 0) -1 else 0) { index ->
                command("sleep", position = sleepChoices[index].toLong().takeIf { it > 0 } ?: SLEEP_OFF)
            }
        } else {
            Text("Rien en lecture sur la télévision.", color = Muted)
            val titles = resume.take(6)
            if (titles.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Reprendre sur la télévision", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                titles.forEach { entry ->
                    val left = (entry.duration - entry.position).takeIf { entry.duration > 0 && it > 60_000 }?.let { " · ${it / 60_000} min restantes" }.orEmpty()
                    val label = entry.anime.title + (if (entry.anime.tag == "Série" && entry.number > 0) " · S${entry.season} E${entry.number}" else "") + left
                    Action(label, Modifier.fillMaxWidth(), enabled = busy.isBlank()) { onResume(entry) }
                }
            }
            Action("Chercher un titre", primary = true, onClick = onSearch)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Action("Délier la télévision") { RemoteLink.disconnect(context); onBack() }
            Action("Fermer", onClick = onBack)
        }
    }
}


/** A setting of the TV as one line: its current value, and the list to replace it. */
@Composable
private fun RemoteChoice(label: String, value: String, options: List<String>, selected: Int, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).border(1.dp, Line, RoundedCornerShape(10.dp))
            .clickable(role = Role.Button) { open = true }.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = Muted, fontSize = 13.sp)
            Text(value, Modifier.weight(1f).padding(start = 12.dp), fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("  ▾", color = Muted)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEachIndexed { index, option ->
                DropdownMenuItem(text = { Text(option, color = if (index == selected) Accent else Color.White,
                    fontWeight = if (index == selected) FontWeight.SemiBold else FontWeight.Normal) },
                    onClick = { open = false; if (index != selected) onPick(index) })
            }
        }
    }
}

@Composable
private fun RemoteSeekKey(description: String, icon: Int, onSeek: (Long) -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val callback by rememberUpdatedState(onSeek)
    LaunchedEffect(pressed) {
        if (pressed) {
            val started = android.os.SystemClock.elapsedRealtime()
            delay(android.view.ViewConfiguration.getLongPressTimeout().toLong() + 100)
            while (true) {
                callback(seekIncrement(android.os.SystemClock.elapsedRealtime() - started))
                delay(250)
            }
        }
    }
    Box(Modifier.size(64.dp).background(if (pressed) Color(0xFF454545) else Color(0xFF171717), RoundedCornerShape(12.dp))
        .border(1.dp, Line, RoundedCornerShape(12.dp))
        .semantics { contentDescription = description }
        .combinedClickable(interactionSource = interaction, indication = androidx.compose.foundation.LocalIndication.current,
            role = Role.Button, onClick = { callback(15_000) }, onLongClick = {}), contentAlignment = Alignment.Center) {
        // The arrow turns around the seconds it skips, like the player's own keys.
        Icon(painterResource(icon), contentDescription = null, tint = Color.White, modifier = Modifier.size(40.dp))
        Text("15", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
    }
}
