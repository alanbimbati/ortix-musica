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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.mardous.booming.R
import it.ortix.centro.CentroOrtix
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Che cosa dice Ortix della musica. Null finché non risponde, o se non c'è. */
class OrtixView(
    val state: CentroOrtix.Stato,
    val devices: List<CentroOrtix.Dispositivo>,
    /** Dal contratto 2: le cartelle che Ortix lascia vedere a questa app, compresa la sua. */
    val folders: List<CentroOrtix.Cartella> = emptyList(),
    val conflicts: List<CentroOrtix.Conflitto> = emptyList(),
)

/** Com'è il collegamento con Ortix, per dire che cosa manca quando lo stato non c'è. */
enum class OrtixLink { MISSING, SILENT, OLD, OK }

class OrtixAnswer(val link: OrtixLink, val view: OrtixView?)

/** Riletto tornando sulla schermata e a ogni avviso di Ortix, solo mentre è visibile. Null finché non si sa. */
@Composable
fun rememberOrtixAnswer(): OrtixAnswer? {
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
    val answer by produceState<OrtixAnswer?>(null, changes) {
        value = withContext(Dispatchers.IO) {
            val contract = centro.contratto()
            val state = centro.stato()
            val view = if (!state.disponibile) null else OrtixView(
                state, centro.dispositivi(),
                if (contract >= 2) centro.cartelle() else emptyList(),
                if (state.conflitti > 0) centro.conflitti() else emptyList(),
            )
            val link = when {
                CentroOrtix.impronta(context, CentroOrtix.PACCHETTO) == null -> OrtixLink.MISSING
                contract == 0 -> OrtixLink.SILENT
                contract == 1 -> OrtixLink.OLD
                else -> OrtixLink.OK
            }
            OrtixAnswer(link, view)
        }
    }
    return answer
}

@Composable
fun rememberOrtix(): OrtixView? = rememberOrtixAnswer()?.view

/** Icona, colore e titolo breve di uno stato di Ortix: gli stessi in tutte le app Ortix. */
fun ortixLook(code: String): Triple<Int, Int, Int> = when (code) {
    CentroOrtix.Codici.AGGIORNATA -> Triple(R.drawable.ortix_copiato, R.color.sync_green, R.string.ox_updated)
    CentroOrtix.Codici.IN_CORSO -> Triple(R.drawable.ortix_in_corso, R.color.sync_orange, R.string.ox_syncing)
    CentroOrtix.Codici.ATTESA -> Triple(R.drawable.ortix_in_corso, R.color.sync_grey, R.string.ox_waiting)
    CentroOrtix.Codici.COLLEGATA -> Triple(R.drawable.ortix_collegata, R.color.sync_blue, R.string.ox_shared)
    CentroOrtix.Codici.SPENTO -> Triple(R.drawable.ortix_spento, R.color.sync_orange, R.string.ox_off)
    CentroOrtix.Codici.ERRORE -> Triple(R.drawable.ortix_errore, R.color.sync_red, R.string.ox_problem)
    CentroOrtix.Codici.NON_ASSEGNATA -> Triple(R.drawable.ortix_fuori, R.color.sync_grey, R.string.ox_no_folder)
    CentroOrtix.Codici.NON_COLLEGATA -> Triple(R.drawable.ortix_fuori, R.color.sync_grey, R.string.ox_not_linked)
    CentroOrtix.Codici.IGNORATA -> Triple(R.drawable.ortix_fuori, R.color.sync_grey, R.string.ox_ignored)
    else -> Triple(R.drawable.ortix_fuori, R.color.sync_grey, R.string.ox_unknown)
}

fun OrtixView.look(): Triple<Int, Int, Int> = ortixLook(state.codice)

/** Una cartella non condivisa lo dice prima di ogni altro stato. */
fun CentroOrtix.Cartella.look(): Triple<Int, Int, Int> =
    if (!condivisa) Triple(R.drawable.ortix_fuori, R.color.sync_grey, R.string.ox_not_shared) else ortixLook(codice)

/** Ortix c'è ma non dà lo stato: perché, e il tasto per aprirlo. Niente se manca del tutto o se va. */
@Composable
fun OrtixNotice(link: OrtixLink?, several: Boolean = false) {
    val text = when (link) {
        OrtixLink.SILENT -> R.string.ox_silent
        OrtixLink.OLD -> if (several) R.string.ox_old else return
        else -> return
    }
    Small(stringResource(text))
    OpenOrtix()
}

@Composable
fun OpenOrtix() {
    val context = LocalContext.current
    OutlinedButton({ ortixApp(context)?.let { runCatching { context.startActivity(it) } } }) { Text(stringResource(R.string.ox_open)) }
}

internal fun Context.activity(): Activity? = generateSequence(this) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()

/** Stato, condividi e smetti. La conferma è sempre in Ortix. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OrtixActions(view: OrtixView) {
    val context = LocalContext.current
    val centro = remember { CentroOrtix(context) }
    var failed by remember { mutableStateOf(false) }
    fun ask(request: (Activity) -> Boolean) { failed = context.activity()?.let(request) != true }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(view.state.spiegazione, style = MaterialTheme.typography.bodyMedium)
        view.state.percorso?.let { Text(shown(it), style = MaterialTheme.typography.bodySmall) }
        for (device in view.devices) {
            val detail = when {
                device.aggiornato -> R.string.ox_peer_updated
                device.collegato -> R.string.ox_peer_on
                else -> R.string.ox_peer_off
            }
            Text(stringResource(R.string.st_peer, device.nome, stringResource(detail)), style = MaterialTheme.typography.bodyMedium)
        }
        if (view.state.conflitti > 0) {
            Text(pluralStringResource(R.plurals.ox_conflicts, view.state.conflitti, view.state.conflitti), color = MaterialTheme.colorScheme.error)
            for (c in view.conflicts.take(MAX_CONFLICTS)) Small(stringResource(R.string.ox_conflict, shown(c.copia), shown(c.originale)))
        }
        // Le altre cartelle che Ortix lascia vedere: ognuna con il suo stato.
        val own = view.state.percorso
        for (f in view.folders) if (f.percorso != own) {
            val (icon, color, title) = f.look()
            Line(icon, color, stringResource(R.string.st_peer, f.titolo.ifEmpty { shown(f.percorso) }, stringResource(title)), MaterialTheme.typography.bodyMedium)
            if (f.condivisa && f.spiegazione.isNotEmpty()) Small(f.spiegazione)
        }
        if (view.state.assegnata) Small(stringResource(R.string.ox_not_backup))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ ask(centro::richiediCondivisione) }) { Text(stringResource(R.string.ox_share)) }
            if (view.state.assegnata) OutlinedButton({ ask(centro::richiediRevoca) }) { Text(stringResource(R.string.ox_revoke)) }
        }
        if (failed) {
            Small(stringResource(R.string.ox_open_failed))
            OpenOrtix()
        }
    }
}

private const val MAX_CONFLICTS = 5
