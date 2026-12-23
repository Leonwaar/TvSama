package fr.nekotv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** The address a source uses, and the one the directories found (if any). */
@Composable
internal fun SourceAddressLines(name: String, revision: Int) {
    val manager = StreamFlixProviderManager.getInstance()
    val current = remember(name, revision) { manager.currentAddress(name) }
    val pending = remember(name, revision) { manager.pendingAddress(name)?.takeIf { it.trimEnd('/') != current?.trimEnd('/') } }
    val custom = remember(name, revision) { manager.customAddress(name) != null }
    current?.let { Text((if (custom) "Adresse personnalisée · " else "Adresse · ") + it, color = Muted, fontSize = 12.sp, maxLines = 1) }
    pending?.let { Text("Nouvelle adresse trouvée · $it", color = Accent, fontSize = 12.sp, maxLines = 1) }
}

/**
 * « Utiliser la nouvelle adresse » (the one found), « Ouvrir le site » (validation or the web
 * catalogue) and « Adresse perso… » (any https link, kept until the user goes back to automatic).
 */
@Composable
internal fun SourceAddressActions(name: String, revision: Int, openLabel: String, onChanged: () -> Unit, onOpenSite: (String) -> Unit) {
    val manager = StreamFlixProviderManager.getInstance()
    val scope = rememberCoroutineScope()
    val current = remember(name, revision) { manager.currentAddress(name) }
    val pending = remember(name, revision) { manager.pendingAddress(name)?.takeIf { it.trimEnd('/') != current?.trimEnd('/') } }
    val custom = remember(name, revision) { manager.customAddress(name) }
    var busy by remember(name) { mutableStateOf(false) }
    var editing by remember(name) { mutableStateOf(false) }
    var typed by remember(name) { mutableStateOf("") }
    var error by remember(name) { mutableStateOf("") }

    fun run(block: suspend () -> Unit) {
        if (busy) return
        busy = true; error = ""
        scope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.message ?: "Adresse refusée" }
            finally { busy = false; onChanged() }
        }
    }

    if (pending != null) Action(if (busy) "Application…" else "Utiliser la nouvelle adresse", primary = true, enabled = !busy) {
        run { manager.applyPendingAddress(name) }
    }
    (pending ?: current)?.let { url -> Action(openLabel) { onOpenSite(url) } }
    Action(if (custom != null) "Adresse perso ✎" else "Adresse perso…") { typed = custom ?: current.orEmpty(); error = ""; editing = true }

    if (editing) AlertDialog(onDismissRequest = { if (!busy) editing = false }, title = { Text("Adresse de $name") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Collez le lien du site (https://…). TvSama vérifie qu’il répond, puis l’utilise pour tout : catalogue, fiches et lecteurs. Les annuaires automatiques ne le remplaceront plus.",
                color = Muted, fontSize = 13.sp)
            OutlinedTextField(typed, { typed = it; error = "" }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("https://…") })
            if (busy) BusyBar(Modifier.fillMaxWidth())
            if (error.isNotBlank()) Text(error, color = Coral, fontSize = 13.sp)
        }
    }, confirmButton = {
        TextButton(enabled = !busy && typed.isNotBlank(), onClick = {
            val address = typed.trim().let { if ("://" in it) it else "https://$it" }
            run { manager.useAddress(name, address, custom = true); editing = false }
        }) { Text("Utiliser cette adresse") }
    }, dismissButton = {
        Column {
            if (custom != null) TextButton(enabled = !busy, onClick = { manager.clearCustomAddress(name); editing = false; onChanged() }) {
                Text("Revenir à l’adresse automatique", color = Color.White)
            }
            TextButton(enabled = !busy, onClick = { editing = false }) { Text("Annuler") }
        }
    })
}
