// Ortix Musica, GPL-3.0-or-later. Testi e regole da Ortix Note e Ortix File.
package it.ortix.musica.ui

import it.ortix.musica.sync.SyncMonitor
import it.ortix.musica.sync.SongState
import it.ortix.musica.sync.Overview
import it.ortix.musica.sync.LinkState
import it.ortix.musica.sync.Headline
import it.ortix.musica.sync.HeadKind
import it.ortix.musica.sync.FolderSync
import org.koin.compose.koinInject
import android.text.format.Formatter
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.Alignment
import androidx.compose.material3.Switch
import androidx.compose.material3.Icon
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.mardous.booming.R
import com.mardous.booming.data.local.room.InclExclDao
import com.mardous.booming.ui.screen.library.LibraryViewModel
import com.mardous.booming.ui.screen.library.ReloadType
import it.ortix.musica.sync.Catalogue
import org.koin.compose.viewmodel.koinActivityViewModel
import com.mardous.booming.extensions.showToast
import com.mardous.booming.ui.component.compose.CollapsibleAppBarScaffold
import it.ortix.musica.sync.StClient
import it.ortix.musica.sync.StState
import it.ortix.musica.sync.Syncthing
import it.ortix.musica.sync.SyncthingKey
import it.ortix.musica.sync.WrongKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

private val packages = listOf("com.github.catfriend1.syncthingfork", "com.github.catfriend1.syncthingandroid", "com.nutomic.syncthingandroid")

private fun syncthingApp(c: Context): Intent? = packages.firstNotNullOfOrNull { c.packageManager.getLaunchIntentForPackage(it) }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SyncthingScreen(margin: Int, onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember { SyncthingKey(context) }
    val monitor = koinInject<SyncMonitor>()
    // Lo stato lo tiene aggiornato SyncMonitor, finché l'app è aperta: qui si guarda e basta.
    val overview by monitor.overview.collectAsStateWithLifecycle()
    val icons by SyncBadges.enabled.collectAsStateWithLifecycle()
    val answer = rememberOrtixAnswer()
    val ortix = answer?.view
    val ortixHere = rememberOrtixInstalled()
    var asking by remember { mutableStateOf(false) }
    var forgetting by remember { mutableStateOf(false) }
    val saved = overview.link != LinkState.NO_KEY || store.saved

    // Tornando da Syncthing può essere cambiato qualcosa che senza chiave nessuno annuncia.
    LifecycleResumeEffect(Unit) { monitor.libraryChanged(); onPauseOrDispose { } }

    CollapsibleAppBarScaffold(title = stringResource(R.string.st_screen), onBackClick = onBack, miniPlayerMargin = margin) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ortix?.let { view ->
                item {
                    Section(stringResource(R.string.ox_sync)) {
                        val (icon, color, title) = view.look()
                        Line(icon, color, stringResource(title), MaterialTheme.typography.titleMedium)
                        OrtixActions(view)
                        // Con un Ortix di prima della 0.9.0 si vede solo la cartella dell'app.
                        OrtixNotice(answer?.link, several = true)
                    }
                }
            }
            if (ortix == null && answer?.link == OrtixLink.SILENT) item {
                Section(stringResource(R.string.ox_sync)) { OrtixNotice(answer?.link) }
            }
            if (!ortixHere) item {
                Section(stringResource(R.string.ox_missing_title)) {
                    Text(stringResource(R.string.ox_missing))
                    GetOrtix()
                }
            }
            item { Summary(overview) }
            item { CatalogueSection(overview) { monitor.libraryChanged() } }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!saved || overview.link == LinkState.WRONG_KEY || overview.link == LinkState.NEW_CERTIFICATE)
                            Button({ asking = true }) { Text(stringResource(R.string.st_connect)) }
                        OutlinedButton({ monitor.recheck() }, enabled = !overview.checking) { Text(stringResource(if (overview.checking) R.string.st_checking else R.string.st_check)) }
                        if (saved) TextButton({ forgetting = true }) { Text(stringResource(R.string.st_forget)) }
                    }
                    if (!saved) Small(stringResource(R.string.st_connect_why))
                    Small(stringResource(R.string.st_intro))
                }
            }
            if (overview.folders?.isEmpty() == true && !overview.checking) item { Text(stringResource(R.string.st_no_music)) }
            items(overview.folders.orEmpty().sortedBy { !it.linked }, key = { it.folder.path }) { f -> FolderCard(f, saved, overview.at.takeIf { overview.link == LinkState.OK }, ortixHere) }
            item { Legend(icons) { SyncBadges.show(context, it) } }
        }
    }

    if (asking) KeyDialog(store) { ok -> asking = false; if (ok) monitor.recheck() }
    if (forgetting) AlertDialog(
        onDismissRequest = { forgetting = false },
        title = { Text(stringResource(R.string.st_forget_title)) },
        text = { Text(stringResource(R.string.st_forget_text)) },
        confirmButton = { TextButton({ store.forget(); SyncWatch.forgetConfirmations(); forgetting = false; monitor.recheck() }) { Text(stringResource(R.string.st_forget)) } },
        dismissButton = { TextButton({ forgetting = false }) { Text(stringResource(android.R.string.cancel)) } },
    )
}

