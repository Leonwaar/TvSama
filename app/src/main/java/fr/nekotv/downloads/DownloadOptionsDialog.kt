package fr.nekotv.downloads

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.nekotv.VideoSource

@Composable
fun DownloadOptionsDialog(
    sources: List<VideoSource>,
    language: String = "VF",
    contentTitle: String = "",
    onConfirm: (VideoSource) -> Unit,
    onDismiss: () -> Unit
) {
    val savable = remember(sources) { sources.filter { fr.nekotv.OfflineDownloads.downloadableSource(it) != null } }
    var selectedSource by remember(savable) { mutableStateOf<VideoSource?>(fr.nekotv.OfflineDownloads.chooseDownloadSource(savable, language) ?: savable.firstOrNull()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Télécharger") },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                LazyColumn(modifier = Modifier.heightIn(max = 300.dp)) {
                    if (savable.isEmpty()) item { Text("Aucune de ces sources ne peut être enregistrée.") }
                    items(savable) { source ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedSource = source }
                                .padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = (selectedSource == source),
                                onClick = { selectedSource = source }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(fr.nekotv.sourceLabel(source, language, contentTitle).removePrefix("▶ "), style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                                Text(if (source.provider == "Torrentio") "Torrent" else source.provider, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    selectedSource?.let { onConfirm(it) }
                },
                enabled = selectedSource != null
            ) {
                Text("Télécharger")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Annuler")
            }
        }
    )
}
