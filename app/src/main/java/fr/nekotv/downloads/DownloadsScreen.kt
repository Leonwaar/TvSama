package fr.nekotv.downloads

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.offline.Download
import com.streamflixreborn.streamflix.database.AppDatabase
import com.streamflixreborn.streamflix.database.entities.DownloadJob
import fr.nekotv.Accent
import fr.nekotv.Action
import fr.nekotv.Artwork
import fr.nekotv.Muted
import fr.nekotv.OfflineDownloads
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** One downloaded episode (or film) with its live Media3 state. */
internal data class DownloadItem(val job: DownloadJob, val download: Download?) {
    val done get() = job.status == "COMPLETED" || download?.state == Download.STATE_COMPLETED
    val failed get() = !done && (job.status == "FAILED" || download?.state == Download.STATE_FAILED)
    val active get() = !done && !failed && job.status in setOf("DOWNLOADING", "PENDING", "REMOVING")
    val progress get() = if (done) 100 else (download?.percentDownloaded?.toInt() ?: job.progress).coerceIn(0, 99)
    val bytes get() = maxOf(job.sizeBytes, download?.bytesDownloaded ?: 0L)
    val label get() = DownloadGroups.episodeLabel(job)
}

/** All downloads of one film or series: one card. */
internal data class DownloadGroup(val contentId: String, val title: String, val poster: String, val type: String, val items: List<DownloadItem>) {
    val bytes get() = items.sumOf { it.bytes }
    val activeCount get() = items.count { it.active }
    val isFilm get() = items.size == 1 && items.single().job.season == 0 && DownloadGroups.episodeOf(items.single().job) == null
}

internal object DownloadGroups {
    private val episodeTag = Regex("""\bS(\d+)E(\d+)\b""")
    /** Season/episode of a job, read from the title for downloads made by older versions. */
    fun episodeOf(job: DownloadJob): Pair<Int, Int>? =
        if (job.episode > 0) job.season to job.episode
        else episodeTag.find(job.title)?.let { it.groupValues[1].toInt() to it.groupValues[2].toInt() }
    fun showTitle(job: DownloadJob) = job.showTitle.ifBlank { job.title.substringBefore(" · S").trim() }
    /** "Épisode 4", or the episode's real title when it says more than its number. */
    fun episodeLabel(job: DownloadJob): String {
        val (_, number) = episodeOf(job) ?: return showTitle(job)
        val rest = job.title.substringAfter(" · ", "").replace(episodeTag, "").trim()
            .replace(Regex("""(?i)\s*\b(VOSTFR|VF|VOST)\b\s*$"""), "").trim()
        return if (rest.isBlank() || Regex("""(?iu)^(épisode|episode|ep\.?)\s*\d+$""").matches(rest)) "Épisode $number" else "$number. $rest"
    }

    fun group(items: List<DownloadItem>): List<DownloadGroup> =
        items.groupBy { it.job.contentId.ifBlank { showTitle(it.job) } }.map { (id, list) ->
            val sorted = list.sortedWith(compareBy({ episodeOf(it.job)?.first ?: 0 }, { episodeOf(it.job)?.second ?: 0 }))
            DownloadGroup(id, showTitle(sorted.first().job), list.firstNotNullOfOrNull { it.job.poster.ifBlank { null } }.orEmpty(),
                sorted.first().job.type, sorted)
        }.sortedWith(compareByDescending<DownloadGroup> { it.activeCount > 0 }.thenByDescending { g -> g.items.maxOf { it.job.createdAt } })

    fun size(bytes: Long): String = when {
        bytes >= 1_000_000_000L -> String.format(java.util.Locale.FRANCE, "%.1f Go", bytes / 1e9)
        bytes >= 1_000_000L -> "${bytes / 1_000_000} Mo"
        bytes > 0 -> "< 1 Mo"
        else -> ""
    }

    fun state(item: DownloadItem): String = when {
        item.done -> listOf("✓", size(item.bytes)).filter { it.isNotBlank() }.joinToString(" ")
        item.failed -> "Échec"
        item.job.status == "REMOVING" -> "Suppression…"
        item.job.status == "PENDING" && item.progress == 0 -> "En file"
        else -> listOf("${item.progress} %", item.job.speed.takeIf { it.isNotBlank() && it != "0 KB/s" }).filterNotNull().joinToString(" · ")
    }
}

