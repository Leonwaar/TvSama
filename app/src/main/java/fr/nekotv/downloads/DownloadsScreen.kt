package fr.nekotv.downloads

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.offline.Download
import com.streamflixreborn.streamflix.database.AppDatabase
import com.streamflixreborn.streamflix.database.entities.DownloadJob
import fr.nekotv.OfflineDownloads
import kotlinx.coroutines.delay

@OptIn(UnstableApi::class)
@Composable
fun DownloadsScreen(context: android.content.Context) {
    var downloads by remember { mutableStateOf(emptyList<Download>()) }
    var jobs by remember { mutableStateOf(emptyList<DownloadJob>()) }

    LaunchedEffect(Unit) {
        while (true) {
            downloads = OfflineDownloads.getAllDownloads(context)
            runCatching {
                jobs = AppDatabase.getInstance(context).downloadJobDao().getAllJobs()
            }
            delay(1000)
        }
    }

    LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text("Téléchargements", style = MaterialTheme.typography.headlineMedium)
            Spacer(modifier = Modifier.height(8.dp))
            if (jobs.isEmpty()) {
                Text("Aucun téléchargement en cours ou terminé.", color = androidx.compose.ui.graphics.Color(0xFFB8B8B8))
            }
        }
        val enriched = jobs.map { job ->
            val dl = downloads.firstOrNull { it.request.id == job.id }
            job to dl
        }
        items(enriched, key = { it.first.id }) { (job, dl) ->
            val progress = dl?.percentDownloaded?.div(100f) ?: if (job.status == "COMPLETED") 1f else 0f
            val stateLabel = when {
                dl?.state == Download.STATE_COMPLETED || job.status == "COMPLETED" -> "✓ Terminé"
                dl?.state == Download.STATE_DOWNLOADING -> "${dl.percentDownloaded.toInt().coerceIn(0, 99)} %"
                dl?.state == Download.STATE_QUEUED || job.status == "PENDING" -> "En file d'attente…"
                dl?.state == Download.STATE_FAILED || job.status == "FAILED" -> "✗ Échec"
                else -> job.status
            }
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(job.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                                maxLines = 2)
                            Text("${job.quality} · ${job.language} · ${job.type}",
                                style = MaterialTheme.typography.bodySmall,
                                color = androidx.compose.ui.graphics.Color(0xFFB8B8B8))
                        }
                        TextButton(onClick = { OfflineDownloads.removeDownload(context, job.id) }) {
                            Text("Retirer")
                        }
                    }
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    Text(stateLabel, style = MaterialTheme.typography.labelSmall,
                        color = when {
                            stateLabel.startsWith("✓") -> androidx.compose.ui.graphics.Color(0xFFC8F36B)
                            stateLabel.startsWith("✗") -> androidx.compose.ui.graphics.Color(0xFFFFB4AB)
                            else -> androidx.compose.ui.graphics.Color(0xFFB8B8B8)
                        })
                }
            }
        }
    }
}
