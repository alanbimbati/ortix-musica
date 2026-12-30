// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica.sync

import com.mardous.booming.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

enum class LinkState { NO_KEY, OK, OFF, WRONG_KEY, NEW_CERTIFICATE }

/** La situazione generale. [folders] è null finché non è stata letta. [at]: ultimo controllo; [good]: ultima risposta di Syncthing. */
data class Overview(
    val link: LinkState = LinkState.NO_KEY,
    val folders: List<FolderSync>? = null,
    val checking: Boolean = true,
    val at: Long? = null,
    val good: Long? = null,
)

/**
 * L'unico punto da cui l'app chiede lo stato di Syncthing. Lavora solo mentre [watch] è attivo, cioè ad app aperta: aspetta gli eventi
 * di Syncthing con una sola connessione, ricontrolla le cartelle quando cambiano e legge i singoli brani a gruppi, prima quelli
 * sullo schermo.
 */
class SyncMonitor(
    private val library: () -> List<MusicFolder>,
    /** Null senza chiave. Qui si potrà provare prima un'altra fonte. */
    private val open: () -> SyncSource?,
    private val archive: Confirmations,
    /** File scritti o cancellati da Syncthing, da far notare ad Android. */
    private val arrived: (List<String>) -> Unit = {},
    private val clock: () -> Long = System::currentTimeMillis,
    /** Respiro minimo fra due controlli, in millisecondi. */
    private val pace: Long = 2_500,
) {
    private val _overview = MutableStateFlow(Overview())
    val overview: StateFlow<Overview> get() = _overview
    private val _version = MutableStateFlow(0)
    /** Cambia quando le icone già disegnate possono essere vecchie. */
    val version: StateFlow<Int> get() = _version

    private val results = ConcurrentHashMap<String, SongSync>()
    private val valid = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var epoch = 0
    @Volatile private var files: Map<String, MusicFile> = emptyMap()
    @Volatile private var folders: List<MusicFolder> = emptyList()
    @Volatile private var source: SyncSource? = null
    @Volatile private var ready = false
    /** Cartelle, con il percorso intero, in cui stanno arrivando dei brani. */
    @Volatile private var arrivals: Set<String> = emptySet()
    @Volatile private var dirtyLibrary = true
    @Volatile private var dirtyLink = true
    private var stoppedAt = 0L

    private val visible = LinkedHashSet<String>()
    private val later = LinkedHashSet<String>()
    private val wanted = Channel<Unit>(Channel.CONFLATED)
    private val news = Channel<Unit>(Channel.CONFLATED)
    private val redraw = Channel<Unit>(Channel.CONFLATED)

    /** La libreria è cambiata. */
    fun libraryChanged() { dirtyLibrary = true; news.trySend(Unit) }

    /** La chiave è cambiata, oppure l'utente vuole ricontrollare tutto. */
    fun recheck() {
        dirtyLink = true; dirtyLibrary = true
        _overview.update { it.copy(checking = true) }
        news.trySend(Unit)
    }

    /**
     * Lo stato dei brani, da ciò che si sa già. Quello che manca viene chiesto e [version] avvisa quando c'è.
     * Null per i brani di cui non si sa ancora niente. Si può chiamare dal filo principale.
     */
    fun songs(paths: List<String>): List<SongSync?> {
        if (ready && source != null) {
            val todo = paths.filter { it !in valid }
            if (todo.isNotEmpty()) {
                synchronized(visible) { if (paths.size == 1) { visible -= todo[0]; visible += todo[0] } else later += todo }
                wanted.trySend(Unit)
            }
        }
        return paths.map { path -> if (_overview.value.let { it.folders == null || it.link == LinkState.OK }) results[path] else blind(path) }
    }

    fun song(path: String) = songs(listOf(path))[0]

    /** I brani che Android conosce dentro [folder], sottocartelle comprese. */
    fun under(folder: String): List<String> = "$folder/".let { f -> files.keys.filter { it.startsWith(f) } }

    /** True se in [folder], o accanto a questi brani, deve ancora arrivare qualcosa. */
    fun arriving(paths: List<String>, folder: String? = null): Boolean {
        val dirs = arrivals
        if (dirs.isEmpty()) return false
        return if (folder != null) dirs.any { it == folder || it.startsWith("$folder/") } else paths.any { it.substringBeforeLast('/') in dirs }
    }

    /** Senza chiave, o con Syncthing spento, di un brano non si può dire niente. */
    private fun blind(path: String): SongSync? = when (_overview.value.takeIf { it.folders != null }?.link) {
        LinkState.NO_KEY -> SongSync(SongState.UNKNOWN, Msg(R.string.sy_why_no_key), at = 0)
        LinkState.OFF -> SongSync(SongState.UNKNOWN, Msg(R.string.sy_why_off), SyncthingSource.remembered(archive, path))
        LinkState.WRONG_KEY -> SongSync(SongState.UNKNOWN, Msg(R.string.st_wrong_key), SyncthingSource.remembered(archive, path))
        LinkState.NEW_CERTIFICATE -> SongSync(SongState.UNKNOWN, Msg(R.string.st_new_certificate), SyncthingSource.remembered(archive, path))
        LinkState.OK, null -> results[path]
    }

    /** Stato riletto adesso, per la finestra dei dettagli. */
    suspend fun fresh(path: String): SongSync? = withContext(Dispatchers.IO) {
        val s = source.takeIf { ready } ?: return@withContext blind(path)
        val file = files[path] ?: return@withContext SongSync(SongState.UNKNOWN, Msg(R.string.sy_why_unseen), at = clock())
        try { s.song(file).also { results[path] = it; redraw.trySend(Unit) } } catch (_: IOException) { news.trySend(Unit); results[path] ?: blind(path) }
    }

    /** Lo stato, letto adesso, di una cartella fuori dalla libreria. */
    suspend fun folder(folder: MusicFolder): FolderSync = withContext(Dispatchers.IO) {
        fun off(e: Exception) = FolderSync(folder, Syncthing.failed(folder.signals, e))
        val s = source.takeIf { ready }
        when {
            s != null -> try { s.folder(folder) } catch (e: IOException) { off(e) }
            _overview.value.link == LinkState.NO_KEY -> FolderSync(folder, Syncthing.check(folder.signals, folder.path, folder.files, null))
            _overview.value.link == LinkState.WRONG_KEY -> off(WrongKey())
            _overview.value.link == LinkState.NEW_CERTIFICATE -> off(NewCertificate())
            else -> off(IOException())
        }
    }

    /** Da tenere attivo solo mentre l'app è sullo schermo. Finisce quando viene annullato, e allora non resta nessuna connessione. */
    suspend fun watch(): Unit = coroutineScope {
        // Dopo una pausa lunga una vecchia spunta non deve comparire nemmeno per un istante.
        if (clock() - stoppedAt > 60_000) forget()
        var poller: Job? = null
        launch(start = CoroutineStart.UNDISPATCHED) { try { awaitCancellation() } finally { stoppedAt = clock(); ready = false; source?.pause() } }
        launch { read() }
        launch { while (isActive) { redraw.receive(); _version.update { it + 1 }; delay(150) } }
        dirtyLibrary = true
        while (isActive) {
            val wait = round { poller?.cancel(); poller = it?.let { s -> listen(s) } }
            withTimeoutOrNull(wait) { news.receive() }
            delay(if (_overview.value.folders.orEmpty().any { it.view.state == StState.SYNCING }) pace * 2 else pace)
        }
    }

    private fun forget() { results.clear(); valid.clear(); redraw.trySend(Unit) }

    private fun CoroutineScope.listen(s: SyncSource) = launch(Dispatchers.IO) {
        try {
            while (isActive) apply(s.await())
        } catch (_: IOException) { if (isActive) { ready = false; news.trySend(Unit) } }
    }

    private fun apply(c: Change, tell: Boolean = true) {
        if (c.everything) { epoch++; valid.clear() } else if (c.paths.isNotEmpty()) { epoch++; valid.removeAll(c.paths) }
        if (c.arrived.isNotEmpty()) arrived(c.arrived)
        if (c.everything || c.paths.isNotEmpty()) redraw.trySend(Unit)
        if (tell && (c.everything || c.paths.isNotEmpty() || c.other)) news.trySend(Unit)
    }

    /** Un controllo delle cartelle. Dice quanto aspettare, al massimo, prima del prossimo. */
    private suspend fun round(listen: (SyncSource?) -> Unit): Long = withContext(Dispatchers.IO) {
        if (dirtyLibrary) {
            dirtyLibrary = false
            folders = library()
            val new = HashMap<String, MusicFile>()
            for (f in folders) for (x in f.files) "${f.path}/${x.path}".let { new[it] = MusicFile(it, x.size, x.modified) }
            for ((path, f) in new) files[path].let { if (it == null || it.size != f.size || it.modified != f.modified) valid -= path }
            files = new
            redraw.trySend(Unit)
        }
        if (dirtyLink) {
            dirtyLink = false; ready = false
            listen(null); source?.pause()
            // Letto qui, così il filo principale trova le conferme già in memoria.
            archive.of("")
            source = open()
            forget()
        }
        val s = source
        if (s == null) {
            _overview.value = Overview(LinkState.NO_KEY, folders.map { FolderSync(it, Syncthing.check(it.signals, it.path, it.files, null)) }, false, clock())
            redraw.trySend(Unit)
            return@withContext Long.MAX_VALUE / 2
        }
        try {
            if (!ready) {
                apply(s.resume(), tell = false)
                ready = true
                redraw.trySend(Unit)
                listen(s)
            }
            if (s is SyncthingSource) s.conflicts = files.keys.mapNotNull { p -> SongJudge.original(p.substringAfterLast('/'))?.let { p.substringBeforeLast('/') + "/" + it } }.toSet()
            val done = ArrayList<FolderSync>()
            for (f in folders) {
                done += s.folder(f)
                // La prima volta le cartelle compaiono una alla volta: con tanti brani il giro dura qualche secondo.
                if (_overview.value.folders == null || _overview.value.folders!!.size < done.size) _overview.value = _overview.value.copy(link = LinkState.OK, folders = done.toList(), checking = true)
            }
            val all = s.arriving(folders) + done
            arrivals = all.flatMapTo(HashSet()) { f -> f.incoming.map { "${f.folder.path}/${it.first}".substringBeforeLast('/') } }
            _overview.value = clock().let { Overview(LinkState.OK, all, false, it, it) }
            wanted.trySend(Unit); redraw.trySend(Unit)
            60_000
        } catch (e: Exception) {
            if (e !is IOException && e !is org.json.JSONException) throw e
            ready = false; listen(null); s.pause()
            if (!isActive) return@withContext 0
            valid.clear(); results.clear(); epoch++; arrivals = emptySet()
            val link = when (e) { is WrongKey -> LinkState.WRONG_KEY; is NewCertificate -> LinkState.NEW_CERTIFICATE; else -> LinkState.OFF }
            _overview.update { o -> Overview(link, folders.map { FolderSync(it, Syncthing.failed(it.signals, e)) }, false, clock(), o.good) }
            redraw.trySend(Unit)
            // Una chiave rifiutata non migliora da sola: riprovare sarebbe solo insistere.
            if (link == LinkState.OFF) 15_000 else Long.MAX_VALUE / 2
        }
    }

    private suspend fun read() = coroutineScope {
        while (isActive) {
            wanted.receive()
            while (ready) {
                val batch = take()
                if (batch.isEmpty()) break
                val s = source ?: break
                val before = epoch
                val ok = batch.chunked(batch.size / 3 + 1).map { part ->
                    async(Dispatchers.IO) {
                        try {
                            for (p in part) {
                                val f = files[p]
                                results[p] = if (f == null) SongSync(SongState.UNKNOWN, Msg(R.string.sy_why_unseen), at = clock()) else s.song(f)
                                if (before == epoch) valid += p
                            }
                            true
                        } catch (e: Exception) { if (e is IOException || e is org.json.JSONException) false else throw e }
                    }
                }.awaitAll().all { it }
                redraw.trySend(Unit)
                if (!ok) { news.trySend(Unit); break }
            }
        }
    }

    /** I prossimi brani: prima quelli chiesti per ultimi, che sono quelli ancora sullo schermo. */
    private fun take(): List<String> = synchronized(visible) {
        while (true) {
            val from = if (visible.isNotEmpty()) visible else later
            if (from.isEmpty()) break
            val batch = if (from === visible) from.toList().takeLast(BATCH) else from.take(BATCH)
            from -= batch.toSet()
            batch.filter { it !in valid }.let { if (it.isNotEmpty()) return it }
        }
        emptyList()
    }

    private companion object { const val BATCH = 30 }
}
