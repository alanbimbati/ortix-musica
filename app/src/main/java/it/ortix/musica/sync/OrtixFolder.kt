// Ortix Musica, GPL-3.0-or-later. La cartella predefinita dei dati di Musica in Ortix: storico degli ascolti e podcast.
package it.ortix.musica.sync

import android.app.Activity
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.edit
import com.mardous.booming.data.repository.RealSongRepository
import it.ortix.centro.CentroOrtix
import it.ortix.musica.ascolti.Ascolti
import it.ortix.musica.podcast.Podcasts
import it.ortix.musica.podcast.Sync
import it.ortix.musica.podcast.SyncFolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * `Ortix/Musica`, oppure la cartella di Musica arrivata da un altro dispositivo. I dati privati dell'app restano sempre la fonte:
 * nella cartella se ne scrive una copia, che si rilegge prima di dire che è fatta.
 */
object OrtixFolder {
    /** Una cartella da proporre. [other]: c'è già roba di un altro dispositivo. [given]: Ortix l'ha già assegnata, basta usarla. */
    data class Offer(val path: String, val other: Boolean, val given: Boolean)

    /** Com'è finita la copia. [missing]: eventi dello storico scritti ma non ritrovati, null se la cartella non si è lasciata usare. */
    data class Done(val path: String, val plays: Int, val missing: Int?, val podcasts: Boolean) {
        val verified get() = missing == 0 && podcasts
    }

    private const val REFUSED = "cartella_non_ora"
    private const val ASKED = "cartella_chiesta"
    private const val BEFORE = "cartella_di_prima"
    private const val WANTED = "cartella_per"

    /** Chi l'ha chiesta con un tasto suo la vuole anche se prima aveva scelto altro. */
    enum class For { HISTORY, PODCASTS }

    /** L'esito dell'ultima conferma, finché non lo si chiude. */
    val done = MutableStateFlow<Done?>(null)

    @Suppress("DEPRECATION")
    val storage: File get() = Environment.getExternalStorageDirectory()

    private fun prefs(context: Context) = context.getSharedPreferences("ortix_cartelle", Context.MODE_PRIVATE)

    fun default(storage: File) = File(storage, "Ortix/Musica")

    /**
     * Le cartelle di Musica arrivate da altri dispositivi. Ortix le mette in `Ortix/Musica di <telefono>` e non le assegna:
     * si riconoscono dal nome e da ciò che c'è dentro. Android lascia vedere le cartelle anche senza vedere i file.
     */
    fun arrived(storage: File): List<File> = File(storage, "Ortix").listFiles().orEmpty().filter { dir ->
        (dir.name.startsWith("Musica di ") || dir.name == "Ortix Musica" || dir.name.startsWith("Ortix Musica di ")) &&
            (File(dir, Ascolti.SUBFOLDER).isDirectory || File(dir, SyncFolder.ROOT).isDirectory)
    }.sortedBy { it.name }

    /** Quella da chiedere: se i dati di un altro dispositivo sono già qui si parte da lì, non da una vuota. */
    fun suggested(storage: File): File = arrived(storage).firstOrNull() ?: default(storage)

    /**
     * Che cosa proporre. Codice puro, salvo guardare le cartelle.
     *
     * @param assigned la cartella che Ortix ha già dato a Musica, o null.
     * @param decided vero se per lo storico o per i podcast si è già scelto, anche di non usare una cartella.
     */
    fun offer(assigned: String?, decided: Boolean, refused: Set<String>, storage: File): Offer? {
        val default = default(storage).path
        val arrived = arrived(storage).map { it.path }
        fun other(path: String) = Offer(path, path in arrived, path == assigned)
        val offer = when {
            assigned == null -> if (decided) null else other(suggested(storage).path)
            // Scelta in Ortix, ma qui non ancora usata. `Music` e ogni altra cartella restano come sono.
            !decided -> other(assigned).takeIf { assigned == default || assigned in arrived }
            // I due telefoni avevano ciascuno la sua: quella arrivata dopo si propone al posto di quella vuota o solo di qui.
            assigned == default -> arrived.firstOrNull { it !in refused }?.let(::other)
            else -> null
        }
        return offer?.takeIf { it.path !in refused }
    }

    /** Null se non c'è niente da proporre, o se Ortix non c'è o non risponde. Legge Ortix: fuori dal thread principale. */
    fun offer(context: Context): Offer? {
        val centro = CentroOrtix(context)
        val state = centro.stato()
        if (!state.disponibile) return null
        val decided = Ascolti.get(context).decided || Sync.folder() != null
        return offer(state.percorso.takeIf { state.assegnata }, decided, refused(context), storage)
    }