/** La stessa frase della schermata principale e, se arriva musica, l'avviso che la libreria non è completa. */
@Composable
private fun Summary(o: Overview) {
    val context = LocalContext.current
    val head = remember(o) { Headline.of(o) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Line(head.kind.icon, head.kind.color, stringResource(R.string.hd_prefix, head.title(context)), MaterialTheme.typography.titleMedium)
        head.detail(context)?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        if (head.songs > 0) Text(stringResource(R.string.st_library_incomplete), style = MaterialTheme.typography.bodyMedium)
        o.at?.let { Small(stringResource(R.string.sy_checked_at, whenText(context, it))) }
    }
}

@Composable
internal fun Line(icon: Int, color: Int, text: String, style: TextStyle) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    Icon(painterResource(icon), null, tint = colorResource(color), modifier = Modifier.size(22.dp))
    Text(text, style = style, modifier = Modifier.weight(1f))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FolderCard(s: FolderSync, hasKey: Boolean, at: Long?, ortixHere: Boolean, share: Boolean = true) {
    val context = LocalContext.current
    val f = s.folder
    val v = s.view
    var more by remember { mutableStateOf(false) }
    Section(shown(f.path)) {
        val kind = when {
            s.errors.isNotEmpty() -> HeadKind.PROBLEM
            v.trouble != null -> HeadKind.KEY
            s.paused -> HeadKind.PAUSED
            else -> when (v.state) {
                StState.NONE -> HeadKind.NONE
                StState.LINKED -> if (s.conflicts > 0) HeadKind.CONFLICT else HeadKind.UNVERIFIED
                StState.SYNCING -> HeadKind.SYNCING
                StState.UPDATED -> if (s.conflicts > 0) HeadKind.CONFLICT else HeadKind.UPDATED
                StState.OFF -> HeadKind.OFF
            }
        }
        val title = when {
            v.state == StState.LINKED && !v.confirmed -> stringResource(R.string.hd_unverified)
            s.paused -> stringResource(R.string.hd_paused)
            else -> v.title(context)
        }
        Line(kind.icon, kind.color, title, MaterialTheme.typography.titleMedium)

        if (s.incoming.isNotEmpty()) {
            Text(pluralStringResource(R.plurals.hd_songs_left, s.incoming.size, s.incoming.size, Formatter.formatShortFileSize(context, s.incomingBytes)))
            Column {
                for ((name, _) in s.incoming.take(if (more) 200 else 3)) Small("• " + name.substringAfterLast('/'))
                if (s.incoming.size > 3) TextButton({ more = !more }) { Text(if (more) stringResource(R.string.st_show_less) else stringResource(R.string.sy_and_more, s.incoming.size - 3)) }
            }
        }
        if (s.conflicts > 0) Text(pluralStringResource(R.plurals.hd_conflicts, s.conflicts, s.conflicts) + ". " + stringResource(R.string.st_conflicts_help))
        for ((path, error) in s.errors.entries.take(3)) Text(stringResource(R.string.st_file_error, path.substringAfterLast('/'), error))

        if (s.peers.isNotEmpty()) Column {
            Text(stringResource(R.string.st_shared_with), style = MaterialTheme.typography.titleSmall)
            for (p in s.peers) Text(stringResource(R.string.st_peer, p.name, when {
                p.connected -> stringResource(R.string.st_peer_on)
                p.lastSeen != null -> stringResource(R.string.st_peer_seen, whenText(context, p.lastSeen))
                else -> stringResource(R.string.st_never_connected)
            }), style = MaterialTheme.typography.bodyMedium)
        }
        v.details.forEach { Text(it.text(context), style = MaterialTheme.typography.bodyMedium) }
        v.warning?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium) }
        s.last?.let { (name, time) -> Small(stringResource(R.string.st_last_update, whenText(context, time), name.substringAfterLast('/'))) }
        if (f.files.isNotEmpty()) Small(stringResource(R.string.st_files, f.files.size))
        if (v.state == StState.UPDATED) Small(stringResource(R.string.st_confirm_limit))
        if (v.marker && !v.confirmed) {
            Small(stringResource(R.string.st_marker_here, f.signals.marker?.folderId?.let { " ($it)" }.orEmpty()))
            if (!hasKey) Small(stringResource(R.string.st_needs_key))
        }
        if (f.signals.versions) Small(stringResource(R.string.st_versions))
        if (f.signals.incoming > 0 && s.incoming.isEmpty()) Small(stringResource(R.string.st_incoming, f.signals.incoming))
        if (v.state == StState.OFF) Small(stringResource(R.string.st_help_off))
        if (v.state == StState.NONE) {
            // Se ha risposto con la chiave c'è di sicuro, anche quando Android non trova l'app.
            if (ortixHere) Small(stringResource(R.string.st_help_ortix))
            else if (syncthingApp(context) != null) Small(stringResource(R.string.st_help_link))
            else if (!v.confirmed) Small(stringResource(R.string.st_help_install))
            if (!hasKey) Small(stringResource(R.string.st_help_above))
        }
        at?.let { Small(stringResource(R.string.sy_checked_at, whenText(context, it))) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton({
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("", f.path))
                context.showToast(context.getString(R.string.st_path_copied, f.path))
            }) { Text(stringResource(R.string.st_copy_path)) }
            if (ortixHere && share) ShareFolder(f.path)
            if (ortixHere) TextButton({ ortixApp(context)?.let(context::startActivity) }) { Text(stringResource(R.string.ox_open)) }
            syncthingApp(context)?.let { app -> TextButton({ context.startActivity(app) }) { Text(stringResource(R.string.st_open_app)) } }
        }
    }
}

