package fr.nekotv

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** Local, user-selected backup files never contain cloud credentials. */
private val backupPreferenceFiles = listOf("sources", "tvsama_library", "tvsama_settings")
internal val localPairingKeys = setOf("pairing_token", "paired_tv_token", "paired_tv_host", "paired_tv_device")
internal fun portablePreference(file: String, key: String) = file != "tvsama_settings" || key !in localPairingKeys

internal fun exportLibraryPreferences(context: Context): JSONObject {
    val files = JSONObject()
    backupPreferenceFiles.forEach { name ->
        val entries = JSONObject()
        context.getSharedPreferences(name, Context.MODE_PRIVATE).all.forEach { (key, value) ->
            if (!portablePreference(name, key)) return@forEach
            val type = when (value) {
                is String -> "string"
                is Boolean -> "boolean"
                is Int -> "int"
                is Long -> "long"
                is Float -> "float"
                is Set<*> -> "strings"
                else -> return@forEach
            }
            entries.put(key, JSONObject().put("type", type).put("value", if (value is Set<*>) JSONArray(value.toList()) else value))
        }
        files.put(name, entries)
    }
    return files
}

internal fun restoreLibraryPreferences(context: Context, files: JSONObject) {
    backupPreferenceFiles.forEach { name ->
        val entries = files.optJSONObject(name) ?: return@forEach
        val preferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val edit = preferences.edit().clear()
        if (name == "tvsama_settings") localPairingKeys.forEach { key ->
            preferences.getString(key, null)?.let { edit.putString(key, it) }
        }
        entries.keys().forEach { key ->
            if (!portablePreference(name, key)) return@forEach
            val entry = entries.getJSONObject(key)
            when (entry.getString("type")) {
                "string" -> edit.putString(key, entry.getString("value"))
                "boolean" -> edit.putBoolean(key, entry.getBoolean("value"))
                "int" -> edit.putInt(key, entry.getInt("value"))
                "long" -> edit.putLong(key, entry.getLong("value"))
                "float" -> edit.putFloat(key, entry.getDouble("value").toFloat())
                "strings" -> edit.putStringSet(key, entry.getJSONArray("value").let { array -> (0 until array.length()).map { array.getString(it) }.toSet() })
            }
        }
        check(edit.commit()) { "Écriture impossible" }
    }
}

@Composable
fun AdvancedSettings() {
    val context = LocalContext.current
    var feedback by remember { mutableStateOf("") }
    var pendingRestore by remember { mutableStateOf<JSONObject?>(null) }
    var showLicenses by remember { mutableStateOf(false) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            feedback = runCatching {
                val files = exportLibraryPreferences(context)
                val data = JSONObject().put("app", "TvSama").put("version", 1).put("preferences", files)
                requireNotNull(context.contentResolver.openOutputStream(uri)).bufferedWriter().use { it.write(data.toString(2)) }
                "Sauvegarde enregistrée."
            }.getOrElse { "Sauvegarde impossible : ${it.localizedMessage}" }
        }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                val bytes = requireNotNull(context.contentResolver.openInputStream(uri)).use { it.readBytesWithLimit(4 * 1024 * 1024) }
                val data = JSONObject(bytes.toString(Charsets.UTF_8))
                require(data.optString("app") == "TvSama" && data.optInt("version") == 1) { "Format de sauvegarde non reconnu" }
                val files = data.getJSONObject("preferences")
                // Validate the entire document before changing any preference.
                backupPreferenceFiles.forEach { name ->
                    files.optJSONObject(name)?.let { entries ->
                        entries.keys().forEach { key -> validateEntry(entries.getJSONObject(key)) }
                    }
                }
                pendingRestore = files
            }.onFailure { feedback = "Restauration impossible : ${it.localizedMessage}" }
        }
    }
    SettingButtons {
        Action("Exporter ma bibliothèque", settingWide()) { export.launch("TvSama-sauvegarde.json") }
        Action("Restaurer une sauvegarde", settingWide()) { restore.launch(arrayOf("application/json", "text/plain")) }
        Action("Crédits et licences", settingWide()) { showLicenses = true }
    }
    if (feedback.isNotEmpty()) Text(feedback, color = Muted, fontSize = 13.sp)
    pendingRestore?.let { files ->
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text("Restaurer la bibliothèque ?") },
            text = { Text("Les favoris, l’historique et les sources présents dans cette sauvegarde remplaceront les données locales correspondantes. Relancez ensuite TvSama.") },
            confirmButton = {
                TextButton(onClick = {
                    feedback = runCatching {
                        restoreLibraryPreferences(context, files)
                        "Sauvegarde restaurée. Fermez puis relancez TvSama pour charger les données."
                    }.getOrElse { "Restauration impossible : ${it.localizedMessage}" }
                    pendingRestore = null
                }) { Text("Restaurer") }
            },
            dismissButton = { TextButton(onClick = { pendingRestore = null }) { Text("Annuler") } },
        )
    }
    if (showLicenses) LicensesDialog { showLicenses = false }
}

/**
 * Credits, third-party components and full licence texts. A lazy list: only the paragraphs on
 * screen are laid out. With the remote, the list takes the focus and Up/Down scroll it; past
 * its end, Down goes on to « Fermer ». No focus stop per paragraph.
 */
@Composable
private fun LicensesDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val paragraphs = remember {
        LicenseTexts.paragraphs { path -> runCatching { context.assets.open(path).bufferedReader().use { it.readText() } }.getOrNull() }
    }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    val step = with(LocalDensity.current) { 160.dp.toPx() }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Crédits et licences") },
        text = {
            LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp).focusRequester(focus).focusable()
                    .semantics { contentDescription = "Crédits et licences, flèches haut et bas pour défiler" }
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        val distance = when (event.key) {
                            Key.DirectionDown -> step.takeIf { list.canScrollForward }
                            Key.DirectionUp -> (-step).takeIf { list.canScrollBackward }
                            else -> null
                        } ?: return@onPreviewKeyEvent false
                        scope.launch { list.animateScrollBy(distance) }
                        true
                    }) {
                items(paragraphs.size) { index ->
                    val paragraph = paragraphs[index]
                    if (paragraph.heading) Text(paragraph.text, color = Accent, fontWeight = FontWeight.Bold, fontSize = 15.sp,
                        modifier = Modifier.padding(top = if (index == 0) 0.dp else 14.dp))
                    else Text(paragraph.text, color = Color(0xFFD6D6D6), fontSize = 12.sp, lineHeight = 17.sp)
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Fermer") } },
    )
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

private fun validateEntry(entry: JSONObject) {
    when (entry.getString("type")) {
        "string" -> require(entry.get("value") is String)
        "boolean" -> require(entry.get("value") is Boolean)
        "int" -> entry.getInt("value")
        "long" -> entry.getLong("value")
        "float" -> require(entry.getDouble("value").toFloat().isFinite())
        "strings" -> entry.getJSONArray("value").let { values -> (0 until values.length()).forEach { require(values.get(it) is String) } }
        else -> error("Type de préférence non reconnu")
    }
}

private fun java.io.InputStream.readBytesWithLimit(limit: Int): ByteArray {
    val buffer = java.io.ByteArrayOutputStream()
    val chunk = ByteArray(8192)
    while (true) {
        val count = read(chunk)
        if (count < 0) break
        require(buffer.size() + count <= limit) { "Sauvegarde trop volumineuse" }
        buffer.write(chunk, 0, count)
    }
    return buffer.toByteArray()
}
