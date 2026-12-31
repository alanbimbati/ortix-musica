// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica.ascolti

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.edit
import androidx.media3.common.MediaItem
import androidx.preference.PreferenceManager
import com.mardous.booming.data.model.Album
import com.mardous.booming.util.ENABLE_HISTORY
import it.ortix.centro.CentroOrtix
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Lo storico degli ascolti dentro l'app: l'archivio, la cartella condivisa e il collegamento con il lettore.
 * Tutto il lavoro sta su un solo thread, nell'ordine in cui arriva.
 */
class Ascolti private constructor(private val context: Context) {
    enum class Folder { NONE, ORTIX, CHOSEN }

    /** Com'è andata l'ultima volta che si è usata la cartella. [error] null se è andata bene. */
    data class FolderState(val at: Long = 0, val error: String? = null, val pending: Int = 0, val badLines: Int = 0)

    internal val prefs = context.getSharedPreferences("ortix_ascolti", Context.MODE_PRIVATE)
    private val worker = Executors.newSingleThreadScheduledExecutor { Thread(it, "ortix-ascolti") }

    /** Fuori dai backup: un identificativo ripristinato altrove vorrebbe dire due scrittori per lo stesso file. */
    val store = ListenStore(File(context.noBackupFilesDir, "ascolti"), Build.MODEL ?: "Android")

    private val _changes = MutableStateFlow(0)

    /** Cambia a ogni novità dello storico o della cartella. */
    val changes: StateFlow<Int> = _changes

    @Volatile var state = FolderState()
        private set

    private val player = Session(SAVED, null)

    /**
     * Chi suona: il lettore di Musica, o la sessione di un'altra app. Ognuna ha il suo conto e la sua sveglia.
     * Tutto gira sul thread dell'archivio.
     */
    inner class Session internal constructor(private val savedKey: String, private val app: String?) {
        private val tracker by lazy {
            ListenTracker(
                saved = prefs.getString(savedKey, null)?.let { runCatching { json.decodeFromString<Listening>(it) }.getOrNull() },
                wall = System::currentTimeMillis,
                save = { l -> prefs.edit { if (l == null) remove(savedKey) else putString(savedKey, json.encodeToString(Listening.serializer(), l)) } },
                record = { record(it.copy(app = app)) },
            )
        }
        private var timer: ScheduledFuture<*>? = null
        private var closed = false

        fun run(action: ListenTracker.(Long) -> Unit) {
            val at = SystemClock.elapsedRealtime()
            worker.execute {
                if (closed) return@execute
                safely { tracker.action(at) }
                schedule()
            }
        }

        private fun schedule() {
            timer?.cancel(false)
            val remaining = tracker.remaining() ?: return
            // Ogni pochi secondi si salva a che punto si è: se il sistema chiude l'app si riparte da lì.
            timer = worker.schedule({
                safely { tracker.tick(SystemClock.elapsedRealtime()) }
                schedule()
            }, remaining.coerceIn(200, TICK), TimeUnit.MILLISECONDS)
        }

        /** Con [forget] un'app esclusa non lascia nemmeno l'ascolto a metà. */
        fun close(forget: Boolean) {
            val at = SystemClock.elapsedRealtime()
            worker.execute {
                if (closed) return@execute
                closed = true
                timer?.cancel(false)
                if (forget) prefs.edit { remove(savedKey) } else safely { tracker.tick(at) }
            }
        }
    }

    /** La sessione di un'altra app. Un ascolto a metà si riprende anche se il servizio era stato chiuso. */
    fun session(app: String) = Session("$SAVED:$app", app)

    private fun record(listen: NewListen) {
        // Chi ha spento la cronologia non vuole che si tenga traccia.
        if (!PreferenceManager.getDefaultSharedPreferences(context).getBoolean(ENABLE_HISTORY, true)) return
        if (store.record(listen)) {
            // Chi ha lo storico aperto vede l'ascolto subito, anche senza una cartella.
            _changes.value++
            worker.execute(::syncNow)
        }
    }

    // il lettore

    fun onTrack(track: Track?, positionMs: Long, repeat: Boolean) = player.run { track(track, positionMs, repeat, it) }
    fun onPlaying(playing: Boolean, positionMs: Long) = player.run { playing(playing, positionMs, it) }
    fun onSeek(positionMs: Long) = player.run { seek(positionMs, it) }