/** Da dove viene la musica: la cartella predefinita, quelle aggiunte, e il modo per aggiungerne. */
@Composable
private fun CatalogueSection(o: Overview, onChange: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dao = koinInject<InclExclDao>()
    val library = koinActivityViewModel<LibraryViewModel>()
    val catalogue = remember { Catalogue(context, dao) }
    var added by remember { mutableStateOf(catalogue.added) }
    var busy by remember { mutableStateOf(false) }
    fun changed() {
        added = catalogue.added
        onChange()
        ReloadType.entries.forEach { library.forceReload(it) }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val path = uri?.let { u -> Catalogue.path(u) ?: run { context.showToast(context.getString(R.string.ct_elsewhere)); null } }
        if (path != null) {
            busy = true
            scope.launch {
                val hiddenBy = withContext(Dispatchers.IO) { catalogue.add(path) }
                busy = false
                changed()
                context.showToast(if (hiddenBy != null) context.getString(R.string.ct_hidden_by, shown(hiddenBy)) else context.getString(R.string.ct_added, shown(path)))
            }
        }
    }
    val songs = remember(o) { o.folders.orEmpty().flatMap { f -> f.folder.files.map { "${f.folder.path}/${it.path}" } } }
    Section(stringResource(R.string.ct_title)) {
        Text(stringResource(R.string.ct_help))
        for (path in (listOf(catalogue.default) + added).distinct()) {
            val n = remember(songs, path) { songs.count { it.startsWith("$path/") } }
            Column {
                Text(if (path == catalogue.default) stringResource(R.string.ct_default, shown(path)) else shown(path), style = MaterialTheme.typography.titleSmall)
                Small(when {
                    o.folders == null -> stringResource(R.string.st_checking)
                    n > 0 -> stringResource(R.string.st_files, n)
                    path == catalogue.default -> stringResource(R.string.ct_default_empty)
                    else -> stringResource(R.string.ct_empty)
                })
                if (path != catalogue.default) TextButton({ scope.launch { withContext(Dispatchers.IO) { catalogue.remove(path) }; changed() } }, enabled = !busy) { Text(stringResource(R.string.ct_remove)) }
            }
        }
        OutlinedButton({ pick.launch(null) }, enabled = !busy) { Text(stringResource(if (busy) R.string.ct_reading else R.string.ct_add)) }
        Small(stringResource(R.string.ct_share))
    }
}

