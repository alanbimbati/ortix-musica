// Ortix Musica, GPL-3.0-or-later. Storico degli ascolti: recenti, classifiche, cartella condivisa, importazione.
package it.ortix.musica.ui

import android.content.Context
import android.net.Uri
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mardous.booming.R
import com.mardous.booming.extensions.showToast
import com.mardous.booming.ui.component.compose.CollapsibleAppBarScaffold
import it.ortix.centro.CentroOrtix
import it.ortix.musica.ascolti.Ascolti
import it.ortix.musica.ascolti.ImportPreview
import it.ortix.musica.ascolti.Importer
import it.ortix.musica.ascolti.ListenStore
import it.ortix.musica.ascolti.OrtixEvent
import it.ortix.musica.ascolti.OtherAppsSettings
import it.ortix.musica.ascolti.Play
import it.ortix.musica.ascolti.ScrobblerFolder
import it.ortix.musica.ascolti.TreeSyncFolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val MAX_IMPORT = 64 * 1024 * 1024
private const val PAGE = 200

private enum class Tab(val title: Int) { RECENT(R.string.as_recent), CHARTS(R.string.as_charts), OTHERS(R.string.oa_tab), FOLDER(R.string.as_folder), DATA(R.string.as_data) }

private enum class Period(val title: Int, val days: Int) {
    WEEK(R.string.as_week, 7), MONTH(R.string.as_month, 30), YEAR(R.string.as_year, 365), ALL(R.string.as_all, 0)
}

private enum class Kind(val title: Int) { ARTISTS(R.string.as_artists), ALBUMS(R.string.as_albums), TRACKS(R.string.as_tracks) }

private class History(val plays: List<Play>, val loved: Set<String>, val devices: Map<String, String>, val deviceId: String, val deviceName: String)

private class Pending(val preview: ImportPreview, val bad: Int, val files: Int, val skipped: Int)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HistoryScreen(margin: Int, onBack: () -> Unit) {
    val context = LocalContext.current
    val ascolti = remember { Ascolti.get(context) }
    val changes by ascolti.changes.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(Tab.RECENT) }
    var period by rememberSaveable { mutableStateOf(Period.MONTH) }
    var kind by rememberSaveable { mutableStateOf(Kind.TRACKS) }
    var shown by rememberSaveable { mutableIntStateOf(PAGE) }
    var chosen by remember { mutableStateOf<Play?>(null) }

    // Tornando sulla schermata si leggono i file arrivati nel frattempo.
    LifecycleResumeEffect(Unit) { ascolti.sync(); onPauseOrDispose { } }

    val history by produceState<History?>(null, changes) {
        value = withContext(Dispatchers.IO) {
            val store = ascolti.store
            val id = store.deviceId()
            History(store.plays(), store.loved(), store.devices(), id, store.deviceName())
        }
    }

    CollapsibleAppBarScaffold(title = stringResource(R.string.as_title), onBackClick = onBack, miniPlayerMargin = margin) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (t in Tab.entries) FilterChip(tab == t, { tab = t }, { Text(stringResource(t.title)) })
                }
            }
            item { ScrobblerWarning() }
            val h = history ?: return@LazyColumn
            when (tab) {
                Tab.RECENT -> recent(context, h, shown, { shown += PAGE }) { chosen = it }
                Tab.CHARTS -> charts(h, period, { period = it }, kind, { kind = it })
                Tab.OTHERS -> item { OtherAppsSection() }
                Tab.FOLDER -> item { FolderSection(ascolti, h, changes) }
                Tab.DATA -> item { DataSection(ascolti, h) }
            }
        }
    }

    chosen?.let { play -> history?.let { h -> PlayDialog(ascolti, play, OrtixEvent.key(play.artist, play.track) in h.loved) { chosen = null } } }
}