    private fun safely(block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            Log.w(TAG, "Ascolto non registrato", e)
        }
    }

    // la cartella

    val folder: Folder get() = runCatching { Folder.valueOf(prefs.getString("cartella", null)!!) }.getOrDefault(Folder.NONE)

    /** Il nome da mostrare della cartella scelta a mano. */
    val chosenName: String? get() = prefs.getString("scelta", null)?.let { Uri.parse(it).lastPathSegment?.substringAfter(':') }

    /** Vero se una volta si è scelto, anche di smettere: allora non si propone più niente. */
    val decided: Boolean get() = prefs.contains("cartella")

    fun useOrtix() = change { putString("cartella", Folder.ORTIX.name) }

    /**
     * Passa alla cartella di Ortix, ci scrive lo storico e lo rilegge da lì. L'archivio privato non si tocca.
     * @return quanti eventi non si ritrovano, null se la cartella non si è lasciata usare. Aspetta: non sul thread principale.
     */
    fun moveToOrtix(): Int? {
        useOrtix()
        return worker.submit(Callable {
            runCatching { store.missing(open()) }.onFailure { Log.w(TAG, "Copia dello storico non riletta", it) }.getOrNull()
        }).get()
    }

    fun useChosen(tree: Uri) {
        context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        change { putString("cartella", Folder.CHOSEN.name); putString("scelta", tree.toString()) }
    }

    /** Lo storico resta sul telefono, e i file già scritti restano nella cartella. */
    fun useNone() = change { putString("cartella", Folder.NONE.name); remove("scelta") }

    private fun change(edit: android.content.SharedPreferences.Editor.() -> Unit) {
        worker.execute {
            prefs.edit { edit() }
            store.folderChanged()
            state = FolderState()
            syncNow()
            _changes.value++
        }
    }

    /** La cartella in uso, o il motivo per cui non c'è. */
    private fun open(): SyncFolder = when (folder) {
        Folder.ORTIX -> {
            val centro = CentroOrtix(context)
            val state = centro.stato()
            val access = centro.accesso(state.takeIf { it.disponibile && it.assegnata } ?: throw NoFolder(state.spiegazione))
                ?: throw NoFolder(state.spiegazione)
            access.cartella?.let { FileSyncFolder(File(it, SUBFOLDER), create = true) }
                ?: TreeSyncFolder(context.contentResolver, access.uri!!, SUBFOLDER)
        }
        Folder.CHOSEN -> TreeSyncFolder(context.contentResolver, Uri.parse(prefs.getString("scelta", null)!!))
        Folder.NONE -> throw NoFolder("")
    }

    private class NoFolder(message: String) : java.io.IOException(message)

    fun sync() = worker.execute(::syncNow)

    private fun syncNow() {
        val before = store.revision
        if (folder != Folder.NONE) {
            val error = try {
                store.sync(open())
                null
            } catch (e: NoFolder) {
                e.message
            } catch (e: Exception) {
                Log.w(TAG, "Cartella degli ascolti non usata", e)
                // Il messaggio di Android per un permesso revocato è una riga sugli identificativi dei processi.
                e.message?.takeIf { e !is SecurityException } ?: e.javaClass.simpleName
            }
            state = FolderState(System.currentTimeMillis(), error, store.pending(), store.badLines)
        }
        if (folder != Folder.NONE || store.revision != before) _changes.value++
    }

    /** Una modifica chiesta dall'utente, seguita dalla scrittura nella cartella. */
    fun edit(block: ListenStore.() -> Unit) = worker.execute {
        safely { store.block() }
        syncNow()
        _changes.value++
    }

    companion object {
        /** Dentro la cartella che Ortix assegna alla musica. */
        const val SUBFOLDER = "Ascolti"
        private const val SAVED = "in_corso"
        private val json = Json { ignoreUnknownKeys = true }
        private const val TICK = 5_000L
        private const val TAG = "Ascolti"

        @Volatile private var instance: Ascolti? = null

        fun get(context: Context): Ascolti = instance ?: synchronized(this) {
            instance ?: Ascolti(context.applicationContext).also { instance = it }
        }
    }
}

/**
 * Che cosa conta come brano, con la regola di Ortix Scrobbler: servono artista e titolo, e non dev'essere un annuncio.
 * I parlati e le radio web escono senza artista (vedi buildPlayableMediaItem).
 */
fun MediaItem.listenTrack(): Track? {
    val data = mediaMetadata
    val artist = data.artist?.toString()?.trim().orEmpty()
    val title = data.title?.toString()?.trim().orEmpty()
    if (artist.isEmpty() || title.isEmpty() || (data.extras?.getLong(ADVERTISEMENT) ?: 0L) != 0L) return null
    // Un file senza etichette: per Android l'artista è «<unknown>».
    if (artist == MediaStore.UNKNOWN_STRING) return null
    return Track(
        mediaId, artist, title,
        data.albumTitle?.toString()?.ifBlank { null }?.takeIf { it != MediaStore.UNKNOWN_STRING && it != Album.UNKNOWN_ALBUM_DISPLAY_NAME },
        data.albumArtist?.toString()?.ifBlank { null },
        data.durationMs ?: 0,
    )
}

private const val ADVERTISEMENT = "android.media.metadata.ADVERTISEMENT"
