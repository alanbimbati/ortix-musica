// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.mardous.booming.R
import com.mardous.booming.extensions.showToast
import com.mardous.booming.ui.component.compose.CollapsibleAppBarScaffold
import it.ortix.musica.radio.OrtixRadio
import it.ortix.musica.radio.Station
import it.ortix.musica.radio.StationError
import it.ortix.musica.radio.Stations
import it.ortix.musica.sync.MusicFolders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Un riquadro con un titolo, uguale nelle schermate aggiunte. */
@Composable
internal fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            content()
        }
    }
}

@Composable
internal fun Small(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** Percorso da leggere: senza il nome tecnico della memoria interna. */
internal fun shown(path: String) = path.replaceFirst(Regex("^/storage/emulated/\\d+(/|$)"), "").ifEmpty { "/" }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RadioScreen(margin: Int, onBack: () -> Unit, onStart: () -> Unit, onStation: (Station) -> Unit, onSyncthing: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val revision by OrtixRadio.revision.collectAsState()
    val folder = remember(revision) { OrtixRadio.folder }
    val active = remember(revision) { OrtixRadio.active }
    val stations = remember(revision) { OrtixRadio.stations() }
    val counts by produceState<OrtixRadio.Counts?>(null, revision) { value = withContext(Dispatchers.IO) { OrtixRadio.counts() } }
    var folders by remember { mutableStateOf<List<Pair<String, Int>>?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var removing by remember { mutableStateOf<Station?>(null) }

    CollapsibleAppBarScaffold(title = stringResource(R.string.radio_title), onBackClick = onBack, miniPlayerMargin = margin) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Section(stringResource(R.string.radio_folder_title)) {
                    Small(stringResource(R.string.radio_folder_help))
                    Text(folder?.let(::shown) ?: stringResource(R.string.radio_no_folder), style = MaterialTheme.typography.titleMedium)
                    val c = counts
                    if (folder != null && c != null) {
                        if (c.songs + c.speeches == 0) Text(stringResource(R.string.radio_folder_gone), color = MaterialTheme.colorScheme.error)
                        else {
                            Text(stringResource(R.string.radio_counts, c.songs, c.speeches))
                            Text(stringResource(R.string.radio_heard, c.heard, c.songs))
                        }
                        if (active) Text(stringResource(R.string.radio_on_air), color = MaterialTheme.colorScheme.primary)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (folder != null) Button(onStart, enabled = c != null && c.songs + c.speeches > 0) { Text(stringResource(R.string.radio_start)) }
                        OutlinedButton({
                            scope.launch {
                                folders = withContext(Dispatchers.IO) { candidates(context) }
                                if (folders.isNullOrEmpty()) context.showToast(R.string.radio_no_audio)
                            }
                        }) { Text(stringResource(if (folder == null) R.string.radio_choose_folder else R.string.radio_change_folder)) }
                        if (folder != null && (c?.heard ?: 0) > 0) TextButton({
                            OrtixRadio.forget(); context.showToast(R.string.radio_restart_done)
                        }) { Text(stringResource(R.string.radio_restart)) }
                    }
                    Small(stringResource(R.string.radio_speech_help))
                    Small(stringResource(R.string.radio_sync_help))
                    TextButton(onSyncthing) { Text(stringResource(R.string.radio_sync_state)) }
                }
            }
            item {
                Section(stringResource(R.string.station_title)) {
                    Small(stringResource(R.string.station_help))
                    stations.forEach { s ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onStation(s) }.heightIn(min = 56.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(painterResource(R.drawable.ic_radio_24dp), null)
                            Column(Modifier.weight(1f)) {
                                Text(s.name, style = MaterialTheme.typography.titleMedium)
                                Small(Stations.host(s.url))
                            }
                            IconButton({ removing = s }) {
                                Icon(painterResource(R.drawable.ic_delete_24dp), stringResource(R.string.station_delete, s.name))
                            }
                        }
                    }
                    OutlinedButton({ adding = true }) { Text(stringResource(R.string.station_add)) }
                }
            }
        }
    }

    folders?.takeIf { it.isNotEmpty() }?.let { list ->
        AlertDialog(
            onDismissRequest = { folders = null },
            confirmButton = { TextButton({ folders = null }) { Text(stringResource(android.R.string.cancel)) } },
            title = { Text(stringResource(R.string.radio_choose_folder)) },
            text = {
                LazyColumn {
                    items(list) { (path, n) ->
                        Row(
                            Modifier.fillMaxWidth().clickable { OrtixRadio.folder = path; folders = null }.heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(shown(path), Modifier.weight(1f).padding(vertical = 8.dp))
                            Text("$n", Modifier.padding(start = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            },
        )
    }
    if (adding) AddStation { adding = false }
    removing?.let { s ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.station_delete, s.name)) },
            confirmButton = { TextButton({ OrtixRadio.remove(s); removing = null }) { Text(stringResource(R.string.remove)) } },
            dismissButton = { TextButton({ removing = null }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

/** Le cartelle che contengono audio, anche nelle sottocartelle, con il numero di file. */
private fun candidates(context: android.content.Context): List<Pair<String, Int>> {
    val count = java.util.TreeMap<String, Int>(String.CASE_INSENSITIVE_ORDER)
    for (f in MusicFolders.read(context)) for (m in f.files) {
        val top = MusicFolders.volume(f.path)
        var dir = "${f.path}/${m.path}".substringBeforeLast('/')
        while (dir.length > top.length) { count.merge(dir, 1, Int::plus); dir = dir.substringBeforeLast('/') }
    }
    return count.toList()
}

@Composable
private fun AddStation(onDone: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var address by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<StationError?>(null) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    val host = Stations.host(address)
    if (confirm) {
        AlertDialog(
            onDismissRequest = onDone,
            title = { Text(stringResource(R.string.station_confirm_title, host)) },
            text = {
                Text(stringResource(R.string.station_confirm, host) +
                    if (address.trim().startsWith("http://", true)) "\n\n" + stringResource(R.string.station_confirm_clear) else "")
            },
            confirmButton = {
                TextButton({ OrtixRadio.add(Station(name.trim().ifEmpty { host }, address.trim())); onDone() }) { Text(stringResource(R.string.add_)) }
            },
            dismissButton = { TextButton({ confirm = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
        return
    }
    fun next() { error = Stations.check(address); confirm = error == null }
    AlertDialog(
        onDismissRequest = onDone,
        modifier = Modifier.imePadding(),
        properties = DialogProperties(decorFitsSystemWindows = false),
        title = { Text(stringResource(R.string.station_add)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.station_name)) }, singleLine = true)
                OutlinedTextField(
                    address, { address = it; error = null },
                    label = { Text(stringResource(R.string.station_address)) },
                    singleLine = true,
                    isError = error != null,
                    supportingText = error?.let { e -> {
                        Text(stringResource(when (e) {
                            StationError.NOT_AN_ADDRESS -> R.string.station_not_address
                            StationError.PLAYLIST -> R.string.station_playlist
                            StationError.CREDENTIALS -> R.string.station_credentials
                        }))
                    } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions { next() },
                )
            }
        },
        confirmButton = { TextButton(::next) { Text(stringResource(R.string.continue_)) } },
        dismissButton = { TextButton(onDone) { Text(stringResource(android.R.string.cancel)) } },
    )
}