private fun LazyListScope.recent(context: Context, h: History, shown: Int, more: () -> Unit, open: (Play) -> Unit) {
    if (h.plays.isEmpty()) {
        item { Text(stringResource(R.string.as_empty)) }
        return
    }
    item { Small(pluralStringResource(R.plurals.as_listens, h.plays.size, h.plays.size)) }
    items(h.plays.take(shown), key = { it.id }) { p ->
        Column(Modifier.fillMaxWidth().clickable { open(p) }.padding(vertical = 4.dp)) {
            val loved = if (OrtixEvent.key(p.artist, p.track) in h.loved) "♥ " else ""
            Text(loved + p.track, style = MaterialTheme.typography.titleSmall)
            Text(listOfNotNull(p.artist, p.album).joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
            val date = DateUtils.formatDateTime(context, p.ts, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL)
            val from = if (p.dev == h.deviceId) null else h.devices[p.dev] ?: stringResource(R.string.as_imported)
            val app = p.app?.takeIf { it != ListenStore.APP }?.let { remember(it) { OtherAppsSettings.label(context, it) } }
            Small(listOfNotNull(date, app, from).joinToString(" · "))
        }
    }
    if (h.plays.size > shown) item { TextButton(more) { Text(stringResource(R.string.as_more)) } }
}

private class Row3(val title: String, val detail: String?, val plays: Int)

private fun top(plays: List<Play>, kind: Kind): List<Row3> = plays
    .filter { kind != Kind.ALBUMS || it.album != null }
    .groupBy {
        when (kind) {
            Kind.ARTISTS -> OrtixEvent.normalize(it.artist)
            Kind.ALBUMS -> OrtixEvent.key(it.albumArtist ?: it.artist, it.album!!)
            Kind.TRACKS -> OrtixEvent.key(it.artist, it.track)
        }
    }
    // L'elenco parte dal più recente: vale la grafia dell'ultimo ascolto, anche a parità di numero.
    .values.map { group ->
        val p = group.first()
        when (kind) {
            Kind.ARTISTS -> Row3(p.artist, null, group.size)
            Kind.ALBUMS -> Row3(p.album!!, p.albumArtist ?: p.artist, group.size)
            Kind.TRACKS -> Row3(p.track, p.artist, group.size)
        }
    }
    .sortedByDescending { it.plays }.take(50)

@OptIn(ExperimentalLayoutApi::class)
private fun LazyListScope.charts(h: History, period: Period, onPeriod: (Period) -> Unit, kind: Kind, onKind: (Kind) -> Unit) {
    item {
        Column {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (p in Period.entries) FilterChip(period == p, { onPeriod(p) }, { Text(stringResource(p.title)) })
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (k in Kind.entries) FilterChip(kind == k, { onKind(k) }, { Text(stringResource(k.title)) })
            }
        }
    }
    item {
        val plays = remember(h, period) {
            val from = if (period.days == 0) Long.MIN_VALUE else System.currentTimeMillis() - period.days * DateUtils.DAY_IN_MILLIS
            h.plays.filter { it.ts >= from }
        }
        val rows = remember(plays, kind) { top(plays, kind) }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Small(pluralStringResource(R.plurals.as_listens, plays.size, plays.size))
            rows.forEachIndexed { i, r ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("${i + 1}", style = MaterialTheme.typography.titleSmall)
                    Column(Modifier.weight(1f)) {
                        Text(r.title, style = MaterialTheme.typography.titleSmall)
                        r.detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    }
                    Text("${r.plays}", style = MaterialTheme.typography.titleSmall)
                }
            }
        }
    }
}

