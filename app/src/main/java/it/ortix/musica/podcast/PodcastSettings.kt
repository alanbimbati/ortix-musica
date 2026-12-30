// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica.podcast

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.mardous.booming.App
import com.mardous.booming.R
import com.mardous.booming.extensions.showToast
import com.mardous.booming.ui.component.compose.CollapsibleAppBarScaffold
import de.danoeh.antennapod.storage.preferences.UserPreferences
import it.ortix.centro.CentroOrtix
import it.ortix.musica.ui.Section
import it.ortix.musica.ui.Small
import it.ortix.musica.ui.ortixApp
import it.ortix.musica.ui.shown
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private class Question(val title: Int, val text: String, val yes: () -> Unit)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PodcastSettings(margin: Int, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val revision by Podcasts.revision.collectAsState()
    var question by remember { mutableStateOf<Question?>(null) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    BackHandler(onBack = onBack)

    /** Un'operazione alla volta, con il suo messaggio; gli errori non riportano indirizzi. */
    fun run(failure: Int = R.string.pc_failed, block: suspend () -> String?) {
        if (busy) return
        busy = true
        scope.launch {
            val message = withContext(Dispatchers.IO) {
                try {
                    block()
                } catch (e: Sync.NoFolder) {
                    context.getString(R.string.pc_no_folder)
                } catch (e: Migration.TooNew) {
                    context.getString(R.string.pc_migration_new)
                } catch (e: Migration.NotAntennaPod) {
                    context.getString(R.string.pc_migration_bad)
                } catch (e: State.TooNew) {
                    context.getString(R.string.pc_file_newer)
                } catch (e: Exception) {
                    context.getString(failure)
                }
            }
            busy = false
            Podcasts.changed()
            message?.let { context.showToast(it) }
        }
    }

    fun stream(uri: Uri) = context.contentResolver.openInputStream(uri) ?: error("file")

    val importOpml = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) run {
            val result = stream(uri).reader().use { Feeds.importOpml(it) }
            Sync.ifEnabled()
            context.getString(R.string.pc_opml_done, result.added, result.found)
        }
    }
    val exportOpml = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/x-opml")) { uri ->
        if (uri != null) run {
            context.contentResolver.openOutputStream(uri, "wt")!!.writer().use { Feeds.exportOpml(it) }
            context.getString(R.string.pc_done)
        }
    }
    val importAntennaPod = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) run(R.string.pc_migration_bad) {
            val (file, count) = stream(uri).use(Migration::check)
            withContext(Dispatchers.Main) {
                question = Question(R.string.pc_migration, context.getString(R.string.pc_migration_confirm, count)) {
                    PodcastPlayer.stop()
                    Downloads.cancelAll(context)
                    Migration.replace(file)
                    // Il database aperto non vale più: si riparte.
                    (context as? Activity)?.let(App::restart)
                }
            }
            null
        }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) run {
            val text = stream(uri).use { it.readBytes().decodeToString() }
            val count = Sync.restore(text)
            Sync.ifEnabled()
            context.getString(R.string.pc_restored, count)
        }
    }
    val pickTree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            Podcasts.tree = uri
            Podcasts.changed()
        }
    }

    var waitingOrtix by rememberSaveable { mutableStateOf(false) }

    /** La cartella che Ortix assegna a quest'app. Se manca la si chiede, e al ritorno si usa senza un altro tocco. */
    fun useOrtix(ask: Boolean) {
        scope.launch {
            val centro = CentroOrtix(context)
            val access = withContext(Dispatchers.IO) {
                centro.stato().takeIf { it.disponibile && it.assegnata }?.let(centro::accesso)
            }
            val activity = context as? Activity
            when {
                access?.cartella != null -> Podcasts.directory = access.cartella!!.path
                access?.uri != null -> Podcasts.tree = access.uri
                !ask -> return@launch
                activity != null && centro.richiediCartella(activity) -> { waitingOrtix = true; return@launch }
                else -> {
                    // Certi telefoni non lasciano che un'app ne svegli un'altra: se Ortix c'è ma tace, lo si apre.
                    val app = ortixApp(context)
                    context.showToast(if (app == null) R.string.pc_no_ortix else R.string.pc_ortix_silent)
                    app?.let { runCatching { context.startActivity(it) } }
                }
            }
            waitingOrtix = false
            Podcasts.changed()
        }
    }
    LifecycleResumeEffect(Unit) {
        if (waitingOrtix) { waitingOrtix = false; useOrtix(ask = false) }
        onPauseOrDispose { }
    }

    CollapsibleAppBarScaffold(title = stringResource(R.string.pc_settings_title), onBackClick = onBack, miniPlayerMargin = margin) { padding ->
        // Le voci leggono impostazioni che Compose non osserva: a ogni revisione si ridisegnano, senza perdere il posto.
        key(revision) {
        val folder = podcastFolderName()
        LazyColumn(Modifier.fillMaxSize().padding(padding), list, PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                Section(stringResource(R.string.pc_network)) {
                    Toggle(R.string.pc_network_switch, Podcasts.network) { Podcasts.network = it; Podcasts.changed() }
                    Small(stringResource(R.string.pc_network_text))
                    if (Podcasts.network) {
                        Toggle(R.string.pc_auto_refresh, Podcasts.autoRefresh) { Podcasts.autoRefresh = it; Podcasts.changed() }
                        Toggle(R.string.pc_download_metered, Podcasts.downloadMetered) { Podcasts.downloadMetered = it; Podcasts.changed() }
                        Small(stringResource(R.string.pc_download_metered_help))
                    }
                }
            }
            item {
                Section(stringResource(R.string.pc_playback)) {
                    Choice(R.string.pc_speed, listOf(1f, 1.25f, 1.5f, 1.75f, 2f), UserPreferences.getPlaybackSpeed(), { "$it×" }) {
                        Store.setGlobal("speed", it.toString()); Podcasts.changed()
                    }
                }
            }
            item {
                Section(stringResource(R.string.pc_folder)) {
                    Text(folder?.let { "$it/${SyncFolder.ROOT}" } ?: stringResource(R.string.pc_no_folder))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ useOrtix(ask = true) }) { Text(stringResource(R.string.pc_use_ortix)) }
                        OutlinedButton({ pickTree.launch(null) }) { Text(stringResource(R.string.pc_choose_folder)) }
                    }
                    Toggle(R.string.pc_sync_switch, Podcasts.sync, enabled = folder != null) { on ->
                        if (!on) {
                            Podcasts.sync = false; Podcasts.changed()
                        } else question = Question(R.string.pc_sync_switch, context.getString(R.string.pc_private_warning)) {
                            Podcasts.sync = true
                            run { message(context, Sync.now()) }
                        }
                    }
                    if (Podcasts.sync) {
                        if (Podcasts.lastSync > 0) Small(stringResource(R.string.pc_last_sync, DateUtils.getRelativeTimeSpanString(Podcasts.lastSync)))
                        Button({ run { message(context, Sync.now()) } }, enabled = !busy) { Text(stringResource(R.string.pc_sync_now)) }
                    }
                    Small(stringResource(R.string.pc_backup_help))
                    if (Podcasts.lastBackup > 0) Small(stringResource(R.string.pc_last_backup, DateUtils.getRelativeTimeSpanString(Podcasts.lastBackup)))
                }
            }
            if (folder != null) item { PodcastFolderState(revision) }
            item {
                Section(stringResource(R.string.pc_import)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ importOpml.launch(arrayOf("*/*")) }, enabled = !busy) { Text(stringResource(R.string.pc_opml_import)) }
                        OutlinedButton({ importAntennaPod.launch(arrayOf("*/*")) }, enabled = !busy) { Text(stringResource(R.string.pc_migration)) }
                    }
                    Small(stringResource(R.string.pc_migration_help))
                }
            }
            // Principale: si usa spesso, o serve al primo avvio. Qui il resto.
            item {
                TextButton({ advanced = !advanced }) { Text(stringResource(if (advanced) R.string.pc_advanced_hide else R.string.advanced_title)) }
            }
            if (advanced) item {
                Section(stringResource(R.string.advanced_title)) {
                    Choice(R.string.pc_rewind, listOf(5, 10, 15, 30), UserPreferences.getRewindSecs(), { "$it s" }) {
                        Store.setGlobal("rewind", it.toString()); Podcasts.changed()
                    }
                    Choice(R.string.pc_forward, listOf(15, 30, 45, 60), UserPreferences.getFastForwardSecs(), { "$it s" }) {
                        Store.setGlobal("forward", it.toString()); Podcasts.changed()
                    }
                    Toggle(R.string.pc_auto_delete_played, UserPreferences.isAutoDelete()) {
                        Store.setGlobal("autoDelete", it.toString()); Podcasts.changed()
                    }
                    if (Podcasts.sync) {
                        Toggle(R.string.pc_sync_audio, Podcasts.syncAudio) { Podcasts.syncAudio = it; Podcasts.changed() }
                        Small(stringResource(R.string.pc_sync_audio_help))
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton({ run { context.getString(R.string.pc_backup_done, Sync.backup()) } }, enabled = folder != null && !busy) {
                            Text(stringResource(R.string.pc_backup_now))
                        }
                        OutlinedButton({ restore.launch(arrayOf("*/*")) }, enabled = !busy) { Text(stringResource(R.string.pc_restore)) }
                        OutlinedButton({
                            question = Question(R.string.pc_opml_export, context.getString(R.string.pc_private_warning)) {
                                exportOpml.launch("ortix-musica-podcast.opml")
                            }
                        }, enabled = !busy) { Text(stringResource(R.string.pc_opml_export)) }
                    }
                }
            }
            item { Small(stringResource(R.string.pc_credit)) }
        }
        }
    }

    question?.let { q ->
        AlertDialog(
            onDismissRequest = { question = null },
            title = { Text(stringResource(q.title)) },
            text = { Text(q.text) },
            confirmButton = { TextButton({ question = null; q.yes() }) { Text(stringResource(android.R.string.ok)) } },
            dismissButton = { TextButton({ question = null }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

private fun message(context: Context, result: Sync.Result): String = when {
    result.newer > 0 -> context.getString(R.string.pc_file_newer)
    result.unreadable > 0 -> context.getString(R.string.pc_unreadable, result.unreadable)
    else -> context.getString(R.string.pc_done)
}

@Composable
private fun Toggle(label: Int, on: Boolean, enabled: Boolean = true, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f).padding(end = 12.dp))
        Switch(on, change, enabled = enabled)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Choice(label: Int, values: List<T>, selected: T, text: (T) -> String, choose: (T) -> Unit) {
    Text(stringResource(label))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        values.forEach { FilterChip(it == selected, { choose(it) }, { Text(text(it)) }) }
    }
}
