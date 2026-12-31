// Ortix Musica, GPL-3.0-or-later. Propone di tenere storico e podcast in Ortix, e di condividere una cartella di musica.
package it.ortix.musica.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.fragment.app.Fragment
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.mardous.booming.R
import com.mardous.booming.extensions.showToast
import it.ortix.centro.CentroOrtix
import it.ortix.musica.podcast.Podcasts
import it.ortix.musica.sync.OrtixFolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
private fun Card(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) = Surface(
    shape = MaterialTheme.shapes.large,
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    modifier = modifier.fillMaxWidth(),
) { Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), content = content) }

/** Il riquadro della pagina iniziale e dello storico: propone la cartella, poi dice com'è andata. Di solito non c'è. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OrtixProposal(modifier: Modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
    val context = LocalContext.current
    val done by OrtixFolder.done.collectAsStateWithLifecycle()
    if (done != null) return Card(modifier) { OrtixDone() }
    var looks by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { looks++; onPauseOrDispose { } }
    val offer by produceState<OrtixFolder.Offer?>(null, looks) { value = withContext(Dispatchers.IO) { OrtixFolder.offer(context) } }
    var asking by remember { mutableStateOf<OrtixFolder.Offer?>(null) }
    offer?.let { o ->
        Card(modifier) {
            Text(stringResource(if (o.other) R.string.od_found_title else R.string.od_title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(if (o.other) R.string.od_found_text else R.string.od_text, shown(o.path)), style = MaterialTheme.typography.bodySmall)
            FlowRow {
                Button({ asking = o }) { Text(stringResource(R.string.od_use)) }
                TextButton({ OrtixFolder.refuse(context, o.path); looks++ }) { Text(stringResource(R.string.ox_not_now)) }
            }
        }
    }
    asking?.let { o -> AskOrtixFolder(o.path, o.given) { asking = null } }
}

/** Che cosa finisce nella cartella, prima di aprire Ortix. Con [given] Ortix l'ha già data e non c'è altro da confermare. */
@Composable
fun AskOrtixFolder(path: String, given: Boolean = false, wanted: OrtixFolder.For? = null, close: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = close,
        title = { Text(shown(path)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.od_what))
                Text(stringResource(R.string.od_private), Modifier.padding(top = 8.dp))
                if (!given) Text(stringResource(R.string.od_next), Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = {
            TextButton({
                val activity = context.activity()
                // Non legato alla finestra, che si chiude subito.
                Podcasts.scope.launch(Dispatchers.Main) {
                    val ok = if (given) OrtixFolder.adopt(context.applicationContext) != null else activity != null && OrtixFolder.ask(activity, path, wanted)
                    if (!ok) context.showToast(R.string.ox_open_failed)
                }
                close()
            }) { Text(stringResource(if (given) R.string.od_use else R.string.od_go)) }
        },
        dismissButton = { TextButton(close) { Text(stringResource(android.R.string.cancel)) } },
    )
}

/** L'esito della copia, con «Condividi». Niente se non è appena successo. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OrtixDone() {
    val context = LocalContext.current
    val done by OrtixFolder.done.collectAsStateWithLifecycle()
    val d = done ?: return
    Column {
        Text(stringResource(R.string.od_done, shown(d.path)), style = MaterialTheme.typography.titleSmall)
        Text(
            if (d.verified) pluralStringResource(R.plurals.od_verified, d.plays, d.plays) else stringResource(R.string.od_not_verified),
            style = MaterialTheme.typography.bodySmall,
        )
        FlowRow {
            Button({
                val activity = context.activity()
                if (activity == null || !CentroOrtix(context).richiediCondivisione(activity)) context.showToast(R.string.ox_open_failed)
            }) { Text(stringResource(R.string.ox_share)) }
            TextButton({ OrtixFolder.done.value = null }) { Text(stringResource(R.string.od_close)) }
        }
    }
}

/** «Condividi» su una cartella di musica. Se Ortix non sa farlo si dice perché, con le parole di tutte le app Ortix. */
@Composable
fun ShareFolder(path: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var problem by remember { mutableStateOf<Int?>(null) }
    TextButton({
        val activity = context.activity() ?: return@TextButton
        scope.launch {
            problem = if (OrtixFolder.share(activity, path)) null
            else if (withContext(Dispatchers.IO) { CentroOrtix(context).contratto() } == 1) R.string.ox_old else R.string.ox_open_failed
        }
    }) { Text(stringResource(R.string.ox_share)) }
    problem?.let { Small(stringResource(it)); OpenOrtix() }
}

/** Lo stesso dal menu di un album o di una cartella della libreria. [folder] nullo: i brani stanno insieme ad altri. */
fun Fragment.shareWithOrtix(folder: () -> String?) {
    val activity = requireActivity()
    lifecycleScope.launch {
        val path = withContext(Dispatchers.IO) { folder() }
        when {
            path == null -> activity.showToast(R.string.od_album_mixed, Toast.LENGTH_LONG)
            !OrtixFolder.share(activity, path) -> {
                val old = withContext(Dispatchers.IO) { CentroOrtix(activity).contratto() } == 1
                activity.showToast(if (old) R.string.ox_old else R.string.ox_open_failed, Toast.LENGTH_LONG)
            }
        }
    }
}
