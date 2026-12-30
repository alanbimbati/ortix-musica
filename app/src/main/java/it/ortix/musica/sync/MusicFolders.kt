// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica.sync

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.mardous.booming.data.repository.RealSongRepository
import java.io.File

/** Un insieme di file di musica che Syncthing vede, o vedrebbe, come una cosa sola. */
class MusicFolder(val path: String, val signals: Signals, val files: List<MusicFile>)

/** Raggruppa per cartella i file che Android conosce. Codice puro, salvo [exists]. */
object MusicFolders {
    /** Radice della memoria che contiene [path]: `/storage/emulated/0` oppure `/storage/XXXX-XXXX`. */
    fun volume(path: String): String {
        val p = Syncthing.normal(path).trim('/').split('/')
        val n = if (p.size > 2 && p[0] == "storage" && p[1] == "emulated") 3 else 2
        return "/" + p.take(n).joinToString("/")
    }

    /** La cartella più vicina, da quella del file fino alla radice della memoria, che ha il segnale `.stfolder`. */
    fun syncRoot(folder: String, exists: (String) -> Boolean, seen: MutableMap<String, String?> = HashMap()): String? {
        val top = volume("$folder/x")
        fun look(f: String): String? = seen.getOrPut(f) {
            when {
                exists("$f/${Signals.MARKER}") -> f
                f == top || f.length <= top.length -> null
                else -> look(f.substringBeforeLast('/'))
            }
        }
        return look(folder.trimEnd('/'))
    }

    /**
     * Le cartelle da mostrare: quella con il segnale se c'è, altrimenti quella di primo livello (per esempio Music),
     * che è la più comoda da aggiungere a Syncthing. Se però contiene già una cartella sincronizzata si scende di un
     * livello: aggiungerla intera metterebbe una cartella di Syncthing dentro un'altra.
     */
    fun group(files: List<MusicFile>, exists: (String) -> Boolean): Map<String, List<MusicFile>> {
        val seen = HashMap<String, String?>()
        val roots = files.associateWith { syncRoot(it.path.substringBeforeLast('/'), exists, seen) }
        val synced = roots.values.filterNotNull().toSet()
        return files.groupBy { f ->
            roots[f] ?: run {
                val dir = f.path.substringBeforeLast('/')
                val top = volume(f.path)
                val steps = dir.removePrefix(top).trim('/').split('/').filter(String::isNotEmpty)
                var folder = top
                for (s in steps) {
                    folder += "/$s"
                    if (synced.none { it.startsWith("$folder/") }) break
                }
                folder
            }
        }.toSortedMap()
    }

    private val onDisk = { path: String -> runCatching { File(path).exists() }.getOrDefault(false) }

    fun syncRoot(folder: String): String? = syncRoot(Syncthing.normal(folder), onDisk)

    /** True se almeno uno dei file sta in una cartella con il segnale di Syncthing. */
    fun synced(paths: List<String>): Boolean {
        val seen = HashMap<String, String?>()
        return paths.any { syncRoot(Syncthing.normal(it).substringBeforeLast('/'), onDisk, seen) != null }
    }

    fun syncedUris(context: Context, uris: List<Uri>): Boolean = synced(uris.mapNotNull { uri ->
        runCatching {
            context.contentResolver.query(uri, arrayOf(MediaStore.Audio.AudioColumns.DATA), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()
    })

    /** Tutti i brani che Android mostra all'app. */
    fun read(context: Context): List<MusicFolder> {
        val files = ArrayList<MusicFile>()
        runCatching {
            context.contentResolver.query(
                RealSongRepository.getAudioContentUri(),
                arrayOf(MediaStore.Audio.AudioColumns.DATA, MediaStore.Audio.AudioColumns.SIZE, MediaStore.Audio.AudioColumns.DATE_MODIFIED),
                RealSongRepository.BASE_SELECTION, null, null,
            )?.use { c ->
                while (c.moveToNext()) c.getString(0)?.let { files += MusicFile(Syncthing.normal(it), c.getLong(1), c.getLong(2)) }
            }
        }
        return group(files, onDisk).map { (root, inside) ->
            MusicFolder(root, signals(root), inside.map { MusicFile(it.path.removePrefix("$root/"), it.size, it.modified) })
        }
    }

    /** Una cartella che non viene dalla libreria, per esempio quella dei podcast: conta il segnale più vicino. */
    fun single(path: String): MusicFolder = Syncthing.normal(path).let { MusicFolder(it, signals(syncRoot(it) ?: it), emptyList()) }

    private fun signals(root: String): Signals {
        val dir = File(root)
        val marker = File(dir, Signals.MARKER)
        // Android può nascondere l'elenco: se non si legge, si tace.
        val id = runCatching { marker.listFiles()?.firstNotNullOfOrNull { Signals.folderId(it.readText().take(2000)) } }.getOrNull()
        val names = runCatching { dir.list() }.getOrNull().orEmpty()
        return Signals(
            marker = if (onDisk(marker.path)) Marker(id) else null,
            versions = onDisk("$root/${Signals.VERSIONS}"),
            incoming = names.count(Signals::incoming),
        )
    }
}
