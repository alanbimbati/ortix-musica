// Ortix Musica, GPL-3.0-or-later. Il collegamento con Ortix: stato, condivisione e revoca, senza chiavi.
package it.ortix.musica.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.mardous.booming.R
import com.mardous.booming.extensions.showToast
import it.ortix.centro.CentroOrtix
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Che cosa dice Ortix della musica. Null finché non risponde, o se non c'è. */
class OrtixView(val state: CentroOrtix.Stato, val devices: List<CentroOrtix.Dispositivo>)

/** Riletto tornando sulla schermata e a ogni avviso di Ortix, solo mentre è visibile. */
@Composable
fun rememberOrtix(): OrtixView? {
    val context = LocalContext.current
    val centro = remember { CentroOrtix(context) }
    var changes by remember { mutableIntStateOf(0) }
    var visible by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        val observer = centro.osserva { changes++ }
        visible = 1
        changes++
        onPauseOrDispose { visible = 0; centro.smetti(observer) }
    }
    // Ortix avvisa dei cambiamenti; il ricontrollo lento copre un avviso perso.
    LaunchedEffect(visible) { while (visible == 1) { delay(15_000); changes++ } }
    val view by produceState<OrtixView?>(null, changes) {
        value = withContext(Dispatchers.IO) {
            val state = centro.stato()
            if (state.disponibile) OrtixView(state, centro.dispositivi()) else null
        }
    }
    return view
}

/** Le stesse icone e gli stessi colori degli stati letti con la chiave. */
fun OrtixView.look(): Triple<Int, Int, Int> = when (state.codice) {
    CentroOrtix.Codici.AGGIORNATA -> Triple(R.drawable.ortix_copiato, R.color.sync_green, R.string.ox_updated)
    CentroOrtix.Codici.IN_CORSO -> Triple(R.drawable.ortix_in_corso, R.color.sync_orange, R.string.ox_syncing)
    CentroOrtix.Codici.ATTESA -> Triple(R.drawable.ortix_in_corso, R.color.sync_grey, R.string.ox_waiting)
    CentroOrtix.Codici.COLLEGATA -> Triple(R.drawable.ortix_collegata, R.color.sync_blue, R.string.ox_shared)
    CentroOrtix.Codici.SPENTO -> Triple(R.drawable.ortix_spento, R.color.sync_orange, R.string.ox_off)
    CentroOrtix.Codici.ERRORE -> Triple(R.drawable.ortix_errore, R.color.sync_red, R.string.ox_problem)
    else -> Triple(R.drawable.ortix_fuori, R.color.sync_grey, R.string.ox_not_shared)
}

private fun Context.activity(): Activity? = generateSequence(this) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()

/** Stato, condividi e smetti. La conferma è sempre in Ortix. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OrtixActions(view: OrtixView) {
    val context = LocalContext.current
    val centro = remember { CentroOrtix(context) }
    fun ask(request: (Activity) -> Boolean) {
        if (context.activity()?.let(request) != true) context.showToast(context.getString(R.string.ox_update_app))
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(view.state.spiegazione, style = MaterialTheme.typography.bodyMedium)
        view.state.percorso?.let { Text(shown(it), style = MaterialTheme.typography.bodySmall) }
        for (device in view.devices) {
            val detail = when {
                device.aggiornato -> R.string.ox_peer_updated
                device.collegato -> R.string.st_peer_on
                else -> R.string.ox_peer_off
            }
            Text(stringResource(R.string.st_peer, device.nome, stringResource(detail)), style = MaterialTheme.typography.bodyMedium)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ ask(centro::richiediCondivisione) }) { Text(stringResource(R.string.ox_share)) }
            if (view.state.assegnata) OutlinedButton({ ask(centro::richiediRevoca) }) { Text(stringResource(R.string.ox_revoke)) }
        }
    }
}
