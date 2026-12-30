// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica.ui

import android.content.Context
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mardous.booming.R
import com.mardous.booming.data.model.Song
import it.ortix.musica.sync.GroupSync
import it.ortix.musica.sync.Has
import it.ortix.musica.sync.SongState
import it.ortix.musica.sync.SongSync
import it.ortix.musica.sync.SyncMonitor
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** La finestra «Sincronizzazione»: per un brano dove c'è e dove manca, per un gruppo quanti brani hanno ciascuno stato. */
object SyncDetails : KoinComponent {
    private const val NAMES = 5
    private val monitor: SyncMonitor by inject()

    fun show(context: Context, owner: LifecycleOwner, songs: List<Song>) {
        val files = songs.mapNotNull { s -> syncPath(s.data)?.let { it to s.title } }.distinctBy { it.first }
        if (files.isEmpty()) return
        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(files.singleOrNull()?.second ?: context.getString(R.string.sy_title))
            .setMessage(R.string.st_checking)
            .setPositiveButton(R.string.close_action, null)
            .show()
        val job = owner.lifecycleScope.launch {
            if (files.size == 1) monitor.fresh(files[0].first)
            monitor.version.collectLatest {
                val all = monitor.songs(files.map { it.first })
                dialog.setMessage(if (files.size == 1) all[0]?.let { one(context, it) } ?: context.getString(R.string.st_checking) else many(context, files.map { it.second }, all))
            }
        }
        dialog.setOnDismissListener { job.cancel() }
    }

    fun one(c: Context, s: SongSync): String = buildString {
        append(c.getString(s.state.label))
        s.why?.let { append(".\n").append(it.text(c)) }
        s.folder?.let { append("\n\n").append(c.getString(R.string.sy_in_folder, it)) }
        if (s.devices.isNotEmpty()) append("\n")
        for (d in s.devices) {
            append("\n").append(d.name).append(": ").append(c.getString(d.has.label))
            if (d.has == Has.LAST_TIME) d.at?.let { append(" (").append(whenText(c, it)).append(")") }
        }
        if (s.at > 0) append("\n\n").append(c.getString(R.string.sy_checked_at, whenText(c, s.at)))
        if (s.state == SongState.COPIED || s.state == SongState.PARTIAL) append("\n\n").append(c.getString(R.string.st_confirm_limit))
    }

    fun many(c: Context, titles: List<String>, all: List<SongSync?>): String = buildString {
        val group = GroupSync.of(all.filterNotNull())
        for ((state, n) in group.counts) {
            if (isNotEmpty()) append("\n\n")
            append(c.getString(state.label)).append(": ").append(n)
            // Dove tutto va bene i nomi non servono.
            if (state == SongState.COPIED) continue
            val names = titles.indices.filter { all[it]?.state == state }.map { titles[it] }
            append("\n").append(names.take(NAMES).joinToString("\n") { "• $it" })
            if (names.size > NAMES) append("\n").append(c.getString(R.string.sy_and_more, names.size - NAMES))
        }
        val waiting = all.count { it == null }
        if (waiting > 0) { if (isNotEmpty()) append("\n\n"); append(c.getString(R.string.sy_still_checking, waiting)) }
        all.mapNotNull { it?.at?.takeIf { t -> t > 0 } }.minOrNull()?.let { append("\n\n").append(c.getString(R.string.sy_checked_at, whenText(c, it))) }
    }
}
