// Ortix Musica, GPL-3.0-or-later. Ortix è l'app di base: ha Syncthing dentro. Se manca, lo si suggerisce.
package it.ortix.musica.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.mardous.booming.R
import com.mardous.booming.extensions.showToast
import it.ortix.centro.CentroOrtix

/** La pagina da cui scaricare Ortix. Finché è vuota non ne esiste una pubblica, e si dice dove prenderlo a parole. */
private const val ORTIX_PAGE = ""

fun ortixApp(c: Context): Intent? = c.packageManager.getLaunchIntentForPackage(CentroOrtix.PACCHETTO)

/** Riletto tornando nell'app: si può averlo appena installato. */
@Composable
fun rememberOrtixInstalled(): Boolean {
    val context = LocalContext.current
    var installed by remember { mutableStateOf(ortixApp(context) != null) }
    LifecycleResumeEffect(Unit) { installed = ortixApp(context) != null; onPauseOrDispose { } }
    return installed
}

@Composable
fun GetOrtix() {
    val context = LocalContext.current
    var how by remember { mutableStateOf(false) }
    Button({
        if (ORTIX_PAGE.isEmpty()) how = true
        else runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, ORTIX_PAGE.toUri())) }.onFailure { context.showToast(ORTIX_PAGE) }
    }) { Text(stringResource(R.string.ox_get)) }
    if (how) AlertDialog(
        onDismissRequest = { how = false },
        title = { Text(stringResource(R.string.ox_get)) },
        text = { Text(stringResource(R.string.ox_get_how)) },
        confirmButton = { TextButton({ how = false }) { Text(stringResource(android.R.string.ok)) } },
    )
}

/** Nella pagina iniziale, finché Ortix manca. «Non ora» la toglie da lì; nella schermata Syncthing resta. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OrtixSuggestion() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("ortix_cartelle", Context.MODE_PRIVATE) }
    var dismissed by remember { mutableStateOf(prefs.getBoolean("ortix_non_ora", false)) }
    if (rememberOrtixInstalled() || dismissed) return
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(stringResource(R.string.ox_missing_title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.ox_missing), style = MaterialTheme.typography.bodySmall)
            FlowRow {
                GetOrtix()
                TextButton({ dismissed = true; prefs.edit().putBoolean("ortix_non_ora", true).apply() }) { Text(stringResource(R.string.ox_not_now)) }
            }
        }
    }
}
