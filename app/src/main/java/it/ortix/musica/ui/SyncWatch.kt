// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica.ui

import android.content.Context
import android.media.MediaScannerConnection
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.mardous.booming.core.MediaEventBus
import com.mardous.booming.core.appwidgets.WidgetUpdater
import com.mardous.booming.core.appwidgets.widgetScope
import com.mardous.booming.core.model.MediaEvent
import it.ortix.musica.sync.Archive
import it.ortix.musica.sync.Confirmations
import it.ortix.musica.sync.HeadKind
import it.ortix.musica.sync.Headline
import it.ortix.musica.sync.MusicFolders
import it.ortix.musica.sync.SyncMonitor
import it.ortix.musica.sync.SyncthingKey
import it.ortix.musica.sync.SyncthingSource
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** Unisce [SyncMonitor] ad Android: parte e si ferma con l'app sullo schermo, fa vedere i brani appena arrivati e aggiorna il widget. */
object SyncWatch : KoinComponent {
    const val ACTION_SHOW = "it.ortix.musica.action.SHOW_SYNCTHING"
    private val monitor: SyncMonitor by inject()
    private val bus: MediaEventBus by inject()
    private val archive: Confirmations by inject()

    fun start(activity: AppCompatActivity) {
        val app = activity.applicationContext
        activity.lifecycleScope.launch {
            // STARTED finisce anche a schermo spento: durante l'ascolto in tasca non parte nessuna richiesta.
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { monitor.watch() }
                launch { bus.eventFlow.collect { if (it == MediaEvent.MediaContentChanged) monitor.libraryChanged() } }
                launch { monitor.version.collect { SyncBadges.refresh() } }
                launch {
                    // Il widget cambia quando cambia lo stato, e un'ultima volta uscendo per avere l'ora giusta.
                    try {
                        monitor.overview.distinctUntilChangedBy { o -> Headline.of(o).let { it.kind to it.songs / 10 } }.collectLatest { publish(app) }
                        awaitCancellation()
                    } finally { publish(app) }
                }
            }
        }
    }

    private fun publish(app: Context) {
        val head = Headline.of(monitor.overview.value)
        if (head.kind != HeadKind.CHECKING) widgetScope.launch { WidgetUpdater.pushSync(app, head) }
    }

    fun forgetConfirmations() { widgetScope.launch { archive.clear() } }

    fun monitor(context: Context, archive: Confirmations): SyncMonitor {
        val key = SyncthingKey(context)
        return SyncMonitor(
            library = { MusicFolders.read(context) },
            open = { key.load()?.let { SyncthingSource(it, archive) } },
            archive = archive,
            // Di norma Android se ne accorge da solo. Qui si nominano solo i file che Syncthing ha appena scritto o tolto.
            arrived = { files -> files.filter(SyncthingSource::isAudio).takeIf { it.isNotEmpty() }?.let { MediaScannerConnection.scanFile(context, it.toTypedArray(), null, null) } },
        )
    }

    fun archive(context: Context): Confirmations = Archive(context)
}
