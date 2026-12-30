// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica.ui

import android.content.Context
import android.text.format.DateUtils
import android.view.View
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.view.ViewCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.preference.PreferenceManager
import com.mardous.booming.R
import com.mardous.booming.data.model.Song
import it.ortix.musica.sync.GroupSync
import it.ortix.musica.sync.SongState
import it.ortix.musica.sync.SyncMonitor
import it.ortix.musica.sync.Syncthing
import kotlinx.coroutines.flow.MutableStateFlow
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.WeakHashMap
import kotlin.math.roundToInt

/** Giorno e ora nel formato del telefono. */
fun whenText(c: Context, at: Long): String = DateUtils.formatDateTime(c, at, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH)

/** Il percorso di un brano come lo usa [SyncMonitor], o null per ciò che non è un file, per esempio una radio web. */
fun syncPath(data: String): String? = if (data.startsWith("/")) Syncthing.normal(data) else null
fun List<Song>.syncPaths(): List<String> = mapNotNull { syncPath(it.data) }

/** Che cosa mostra un'icona: [detail] è la frase intera, per il lettore di schermo. */
class Badge(val state: SongState, val detail: String)

/**
 * L'icona di stato accanto a ogni brano, album, artista, cartella e playlist. Le righe non chiedono niente a Syncthing: leggono ciò
 * che [SyncMonitor] sa già, e si ridisegnano da sole quando lo sa meglio.
 */
object SyncBadges : KoinComponent {
    private const val SHOW = "ortix_sync_icons"
    private val monitor: SyncMonitor by inject()
    private val rows = WeakHashMap<TextView, Row>()

    private class Row(val holder: View, val paths: () -> List<String>, val folder: String?)

    private val _enabled by lazy { MutableStateFlow(PreferenceManager.getDefaultSharedPreferences(getKoin().get<Context>()).getBoolean(SHOW, true)) }
    val enabled get() = _enabled

    fun show(c: Context, on: Boolean) {
        PreferenceManager.getDefaultSharedPreferences(c).edit { putBoolean(SHOW, on) }
        _enabled.value = on
        refresh()
    }

    fun song(text: TextView?, holder: View, song: Song) = bind(text, holder, { listOfNotNull(syncPath(song.data)) }, null)
    fun songs(text: TextView?, holder: View, songs: () -> List<Song>) = bind(text, holder, { songs().syncPaths() }, null)
    /** Una cartella, con tutto quello che contiene. */
    fun folder(text: TextView?, holder: View, path: String) = Syncthing.normal(path).let { p -> bind(text, holder, { monitor.under(p) }, p) }

    fun clear(text: TextView?, holder: View) {
        rows.remove(text ?: return)
        text.setCompoundDrawablesRelative(null, null, null, null)
        ViewCompat.setStateDescription(holder, null)
    }

    private fun bind(text: TextView?, holder: View, paths: () -> List<String>, folder: String?) {
        val row = Row(holder, paths, folder)
        rows[text ?: return] = row
        draw(text, row)
    }

    /** Da chiamare quando cambia [SyncMonitor.version]. Le righe fuori dallo schermo si aggiornano quando ci tornano. */
    fun refresh() = rows.entries.toList().forEach { (text, row) -> if (text.isAttachedToWindow) draw(text, row) }

    private fun draw(text: TextView, row: Row) {
        if (!_enabled.value) {
            text.setCompoundDrawablesRelative(null, null, null, null)
            ViewCompat.setStateDescription(row.holder, null)
            return
        }
        val c = text.context
        val paths = row.paths()
        val badge = of(c, paths, row.folder)
        // Finché non si sa, lo spazio c'è già: il testo non si sposta quando l'icona arriva.
        val size = (text.textSize * 1.15f).roundToInt()
        val icon = if (paths.isEmpty() && badge == null) null else AppCompatResources.getDrawable(c, badge?.state?.icon ?: R.drawable.ortix_sconosciuto)?.mutate()?.apply {
            setBounds(0, 0, size, size)
            if (badge != null) setTint(ContextCompat.getColor(c, badge.state.color)) else alpha = 0
        }
        text.compoundDrawablePadding = size / 3
        text.setCompoundDrawablesRelative(icon, null, null, null)
        ViewCompat.setStateDescription(row.holder, badge?.detail)
    }

    fun of(c: Context, paths: List<String>, folder: String? = null): Badge? {
        if (paths.size == 1 && folder == null) {
            val s = monitor.song(paths[0]) ?: return null
            val at = s.knownAt
            return Badge(s.state, c.getString(s.state.label) + if (s.state == SongState.LAST_KNOWN && at != null) ", " + whenText(c, at) else "")
        }
        val arriving = monitor.arriving(paths, folder)
        if (paths.isEmpty() && !arriving) return null
        val songs = monitor.songs(paths).filterNotNull()
        if (songs.isEmpty() && !arriving) return null
        val group = GroupSync.of(songs)
        // Mancano ancora dei brani: l'album o la cartella non è completo, anche se quelli già qui sono a posto.
        val state = listOfNotNull(group.worst, SongState.MOVING.takeIf { arriving }).minBy { it.ordinal }
        val n = group.counts[state] ?: 0
        return Badge(state, c.getString(state.label) + ", " + if (n == 0) c.getString(R.string.sy_arriving_here) else c.resources.getQuantityString(R.plurals.sy_songs_of, n, n, group.total))
    }
}

/** La stessa icona nelle parti fatte con Compose. [tint] serve sopra le copertine. */
@Composable
fun SyncBadge(songs: List<Song>, modifier: Modifier = Modifier, tint: Color? = null) {
    val on by SyncBadges.enabled.collectAsStateWithLifecycle()
    if (!on) return
    val context = LocalContext.current
    val monitor = org.koin.compose.koinInject<SyncMonitor>()
    val version by monitor.version.collectAsStateWithLifecycle()
    val paths = remember(songs) { songs.syncPaths() }
    if (paths.isEmpty()) return
    val badge = remember(version, paths) { SyncBadges.of(context, paths) }
    val size = with(LocalDensity.current) { 15.sp.toDp() }
    Icon(
        painterResource(badge?.state?.icon ?: R.drawable.ortix_sconosciuto),
        contentDescription = badge?.detail,
        tint = if (badge == null) Color.Transparent else tint ?: colorResource(badge.state.color),
        modifier = modifier.size(size),
    )
}