@Composable
private fun PlayDialog(ascolti: Ascolti, play: Play, loved: Boolean, close: () -> Unit) {
    var editing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var artist by remember { mutableStateOf(play.artist) }
    var track by remember { mutableStateOf(play.track) }
    var album by remember { mutableStateOf(play.album.orEmpty()) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (deleting) stringResource(R.string.as_delete_title) else play.track) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    deleting -> Text(stringResource(R.string.as_delete_text))
                    editing -> {
                        OutlinedTextField(artist, { artist = it }, label = { Text(stringResource(R.string.as_artist)) })
                        OutlinedTextField(track, { track = it }, label = { Text(stringResource(R.string.as_track)) })
                        OutlinedTextField(album, { album = it }, label = { Text(stringResource(R.string.as_album)) })
                        Small(stringResource(R.string.as_edit_help))
                    }
                    else -> {
                        Text(listOfNotNull(play.artist, play.album).joinToString(" · "))
                        TextButton({ ascolti.edit { setLoved(play.artist, play.track, !loved) }; close() }) { Text(stringResource(if (loved) R.string.as_unlove else R.string.as_love)) }
                        TextButton({ editing = true }) { Text(stringResource(R.string.as_edit)) }
                        TextButton({ deleting = true }) { Text(stringResource(R.string.as_delete)) }
                    }
                }
            }
        },
        confirmButton = {
            if (deleting) TextButton({ ascolti.edit { delete(play) }; close() }) { Text(stringResource(R.string.remove)) }
            if (editing) TextButton({ ascolti.edit { edit(play, artist, track, album) }; close() }, enabled = artist.isNotBlank() && track.isNotBlank()) { Text(stringResource(android.R.string.ok)) }
        },
        dismissButton = { TextButton(close) { Text(stringResource(android.R.string.cancel)) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FolderSection(ascolti: Ascolti, h: History, changes: Int) {
    val context = LocalContext.current
    val answer = rememberOrtixAnswer()
    val ortix = answer?.view
    val folder = remember(changes) { ascolti.folder }
    val state = remember(changes) { ascolti.state }
    var name by remember(h.deviceName) { mutableStateOf(h.deviceName) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) runCatching { ascolti.useChosen(uri) }.onFailure { context.showToast(context.getString(R.string.as_folder_refused)) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(R.string.as_folder_help))
        Text(
            when (folder) {
                Ascolti.Folder.NONE -> stringResource(R.string.as_folder_none)
                Ascolti.Folder.ORTIX -> stringResource(R.string.as_folder_ortix, Ascolti.SUBFOLDER)
                Ascolti.Folder.CHOSEN -> stringResource(R.string.as_folder_chosen, ascolti.chosenName.orEmpty())
            },
            style = MaterialTheme.typography.titleMedium,
        )
        if (folder != Ascolti.Folder.NONE && state.at > 0) {
            val error = state.error
            if (error != null) Text(stringResource(R.string.as_folder_error, error), color = MaterialTheme.colorScheme.error)
            // Scritto nella cartella non vuol dire arrivato altrove: quello lo dice solo Ortix.
            else Small(stringResource(R.string.as_folder_written, whenText(context, state.at)))
            if (state.pending > 0) Small(pluralStringResource(R.plurals.as_pending, state.pending, state.pending))
            if (state.badLines > 0) Small(stringResource(R.string.as_bad_lines, state.badLines))
            if (folder == Ascolti.Folder.CHOSEN) Small(stringResource(R.string.as_folder_no_state))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (ortix?.state?.assegnata == true && folder != Ascolti.Folder.ORTIX) Button({ ascolti.useOrtix() }) { Text(stringResource(R.string.as_use_ortix)) }
            if (ortix != null && !ortix.state.assegnata) {
                Button({
                    val activity = generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<android.app.Activity>().firstOrNull()
                    if (activity == null || !CentroOrtix(context).richiediCartella(activity)) context.showToast(context.getString(R.string.ox_open_failed))
                }) { Text(stringResource(R.string.as_ask_ortix)) }
            }
            OutlinedButton({ pick.launch(null) }) { Text(stringResource(R.string.as_choose)) }
            if (folder != Ascolti.Folder.NONE) {
                OutlinedButton({ ascolti.sync() }) { Text(stringResource(R.string.as_sync_now)) }
                TextButton({ ascolti.useNone() }) { Text(stringResource(R.string.as_stop)) }
            }
        }
        if (!rememberOrtixInstalled()) {
            Small(stringResource(R.string.as_no_ortix))
            GetOrtix()
        }
        if (ortix == null && answer?.link == OrtixLink.SILENT) OrtixNotice(answer?.link)
        if (folder == Ascolti.Folder.ORTIX && ortix != null) {
            Section(stringResource(R.string.ox_sync)) {
                Small(stringResource(R.string.as_ortix_whole_folder))
                Text(stringResource(ortix.look().third), style = MaterialTheme.typography.titleMedium)
                OrtixActions(ortix)
            }
        }
        OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.as_device_name)) }, singleLine = true)
        if (name.isNotBlank() && name.trim() != h.deviceName) TextButton({ ascolti.edit { setDeviceName(name) } }) { Text(stringResource(R.string.as_save_name)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DataSection(ascolti: Ascolti, h: History) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<Pending?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun read(load: () -> List<() -> ByteArray?>) {
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val events = mutableListOf<OrtixEvent>()
                    var bad = 0
                    var files = 0
                    var skipped = 0
                    for (open in load()) {
                        val bytes = open()
                        if (bytes == null) { skipped++; continue }
                        val result = Importer.read(bytes)
                        events += result.events
                        bad += result.bad
                        files++
                    }
                    Pending(ascolti.store.preview(events), bad, files, skipped)
                }.getOrNull()
            }
            busy = false
            if (result == null) context.showToast(context.getString(R.string.as_import_failed)) else pending = result
        }
    }

    var saved by remember { mutableStateOf(ScrobblerFolder.saved(context)) }
    fun readScrobbler(uri: Uri) = read {
        val folder = ScrobblerFolder.find(context, uri)
        folder.list().filter(ScrobblerFolder::useful).map { file -> { if (file.size > MAX_IMPORT) null else folder.read(file.name) } }
    }
    val pickScrobbler = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) { ScrobblerFolder.save(context, uri); saved = uri; readScrobbler(uri) }
    }
    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) read { uris.map { uri -> { readLimited(context, uri) } } }
    }
    // Della cartella si leggono solo i file: il permesso dura quanto la schermata e niente viene scritto.
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) read {
            val folder = TreeSyncFolder(context.contentResolver, uri)
            folder.list().filter { it.name.endsWith(".jsonl", true) || it.name.endsWith(".csv", true) }
                .map { file -> { if (file.size > MAX_IMPORT) null else folder.read(file.name) } }
        }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(ascolti.store.export()) } }.isSuccess
            }
            context.showToast(context.getString(if (ok) R.string.as_exported else R.string.as_export_failed))
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Section(stringResource(R.string.sc_title)) {
            Text(stringResource(R.string.sc_steps))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                saved?.let { uri -> Button({ readScrobbler(uri) }, enabled = !busy) { Text(stringResource(R.string.sc_again)) } }
                OutlinedButton({ pickScrobbler.launch(ScrobblerFolder.START) }, enabled = !busy) { Text(stringResource(R.string.sc_choose)) }
            }
            Small(stringResource(R.string.sc_repeat))
        }
        Text(stringResource(R.string.as_import_help))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ pickFiles.launch(arrayOf("*/*")) }, enabled = !busy) { Text(stringResource(R.string.as_import_files)) }
            OutlinedButton({ pickFolder.launch(null) }, enabled = !busy) { Text(stringResource(R.string.as_import_folder)) }
        }
        if (busy) Small(stringResource(R.string.as_reading))
        Text(stringResource(R.string.as_export_help))
        OutlinedButton({ export.launch("ortix-musica-storico-" + SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date()) + ".jsonl") }, enabled = h.plays.isNotEmpty()) {
            Text(stringResource(R.string.as_export))
        }
        Small(stringResource(R.string.as_limits))
    }

    pending?.let { p ->
        val preview = p.preview
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(stringResource(R.string.as_preview_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.as_preview_files, p.files))
                    Text(stringResource(R.string.as_preview_counts, preview.plays, preview.events.size, preview.alreadyPresent))
                    val from = preview.from
                    val to = preview.to
                    if (from != null && to != null) Text(stringResource(R.string.as_preview_range, day(context, from), day(context, to)))
                    if (preview.events.isEmpty()) Text(stringResource(if (p.files == 0) R.string.sc_nothing_here else R.string.sc_nothing_new))
                    if (p.bad > 0) Text(stringResource(R.string.as_preview_bad, p.bad))
                    if (p.skipped > 0) Text(stringResource(R.string.as_preview_skipped, p.skipped))
                    Small(stringResource(R.string.as_preview_original))
                }
            },
            confirmButton = {
                if (preview.events.isNotEmpty()) TextButton({
                    ascolti.edit { import(preview.events) }
                    context.showToast(context.getString(R.string.as_imported_done))
                    pending = null
                }) { Text(stringResource(R.string.as_import_confirm)) }
            },
            dismissButton = { TextButton({ pending = null }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

private fun day(context: Context, ts: Long) = DateUtils.formatDateTime(context, ts, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR)

/** Null se il file è troppo grande. */
private fun readLimited(context: Context, uri: Uri): ByteArray? = context.contentResolver.openInputStream(uri)!!.use { input ->
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val n = input.read(buffer)
        if (n < 0) break
        out.write(buffer, 0, n)
        if (out.size() > MAX_IMPORT) return null
    }
    out.toByteArray()
}
