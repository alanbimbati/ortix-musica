// Ortix Musica, GPL-3.0-or-later. La cartella da cui si porta qui lo storico di Ortix Scrobbler. Si legge e basta.
package it.ortix.musica.ascolti

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.content.edit
import java.io.IOException

object ScrobblerFolder {
    private const val KEY = "scrobbler_cartella"

    /** Da dove apre la scelta di Android, se la cartella c'è (Android 8 e oltre). */
    val START: Uri = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Ortix/Scrobbler")

    fun useful(file: FolderFile) = file.name.endsWith(".jsonl", true) || file.name.endsWith(".csv", true)

    /** La cartella scelta, o la Scrobbler che sta al suo interno: chi sceglie «Ortix» intende quella. */
    fun find(context: Context, tree: Uri): SyncFolder {
        val chosen = TreeSyncFolder(context.contentResolver, tree, readOnly = true)
        if (chosen.list().any(::useful)) return chosen
        val inside = TreeSyncFolder(context.contentResolver, tree, "Scrobbler", readOnly = true)
        return try { inside.also { it.list() } } catch (_: IOException) { chosen }
    }

    /** Ricordata, in sola lettura, per ripetere l'importazione con un tocco. */
    fun save(context: Context, tree: Uri) {
        runCatching { context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        Ascolti.get(context).prefs.edit { putString(KEY, tree.toString()) }
    }

    fun saved(context: Context): Uri? = Ascolti.get(context).prefs.getString(KEY, null)?.let(Uri::parse)
        ?.takeIf { tree -> context.contentResolver.persistedUriPermissions.any { it.uri == tree && it.isReadPermission } }
}
