// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica

import android.content.Context
import android.net.Uri
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mardous.booming.R
import com.mardous.booming.data.model.Song
import it.ortix.musica.sync.MusicFolders

/** Le frasi da mostrare prima di toccare un file musicale. Android chiede poi il suo permesso, ma non parla di Syncthing. */
object FileWarning {
    fun delete(context: Context, songs: List<Song>, trash: Boolean): String {
        val text = if (trash) R.plurals.files_trash_text else R.plurals.files_delete_text
        return context.resources.getQuantityString(text, songs.size, songs.size, songs.first().title) +
            if (MusicFolders.synced(songs.map { it.data })) "\n\n" + context.getString(R.string.files_synced_delete) else ""
    }

    private fun write(context: Context, count: Int, synced: Boolean) =
        context.resources.getQuantityString(R.plurals.files_write_text, count, count) +
            if (synced) "\n\n" + context.getString(R.string.files_synced_write) else ""

    fun confirmWrite(context: Context, uris: List<Uri>, onOk: () -> Unit) {
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.files_write_title)
            .setMessage(write(context, uris.size.coerceAtLeast(1), MusicFolders.syncedUris(context, uris)))
            .setPositiveButton(R.string.files_write_ok) { _, _ -> onOk() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
