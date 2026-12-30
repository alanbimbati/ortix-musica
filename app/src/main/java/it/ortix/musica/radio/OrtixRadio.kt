// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica.radio

import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import com.mardous.booming.R
import com.mardous.booming.data.model.Song
import com.mardous.booming.data.model.UnindexedSong
import com.mardous.booming.data.repository.SongRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * La radio dentro Android: legge la cartella da MediaStore, tiene lo stato fra un avvio e l'altro e le radio web
 * aggiunte a mano. Non scrive e non sposta mai file musicali.
 */
object OrtixRadio : KoinComponent {
    private const val BATCH = 40

    private val context: Context by inject()
    private val songs: SongRepository by inject()
    private val prefs by lazy { context.getSharedPreferences("ortix_radio", Context.MODE_PRIVATE) }
    private val engine = RadioEngine()
    private val json = Json { ignoreUnknownKeys = true }

    /** Cambia a ogni modifica: le schermate la osservano. */
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision

    @Volatile private var folderCache: String? = null
    @Volatile private var folderRead = false

    /** La cartella scelta, percorso assoluto senza barra finale. Cambiarla ricomincia il giro. */
    var folder: String?
        get() {
            if (!folderRead) { folderCache = prefs.getString("cartella", null); folderRead = true }
            return folderCache
        }
        set(value) {
            val clean = value?.trimEnd('/')
            if (clean == folder) return
            folderCache = clean
            prefs.edit { putString("cartella", clean); remove("stato"); putBoolean("attiva", false) }
            _revision.value++
        }

    /** La coda in corso è quella della radio, e va riempita. */
    var active: Boolean
        get() = prefs.getBoolean("attiva", false)
        set(value) {
            if (value == active) return
            prefs.edit { putBoolean("attiva", value) }
            _revision.value++
        }

    /** I parlati della cartella della radio: non sono brani ascoltati. Fuori da quella cartella l'app non indovina. */
    fun isSpeech(song: Song): Boolean {
        val path = RadioRules.relative(folder ?: return false, song.data) ?: return false
        return RadioRules.isSpeech(path, song.genreName)
    }

    private class Shelf(val byPath: Map<String, Song>, val catalog: RadioCatalog)

    private fun shelf(): Shelf? {
        val f = folder ?: return null
        val byPath = songs.songsUnder(f).mapNotNull { s -> RadioRules.relative(f, s.data)?.let { it to s } }.toMap()
        return Shelf(byPath, RadioCatalog.of(byPath.map { it.key to it.value.genreName }))
    }

    private var state: RadioState
        get() = prefs.getString("stato", null)?.let { runCatching { json.decodeFromString<RadioState>(it) }.getOrNull() } ?: RadioState()
        set(value) = prefs.edit { putString("stato", json.encodeToString(RadioState.serializer(), value)) }

    /** Numeri per la schermata. */
    data class Counts(val songs: Int, val speeches: Int, val heard: Int)

    @Synchronized
    fun counts(): Counts {
        val c = shelf()?.catalog ?: return Counts(0, 0, 0)
        return Counts(c.songs.size, c.speeches.size, engine.heard(state, c.songs).size)
    }

    /** Coda nuova. Ciò che era in coda e non è stato ascoltato torna disponibile. */
    @Synchronized
    fun start(): List<Song> {
        val shelf = shelf() ?: return emptyList()
        return take(shelf, engine.putBack(state, shelf.catalog))
    }

    /** Altri file in fondo alla coda. */
    @Synchronized
    fun more(): List<Song> = shelf()?.let { take(it, state) } ?: emptyList()

    private fun take(shelf: Shelf, from: RadioState): List<Song> {
        val (next, paths) = engine.draw(from, shelf.catalog, BATCH)
        state = next
        return paths.mapNotNull(shelf.byPath::get)
    }

    @Synchronized
    fun started(song: Song) {
        val path = RadioRules.relative(folder ?: return, song.data) ?: return
        val old = state
        val new = engine.started(old, path)
        if (new != old) { state = new; _revision.value++ }
    }

    /** Dimentica che cosa è già uscito. */
    @Synchronized
    fun forget() {
        prefs.edit { remove("stato") }
        _revision.value++
    }

    // Radio web

    fun stations(): List<Station> = runCatching {
        JSONArray(prefs.getString("stazioni", "[]")).let { a -> List(a.length()) { i -> a.getJSONObject(i).let { Station(it.getString("nome"), it.getString("indirizzo")) } } }
    }.getOrDefault(emptyList())

    private fun save(list: List<Station>) {
        prefs.edit { putString("stazioni", JSONArray(list.map { JSONObject().put("nome", it.name).put("indirizzo", it.url) }).toString()) }
        _revision.value++
    }

    fun add(station: Station) = save(stations().filterNot { it.url == station.url } + station)
    fun remove(station: Station) = save(stations().filterNot { it.url == station.url })

    /** Numero negativo: non si confonde mai con quelli di MediaStore. */
    fun id(station: Station): Long = -1000L - (station.url.hashCode().toLong() and 0x7fffffffL)

    /** Una stazione come elemento di coda. [Song.resolvedFromFile] la tiene fuori da cronologia, conteggi e scrobbling. */
    fun song(id: Long): Song? = stations().firstOrNull { id(it) == id }?.let {
        UnindexedSong(Uri.parse(it.url), id, it.url, it.name, 0L, 0L, context.getString(R.string.station_label), Stations.host(it.url))
            .also(songs::register)
    }
}
