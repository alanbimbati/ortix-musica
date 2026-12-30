// Ortix Musica, GPL-3.0-or-later. Ascolti delle altre app: accenderli, dare l'accesso, scegliere le app. E l'avviso per lo Scrobbler.
package it.ortix.musica.ui

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.preference.PreferenceManager
import com.mardous.booming.R
import com.mardous.booming.extensions.showToast
import com.mardous.booming.util.ENABLE_HISTORY
import it.ortix.musica.ascolti.OtherApps
import it.ortix.musica.ascolti.OtherAppsSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private fun open(context: Context, vararg intents: Intent) {
    if (intents.none { runCatching { context.startActivity(it) }.isSuccess }) context.showToast(context.getString(R.string.oa_no_screen))
}

private fun openAccess(context: Context, own: Boolean) =
    open(context, OtherAppsSettings.access(context, own), OtherAppsSettings.access(context, false))

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OtherAppsSection() {
    val context = LocalContext.current
    val settings = remember { OtherAppsSettings(context) }
    var changes by remember { mutableIntStateOf(0) }
    var visible by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    val connected by OtherApps.connected.collectAsStateWithLifecycle()
    // Tornando dalle impostazioni di Android l'accesso può essere cambiato.
    LifecycleResumeEffect(Unit) { visible = true; changes++; onPauseOrDispose { visible = false } }
    // Un'app che comincia a suonare adesso compare nell'elenco senza uscire da qui.
    LaunchedEffect(visible) { while (visible) { delay(3_000); OtherApps.refresh(); changes++ } }

    val enabled = remember(changes) { settings.enabled }
    val allowed = remember(changes) { settings.allowed }
    val history = remember(changes) { PreferenceManager.getDefaultSharedPreferences(context).getBoolean(ENABLE_HISTORY, true) }
    val apps by produceState<List<OtherAppsSettings.App>>(emptyList(), changes) { value = withContext(Dispatchers.IO) { settings.apps() } }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Choice(stringResource(R.string.oa_switch), enabled) { on ->
            if (on) asking = true else { settings.enable(false); changes++ }
        }
        Small(stringResource(R.string.oa_help))
        if (!enabled) return@Column
        if (!history) Text(stringResource(R.string.oa_history_off), color = MaterialTheme.colorScheme.error)
        if (!allowed) {
            Text(stringResource(R.string.oa_not_allowed), style = MaterialTheme.typography.titleMedium)
            Button({ openAccess(context, true) }) { Text(stringResource(R.string.oa_allow)) }
            if (Build.VERSION.SDK_INT >= 33) {
                Small(stringResource(R.string.oa_restricted))
                TextButton({
                    open(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()))
                }) { Text(stringResource(R.string.oa_app_info)) }
            }
        } else if (connected) Text(stringResource(R.string.oa_listening), style = MaterialTheme.typography.titleMedium)
        else {
            Text(stringResource(R.string.oa_not_started), style = MaterialTheme.typography.titleMedium)
            Small(stringResource(R.string.oa_not_started_help))
        }
        val everything = remember(changes) { settings.everything }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!everything, { settings.all(false); changes++ }, { Text(stringResource(R.string.oa_only_chosen)) })
            FilterChip(everything, { settings.all(true); changes++ }, { Text(stringResource(R.string.oa_all_but)) })
        }
        val marked = remember(changes) { if (everything) settings.excluded else settings.chosen }
        Text(stringResource(if (everything) R.string.oa_list_all else R.string.oa_list_chosen), style = MaterialTheme.typography.titleSmall)
        if (!everything && marked.isEmpty()) Small(stringResource(R.string.oa_none_chosen))
        for (app in apps) Choice(app.name, (app.id in marked) != everything) { settings.include(app.id, it); changes++ }
        Small(stringResource(R.string.oa_missing))
    }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text(stringResource(R.string.oa_ask_title)) },
        text = { Text(stringResource(R.string.oa_ask)) },
        confirmButton = {
            TextButton({
                asking = false
                settings.enable(true)
                changes++
                if (!settings.allowed) openAccess(context, true)
            }) { Text(stringResource(R.string.oa_go_on)) }
        },
        dismissButton = { TextButton({ asking = false }) { Text(stringResource(android.R.string.cancel)) } },
    )
}

@Composable
private fun Choice(text: String, on: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = change), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f).padding(end = 12.dp))
        Switch(on, null)
    }
}

/** Con tutti e due accesi ogni ascolto verrebbe annotato due volte. */
@Composable
fun ScrobblerWarning() {
    val context = LocalContext.current
    var active by remember { mutableStateOf(OtherAppsSettings.scrobblerActive(context)) }
    LifecycleResumeEffect(Unit) { active = OtherAppsSettings.scrobblerActive(context); onPauseOrDispose { } }
    if (!active) return
    Section(stringResource(R.string.sc_active_title)) {
        Text(stringResource(R.string.sc_active))
        Button({ openAccess(context, false) }) { Text(stringResource(R.string.sc_turn_off)) }
    }
}