/** L'interruttore delle icone e il loro significato. */
@Composable
private fun Legend(on: Boolean, onChange: (Boolean) -> Unit) = Section(stringResource(R.string.sy_icons)) {
    Row(
        Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.sy_icons_show), Modifier.weight(1f))
        Switch(on, null)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (state in SongState.entries.reversed()) Line(state.icon, state.color, stringResource(state.label), MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun KeyDialog(store: SyncthingKey, onDone: (Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Non «saveable»: la chiave non deve finire nello stato salvato da Android.
    var key by remember { mutableStateOf("") }
    var port by remember { mutableStateOf(StClient.PORT.toString()) }
    var message by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    var export by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val k = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openInputStream(uri)?.use(Syncthing::keyFromExport) }.getOrNull() }
            if (k == null) message = R.string.st_export_no_key else { key = k; message = null }
        }
    }
    if (export) {
        AlertDialog(
            onDismissRequest = { export = false },
            title = { Text(stringResource(R.string.st_export_title)) },
            text = { Text(stringResource(R.string.st_export_text)) },
            confirmButton = { TextButton({ export = false; pick.launch(arrayOf("*/*")) }) { Text(stringResource(R.string.continue_)) } },
            dismissButton = { TextButton({ export = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
        return
    }
    fun link() {
        val k = Syncthing.cleanKey(key) ?: run { message = R.string.st_not_a_key; return }
        val p = port.toIntOrNull()?.takeIf { it in 1..65535 } ?: run { message = R.string.st_unreachable; return }
        busy = true
        scope.launch {
            val error = withContext(Dispatchers.IO) {
                val link = try { StClient.link(p, k) } catch (_: WrongKey) { return@withContext R.string.st_key_refused } catch (_: IOException) { return@withContext R.string.st_unreachable }
                runCatching { store.save(link) }.fold({ null }, { R.string.st_cannot_encrypt })
            }
            busy = false
            message = error
            if (error == null) { context.showToast(R.string.st_key_saved); onDone(true) }
        }
    }
    AlertDialog(
        onDismissRequest = { onDone(false) },
        modifier = Modifier.imePadding(),
        properties = DialogProperties(decorFitsSystemWindows = false),
        title = { Text(stringResource(R.string.st_key_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.st_key_help))
                OutlinedTextField(
                    key, { key = it; message = null },
                    label = { Text(stringResource(R.string.st_key_hint)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions { if (!busy) link() },
                    isError = message != null,
                    supportingText = message?.let { m -> { Text(stringResource(m)) } },
                )
                TextButton({
                    val clip = context.getSystemService(ClipboardManager::class.java)
                    clip.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.let { key = it.toString(); message = null }
                }) { Text(stringResource(R.string.st_paste)) }
                TextButton({ export = true }) { Text(stringResource(R.string.st_from_export)) }
                OutlinedTextField(
                    port, { port = it.filter(Char::isDigit).take(5) },
                    label = { Text(stringResource(R.string.st_port)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                Small(stringResource(R.string.st_key_privacy))
            }
        },
        confirmButton = { TextButton(::link, enabled = !busy) { Text(stringResource(R.string.st_link)) } },
        dismissButton = { TextButton({ onDone(false) }) { Text(stringResource(android.R.string.cancel)) } },
    )
}