@OptIn(UnstableApi::class)
@Composable
internal fun DownloadsScreen(
    context: android.content.Context,
    /** Plays one saved item; the list holds every saved episode of the title, in order. */
    onPlayDownloaded: (List<DownloadItem>, Int) -> Unit = { _, _ -> }
) {
    var items by remember { mutableStateOf<List<DownloadItem>?>(null) }
    var used by remember { mutableLongStateOf(0L) }
    var free by remember { mutableLongStateOf(0L) }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }

    LaunchedEffect(refresh) {
        val dao = runCatching { AppDatabase.getInstance(context).downloadJobDao() }.getOrNull()
        while (true) {
            val loaded = withContext(Dispatchers.IO) {
                val byId = runCatching { OfflineDownloads.getAllDownloads(context) }.getOrDefault(emptyList()).associateBy { it.request.id }
                val list = runCatching { dao?.getAllJobs().orEmpty() }.getOrDefault(emptyList()).map { DownloadItem(it, byId[it.id]) }
                used = runCatching { OfflineDownloads.usedBytes(context) }.getOrDefault(0L)
                free = runCatching { context.filesDir.usableSpace }.getOrDefault(0L)
                list
            }
            items = loaded
            delay(if (loaded.any { it.active }) 2_000 else 8_000)
        }
    }
    fun act(block: () -> Unit) { kotlin.concurrent.thread { block(); refresh++ } }

    val groups = remember(items) { DownloadGroups.group(items.orEmpty()) }
    val opened = groups.firstOrNull { it.contentId == openId }
    BackHandler(opened != null) { openId = null }

    BoxWithConstraints(Modifier.fillMaxSize()) {
    // Phones (< 600 dp): smaller grid, stacked detail and episode buttons under the title.
    val compact = maxWidth < 600.dp
    Column(Modifier.fillMaxSize().padding(horizontal = if (compact) 12.dp else 24.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        val storage = listOf(DownloadGroups.size(used).ifBlank { "0 Mo" } + " utilisés", DownloadGroups.size(free) + " libres").joinToString(" · ")
        if (compact) Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(opened?.title ?: "Téléchargements", style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(storage, color = Muted, fontSize = 13.sp)
        } else Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(opened?.title ?: "Téléchargements", style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false))
            Text(storage, color = Muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 4.dp))
        }
        when {
            items == null -> Unit
            groups.isEmpty() -> Text("Aucun téléchargement.", color = Muted)
            opened == null -> LazyVerticalGrid(GridCells.Adaptive(if (compact) 104.dp else 150.dp), horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 16.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
                items(groups, key = { it.contentId }) { group ->
                    DownloadCard(group) {
                        val single = group.items.singleOrNull()
                        if (group.isFilm && single != null && single.done) onPlayDownloaded(listOf(single), 0) else openId = group.contentId
                    }
                }
            }
            else -> {
                val summary = listOf(if (opened.isFilm) "Film" else "${opened.items.size} épisode(s)", DownloadGroups.size(opened.bytes))
                    .filter { it.isNotBlank() }.joinToString(" · ")
                val removeAll = { val id = opened.contentId; openId = null; act { OfflineDownloads.removeContent(context, id) } }
                val list: @Composable (Modifier) -> Unit = { listModifier ->
                LazyColumn(listModifier, verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
                    val seasons = opened.items.groupBy { DownloadGroups.episodeOf(it.job)?.first ?: 0 }
                    seasons.forEach { (season, list) ->
                        if (seasons.size > 1 || season > 0) item(key = "season$season") {
                            Text(if (season == 0) "Épisodes spéciaux" else "Saison $season", style = MaterialTheme.typography.titleMedium,
                                color = Accent, modifier = Modifier.padding(top = 6.dp))
                        }
                        items(list, key = { it.job.id }) { item ->
                            EpisodeRow(item, compact,
                                onPlay = {
                                    val ready = opened.items.filter { it.done }
                                    onPlayDownloaded(ready, ready.indexOfFirst { it.job.id == item.job.id })
                                },
                                onRetry = { act { OfflineDownloads.retry(context, item.job, item.download) } },
                                onRemove = { act { OfflineDownloads.removeDownload(context, item.job.id) } })
                        }
                    }
                }
                }
                if (compact) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Artwork(opened.poster, opened.title, Modifier.width(84.dp).aspectRatio(2f / 3f))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(summary, color = Muted, fontSize = 13.sp)
                            Action("‹ Retour", Modifier.fillMaxWidth()) { openId = null }
                            Action("Tout supprimer", Modifier.fillMaxWidth()) { removeAll() }
                        }
                    }
                    list(Modifier.fillMaxWidth())
                } else Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Column(Modifier.width(170.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Artwork(opened.poster, opened.title, Modifier.fillMaxWidth().aspectRatio(2f / 3f))
                        Text(summary, color = Muted, fontSize = 13.sp)
                        Action("Tout supprimer", Modifier.fillMaxWidth()) { removeAll() }
                        Action("‹ Retour", Modifier.fillMaxWidth()) { openId = null }
                    }
                    list(Modifier.weight(1f))
                }
            }
        }
    }
    }
}