    private fun refused(context: Context) = prefs(context).getStringSet(REFUSED, null).orEmpty()

    fun refuse(context: Context, path: String) = prefs(context).edit { putStringSet(REFUSED, refused(context) + path) }

    /** Apre la conferma in Ortix. Il seguito è in [resumed], anche se intanto Android chiude l'app. Falso se Ortix non si apre. */
    suspend fun ask(activity: Activity, path: String, wanted: For? = null): Boolean {
        val centro = CentroOrtix(activity)
        val before = withContext(Dispatchers.IO) { centro.stato().percorso }
        prefs(activity).edit(commit = true) { putString(ASKED, path); putString(BEFORE, before); putString(WANTED, wanted?.name) }
        val open = centro.richiediCartella(activity, path)
        if (!open) prefs(activity).edit { remove(ASKED) }
        return open
    }

    /** Tornando in Musica: se in Ortix si è confermato, la cartella si usa senza un altro tocco. */
    fun resumed(context: Context) {
        val app = context.applicationContext
        if (!prefs(app).contains(ASKED)) return
        Podcasts.scope.launch {
            val state = CentroOrtix(app).stato()
            // Ortix non risponde in questo momento: si guarda la prossima volta.
            if (!state.disponibile) return@launch
            synchronized(this@OrtixFolder) {
                if (!prefs(app).contains(ASKED)) return@launch
                prefs(app).edit(commit = true) { remove(ASKED) }
            }
            val wanted = prefs(app).getString(WANTED, null)?.let(For::valueOf)
            if (confirmed(prefs(app).getString(BEFORE, null), state.percorso)) adopt(app, wanted)
        }
    }

    /** Senza conferma l'assegnazione è quella di prima. */
    fun confirmed(before: String?, now: String?) = now != null && now != before

    /** Storico e podcast passano alla cartella assegnata, tranne ciò che ne ha già una scelta a mano. */
    suspend fun adopt(context: Context, wanted: For? = null): Done? = withContext(Dispatchers.IO) {
        val centro = CentroOrtix(context)
        val state = centro.stato()
        val access = state.takeIf { it.disponibile && it.assegnata }?.let(centro::accesso) ?: return@withContext null
        val ascolti = Ascolti.get(context)
        val missing = if (wanted == For.HISTORY || !ascolti.decided || ascolti.folder == Ascolti.Folder.ORTIX) ascolti.moveToOrtix() else 0
        val mine = wanted == For.PODCASTS || Sync.folder() == null || Podcasts.fromOrtix
        if (mine) {
            val directory = access.cartella
            if (directory != null) Podcasts.directory = directory.path else Podcasts.tree = access.uri
            // La domanda sugli indirizzi privati è già stata fatta, prima di aprire Ortix.
            Podcasts.sync = true
        }
        val podcasts = !mine || runCatching { Sync.now(); Sync.backup(); Sync.verified() }.getOrDefault(false)
        Podcasts.changed()
        Done(state.percorso.orEmpty(), ascolti.store.plays().size, missing, podcasts).also { done.value = it }
    }

    /**
     * Chiede a Ortix di condividere una cartella di musica: con chi, lo si decide lì. Quella che Ortix ha dato a Musica si
     * condivide con il suo nome, senza un titolo.
     */
    suspend fun share(activity: Activity, path: String): Boolean {
        val centro = CentroOrtix(activity)
        val own = withContext(Dispatchers.IO) { centro.stato().percorso }
        return if (own == path) centro.richiediCondivisione(activity)
        else centro.richiediCondivisioneCartella(activity, path, CentroOrtix.ALBUM_MUSICA, path.substringAfterLast('/'))
    }

    /** La cartella più interna che contiene tutti i [paths]. */
    fun common(paths: List<String>): String? = paths.map { it.substringBeforeLast('/').split('/') }
        .reduceOrNull { a, b -> a.zip(b).takeWhile { (x, y) -> x == y }.map { it.first } }?.joinToString("/")?.ifEmpty { null }

    /** La cartella di un album, se dentro non c'è altra musica: condividerla non deve dare via altro. */
    fun ofAlbum(context: Context, paths: List<String>): String? {
        val folder = common(paths) ?: return null
        val all = context.contentResolver.query(
            RealSongRepository.getAudioContentUri(), arrayOf(MediaStore.Audio.AudioColumns.DATA), null, null, null
        )?.use { c -> ArrayList<String>().apply { while (c.moveToNext()) c.getString(0)?.let { add(it) } } } ?: return null
        return folder.takeIf { (all.filter { it.startsWith("$folder/") } - paths.toSet()).isEmpty() }
    }
}
