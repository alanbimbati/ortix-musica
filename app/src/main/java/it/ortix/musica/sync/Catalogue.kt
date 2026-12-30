// Ortix Musica, GPL-3.0-or-later. Le cartelle del catalogo: quella predefinita e quelle aggiunte.
package it.ortix.musica.sync

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import com.mardous.booming.data.local.room.InclExclDao
import com.mardous.booming.data.local.room.InclExclEntity
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * La libreria mostra tutta la musica che Android conosce, ovunque stia: aggiungere una cartella serve a farla
 * leggere adesso, a toglierla da ciò che è nascosto e a ritrovarla in elenco anche quando è vuota.
 */
class Catalogue(context: Context, private val dao: InclExclDao) {
    private val context = context.applicationContext
    private val prefs = context.getSharedPreferences("ortix_cartelle", Context.MODE_PRIVATE)

    val default: String = Syncthing.normal(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC).path)

    val added: List<String> get() = prefs.getStringSet(ADDED, null).orEmpty().sorted()

    /** Una cartella superiore già nascosta dalla persona, che nasconde anche quella aggiunta. Null se si vede. */
    suspend fun add(path: String): String? {
        if (path != default) prefs.edit().putStringSet(ADDED, added.toSet() + path).apply()
        val plan = plan(path, dao.getPaths(InclExclDao.WHITELIST).map { it.path }, dao.getPaths(InclExclDao.BLACKLIST).map { it.path })
        if (plan.include) dao.insertPath(InclExclEntity(path, InclExclDao.WHITELIST))
        if (plan.unhide) dao.deletePath(InclExclEntity(path, InclExclDao.BLACKLIST))
        // Android legge anche le sottocartelle. Con molti brani dura: oltre il tempo prosegue da solo.
        withTimeoutOrNull(60_000) {
            suspendCancellableCoroutine { c ->
                MediaScannerConnection.scanFile(context, arrayOf(path), null) { _, _ -> if (c.isActive) c.resume(Unit) }
            }
        }
        return plan.hiddenBy
    }

    /** Toglie la cartella dall'elenco. I file restano, e i brani continuano a vedersi se Android li conosce. */
    suspend fun remove(path: String) {
        prefs.edit().putStringSet(ADDED, added.toSet() - path).apply()
        dao.deletePath(InclExclEntity(path, InclExclDao.WHITELIST))
    }

    class Plan(val include: Boolean, val unhide: Boolean, val hiddenBy: String?)

    companion object {
        private const val ADDED = "aggiunte"

        private fun inside(path: String, folder: String) = path == folder || path.startsWith(folder.trimEnd('/') + "/")

        /** L'elenco «solo queste» vuoto vuol dire tutto: riempirlo nasconderebbe il resto. */
        fun plan(path: String, only: List<String>, hidden: List<String>) = Plan(
            include = only.isNotEmpty() && only.none { inside(path, it) },
            unhide = path in hidden,
            hiddenBy = hidden.firstOrNull { it != path && inside(path, it) },
        )

        /** Il percorso di una cartella scelta con la finestra di Android; null se non sta nella memoria del telefono o in una scheda. */
        fun path(tree: Uri): String? =
            if (tree.authority != "com.android.externalstorage.documents") null
            else path(DocumentsContract.getTreeDocumentId(tree), Environment.getExternalStorageDirectory().path)

        fun path(id: String, primary: String): String? {
            val volume = id.substringBefore(':', "")
            val rest = id.substringAfter(':').trim('/')
            val root = when (volume) {
                "" -> return null
                "primary" -> primary
                "home" -> "$primary/Documents"
                else -> "/storage/$volume"
            }
            return if (rest.isEmpty()) root else "$root/$rest"
        }

    }
}
