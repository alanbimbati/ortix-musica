// Ortix Musica, GPL-3.0-or-later. Com'è messa la cartella dei podcast: da Ortix, se l'ha data lui, o da Syncthing.
package it.ortix.musica.podcast

import android.net.Uri
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mardous.booming.R
import it.ortix.centro.CentroOrtix
import it.ortix.musica.sync.FolderSync
import it.ortix.musica.sync.LinkState
import it.ortix.musica.sync.MusicFolders
import it.ortix.musica.sync.SyncMonitor
import it.ortix.musica.ui.FolderCard
import it.ortix.musica.ui.Line
import it.ortix.musica.ui.OrtixActions
import it.ortix.musica.ui.Section
import it.ortix.musica.ui.Small
import it.ortix.musica.ui.look
import it.ortix.musica.ui.OrtixNotice
import it.ortix.musica.ui.rememberOrtixAnswer
import it.ortix.musica.ui.rememberOrtixInstalled
import it.ortix.musica.ui.shown
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

internal fun fromOrtix(tree: Uri?) = tree?.authority?.startsWith(CentroOrtix.PACCHETTO) == true

/** Il nome da mostrare: quello di Ortix è un codice con il nome del pacchetto. */
internal fun podcastFolderName(): String? = Podcasts.directory?.let(::shown)
    ?: Podcasts.tree?.let { if (fromOrtix(it)) "Ortix" else it.lastPathSegment?.substringAfter(':')?.ifEmpty { "/" } }

/** Il percorso vero di una cartella scelta dalla memoria del telefono o da una scheda. Null per gli altri fornitori di file. */
internal fun documentPath(tree: Uri): String? {
    if (tree.authority != "com.android.externalstorage.documents") return null
    val (volume, inside) = (tree.lastPathSegment ?: return null).split(':', limit = 2).takeIf { it.size == 2 } ?: return null
    val root = if (volume == "primary") android.os.Environment.getExternalStorageDirectory().path else "/storage/$volume"
    return "$root/$inside".trimEnd('/')
}

@Composable
internal fun PodcastFolderState(revision: Int) {
    val tree = Podcasts.tree.takeIf { Podcasts.directory == null }
    val path = Podcasts.directory ?: tree?.let(::documentPath)
    val answer = rememberOrtixAnswer()
    val ortix = answer?.view
    val given = ortix?.state?.percorso
    when {
        fromOrtix(tree) || given != null && path != null && (path == given || path.startsWith("$given/")) ->
            Section(stringResource(R.string.pc_sync_state)) {
                if (ortix == null) OrtixNotice(answer?.link)
                else {
                    val (icon, color, title) = ortix.look()
                    Line(icon, color, stringResource(title), MaterialTheme.typography.titleMedium)
                    Small(stringResource(R.string.pc_ortix_whole_folder))
                    OrtixActions(ortix)
                }
            }
        path != null -> {
            val monitor = koinInject<SyncMonitor>()
            val overview by monitor.overview.collectAsStateWithLifecycle()
            var state by remember(path) { mutableStateOf<FolderSync?>(null) }
            // Il controllo generale si ripete quando Syncthing annuncia un cambiamento: qui si va dietro a quello.
            LaunchedEffect(path, revision, overview) { state = withContext(Dispatchers.IO) { monitor.folder(MusicFolders.single(path)) } }
            state?.let { FolderCard(it, overview.link != LinkState.NO_KEY, overview.at.takeIf { overview.link == LinkState.OK }, rememberOrtixInstalled(), share = false) }
        }
        else -> Section(stringResource(R.string.pc_sync_state)) { Small(stringResource(R.string.as_folder_no_state)) }
    }
}