@Composable
private fun DownloadCard(group: DownloadGroup, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column(Modifier.clip(RoundedCornerShape(8.dp))
        .background(if (focused) Color(0xFF2A2A2A) else Color.Transparent)
        .onFocusChanged { focused = it.isFocused }.clickable(onClick = onClick).padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box {
            Artwork(group.poster, group.title, Modifier.fillMaxWidth().aspectRatio(2f / 3f))
            val activeItems = group.items.filter { it.active }
            if (activeItems.isNotEmpty()) LinearProgressIndicator(
                progress = { activeItems.sumOf { it.progress } / (activeItems.size * 100f) },
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(4.dp), color = Accent, trackColor = Color(0x66000000))
            else if (group.items.all { it.done }) Text("✓", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 13.sp,
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).clip(RoundedCornerShape(10.dp)).background(Accent).padding(horizontal = 7.dp, vertical = 1.dp))
        }
        Text(group.title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(listOf(
            if (group.isFilm) "Film" else "${group.items.size} ép.",
            if (group.activeCount > 0) "${group.activeCount} en cours" else DownloadGroups.size(group.bytes),
            if (group.items.any { it.failed }) "${group.items.count { it.failed }} échec(s)" else ""
        ).filter { it.isNotBlank() }.joinToString(" · "), color = Muted, fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
private fun EpisodeRow(item: DownloadItem, compact: Boolean, onPlay: () -> Unit, onRetry: () -> Unit, onRemove: () -> Unit) {
    val details: @Composable ColumnScope.() -> Unit = {
        Text(item.label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = if (compact) 2 else 1, overflow = TextOverflow.Ellipsis)
        Text(listOf(DownloadGroups.state(item), item.job.quality, item.job.language).filter { it.isNotBlank() && it != "Auto" }.joinToString(" · "),
            color = when { item.done -> Accent; item.failed -> Color(0xFFFFB4AB); else -> Muted }, fontSize = 12.sp, maxLines = 1)
        if (item.active) LinearProgressIndicator(progress = { item.progress / 100f }, modifier = Modifier.fillMaxWidth().height(3.dp), color = Accent)
    }
    val primary: (@Composable (Modifier) -> Unit)? = when {
        item.done -> { m -> Action("▶ Regarder", m, primary = true, onClick = onPlay) }
        item.failed -> { m -> Action("↻ Réessayer", m, onClick = onRetry) }
        else -> null
    }
    val shape = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Color(0xFF171717))
    if (compact) Column(shape.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp), content = details)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            primary?.invoke(Modifier.weight(1f))
            Action(if (item.active) "Annuler" else "Supprimer", Modifier.weight(1f), onClick = onRemove)
        }
    } else Row(shape.padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp), content = details)
        val buttons = Modifier.width(130.dp)
        primary?.invoke(buttons) ?: Spacer(buttons)
        Action(if (item.active) "Annuler" else "Supprimer", buttons, onClick = onRemove)
    }
}
