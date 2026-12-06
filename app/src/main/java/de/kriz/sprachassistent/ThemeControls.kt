package de.kriz.sprachassistent

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class ThemeControls(
    val library: ThemeLibrary,
    val catalog: Map<String, SharedTheme>,
    val busy: Boolean,
    val message: String?,
    val onImport: () -> Unit,
    val onSelect: (String?) -> Unit,
    val onRemove: (String) -> Unit,
    val onMode: (Appearance) -> Unit
)

@Composable
internal fun rememberThemeControls(): ThemeControls {
    val context = LocalContext.current.applicationContext
    val catalog = remember(context) { loadBundledCatalog(context) }
    val store = remember(context, catalog) { ThemeLibraryStore(context, catalog.keys) }
    val scope = rememberCoroutineScope()
    var library by remember(store) { mutableStateOf(store.load()) }
    var busy by remember { mutableStateOf(false) }
    var message by rememberSaveable { mutableStateOf<String?>(null) }

    fun edit(block: (ThemeLibrary) -> ThemeLibrary) {
        if (busy) return
        val current = library
        busy = true
        message = null
        scope.launch {
            try {
                val next = withContext(Dispatchers.IO) {
                    block(current).also { store.save(it) }
                }
                library = next
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                message = error.message?.takeIf { it.length <= 130 && error is IllegalArgumentException }
                    ?: tr(R.string.ui_die_designdatei_konnte_nicht_gelesen_oder_gespe)
            } finally {
                busy = false
            }
        }
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) edit { current ->
            val imported = store.readImport(uri)
            val previous = current.entries.firstOrNull { it.source == imported.source }
            if (previous != null) current.select(previous.id) else {
                require(current.entries.size < MAX_THEME_ENTRIES) { tr(R.string.ui_die_sammlung_ist_voll_entferne_zuerst_ein_desig) }
                current.copy(entries = current.entries + imported).select(imported.id)
            }
        }
    }

    return ThemeControls(
        library, catalog, busy, message,
        onImport = { if (!busy) launcher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
        onSelect = { id -> if (library.selectedId != id) edit { it.select(id) } },
        onRemove = { id -> edit { it.remove(id) } },
        onMode = { appearance -> edit { it.copy(modeOverride = appearance) } }
    )
}

@Composable
internal fun ImportedThemeSettings(controls: ThemeControls) {
    var showCatalog by rememberSaveable { mutableStateOf(false) }
    Text(tr(R.string.ui_designsammlung), style = MaterialTheme.typography.titleMedium)
    FilterChip(
        selected = controls.library.selectedId == null,
        onClick = { controls.onSelect(null) },
        enabled = !controls.busy,
        label = { Text(tr(R.string.ui_mitgeliefertes_design)) }
    )
    val selectedCatalog = controls.catalog[controls.library.selectedId]
    OutlinedButton(onClick = { showCatalog = true }, enabled = !controls.busy) {
        Text(selectedCatalog?.name?.let { "Canva · $it" } ?: "Canva-Paletten (${controls.catalog.size})")
    }
    if (showCatalog) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showCatalog = false },
            title = { Text("Canva-Paletten") },
            text = {
                androidx.compose.foundation.lazy.LazyColumn {
                    items(controls.catalog.size) { index ->
                        val (id, theme) = controls.catalog.entries.elementAt(index)
                        TextButton(onClick = {
                            controls.onSelect(id)
                            showCatalog = false
                        }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (id == controls.library.selectedId) "✓ ${theme.name}" else theme.name)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showCatalog = false }) { Text("Schließen") } }
        )
    }
    controls.library.entries.forEach { entry ->
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                modifier = Modifier.weight(1f),
                selected = controls.library.selectedId == entry.id,
                onClick = { controls.onSelect(entry.id) },
                enabled = !controls.busy,
                label = { Text(entry.theme.name) }
            )
            TextButton(
                onClick = { controls.onRemove(entry.id) },
                enabled = !controls.busy,
                modifier = Modifier.semantics { contentDescription = tr(R.string.ui_design_1_s_entfernen, entry.theme.name) }
            ) { Text("×") }
        }
    }
    OutlinedButton(onClick = controls.onImport, enabled = !controls.busy) { Text(tr(R.string.ui_design_importieren)) }
    controls.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}
