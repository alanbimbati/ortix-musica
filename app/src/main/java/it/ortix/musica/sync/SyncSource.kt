// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica.sync

import com.mardous.booming.R
import org.json.JSONObject
import java.util.Optional
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

/** Un altro dispositivo che condivide la cartella. [lastSeen] in millisecondi, null se mai collegato. */
class Peer(val name: String, val connected: Boolean, val lastSeen: Long?)

/** Tutto ciò che si mostra di una cartella di musica. */
class FolderSync(
    val folder: MusicFolder,
    val view: StView,
    val peers: List<Peer> = emptyList(),
    /** Nome e momento dell'ultimo file ricevuto o cancellato da Syncthing. */
    val last: Pair<String, Long>? = null,
    /** Brani che devono ancora arrivare: percorso dentro la cartella e dimensione. */
    val incoming: List<Pair<String, Long>> = emptyList(),
    /** Elementi di ogni tipo che mancano qui, copertine e cancellazioni comprese. */
    val missingHere: Int = 0,
    val errors: Map<String, String> = emptyMap(),
    val paused: Boolean = false,
) {
    val conflicts: Int = folder.files.count { SongJudge.original(it.path.substringAfterLast('/')) != null }
    val incomingBytes: Long get() = incoming.sumOf { it.second }
    /** Il segnale basta solo finché Syncthing non risponde: se dice di non avere la cartella, il segnale è rimasto da prima. */
    val linked: Boolean get() = view.marker && !view.confirmed || view.state != StState.NONE && view.state != StState.OFF
}

/**
 * Che cosa è cambiato. [everything]: ogni stato già letto va richiesto. [paths]: solo questi brani.
 * [arrived]: file appena scritti o cancellati da Syncthing, che Android potrebbe non aver ancora notato. [other]: è cambiato
 * qualcosa che riguarda le cartelle, non i singoli brani.
 */
class Change(val everything: Boolean = false, val paths: Set<String> = emptySet(), val arrived: List<String> = emptyList(), val other: Boolean = false)

/**
 * Da dove arriva lo stato. Oggi è Syncthing con la sua chiave ([SyncthingSource]); un'altra fonte, per esempio Ortix File,
 * si aggiunge realizzando questa interfaccia e provandola per prima in [SyncMonitor]. Le chiamate bloccano: vanno fatte fuori dal
 * filo principale. Se la fonte non risponde lanciano IOException.
 */
interface SyncSource {
    /** Ripartendo dopo [pause]: true se nel frattempo può essere cambiato qualcosa. */
    fun resume(): Change
    fun folder(folder: MusicFolder): FolderSync
    /** Cartelle con musica in arrivo, ma dove non c'è ancora nessun brano. */
    fun arriving(known: List<MusicFolder>): List<FolderSync>
    /** Lo stato di un brano. [MusicFile.path] è il percorso intero. */
    fun song(file: MusicFile): SongSync
    /** Aspetta un cambiamento, al massimo mezzo minuto. */
    fun await(): Change
    /** Interrompe tutto, anche un'attesa in corso. */
    fun pause()
}

/** Le conferme già ricevute, con il loro momento. */
interface Confirmations {
    class Saved(val device: String, val name: String, val confirmation: Confirmation)
    fun of(path: String): List<Saved>
    fun save(path: String, device: String, name: String, version: String, at: Long)
    fun forget(path: String, device: String)
    fun clear()
}

/** Legge da Syncthing e ricorda le risposte finché un evento non le smentisce. */
class SyncthingSource(link: StLink, private val archive: Confirmations, private val clock: () -> Long = System::currentTimeMillis) : SyncSource, StReads {
    private val client = StClient(link)
    private class Config(val me: String, val folders: List<JSONObject>, val names: Map<String, String>, val paused: Set<String>, val version: String)

    private val facts = ConcurrentHashMap<String, Optional<Any>>()
    private val index = ConcurrentHashMap<String, Optional<IndexInfo>>()
    private var since = -1L
    private var started = ""

    @Volatile private var generation = 0

    /** Una risposta partita prima di un evento può essere già vecchia: si usa, ma non si ricorda. */
    private fun <T : Any> memo(map: ConcurrentHashMap<String, Optional<T>>, key: String, load: () -> T?): T? {
        map[key]?.let { return it.orElse(null) }
        val before = generation
        val value = load()
        if (before == generation) map[key] = Optional.ofNullable(value)
        return value
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T : Any> fact(key: String, load: () -> T?): T? = memo(facts, key, load) as T?
    private fun config() = fact("config") {
        val devices = client.deviceList()
        Config(client.me(), client.folders(), client.devices(), devices.filter { it.optBoolean("paused") }.map { it.getString("deviceID") }.toSet(), client.version())
    }!!

    override fun me() = config().me
    override fun folders() = config().folders
    override fun devices() = config().names
    override fun version() = config().version
    override fun connected() = fact("connected") { client.connected() }!!
    override fun status(folder: String) = fact("$folder|status") { client.status(folder) }!!
    override fun completion(folder: String, device: String) = fact("$folder|completion|$device") { client.completion(folder, device) }
    override fun index(folder: String, path: String): IndexInfo? = memo(index, "$folder|$path") { client.index(folder, path) }
    private fun lastSeen() = fact("seen") { client.lastSeen() }!!
    private fun errors(folder: String) = fact("$folder|errors") { client.errors(folder) }!!
    private fun missing(folder: String, device: String) = fact("$folder|missing|$device") { client.missing(folder, device) }!!
    private fun rules(folder: String) = fact("$folder|ignores") { IgnoreRules(client.ignores(folder)) }!!

    override fun prepare(folder: String, paths: List<String>) {
        val todo = paths.filter { !index.containsKey("$folder|$it") }
        if (todo.size < 20) return
        val pool = Executors.newFixedThreadPool(PARALLEL)
        try {
            pool.invokeAll(todo.chunked(todo.size / PARALLEL + 1).map { part -> Callable { part.forEach { index(folder, it) } } }).forEach { it.get() }
        } catch (e: ExecutionException) { throw e.cause ?: e } finally { pool.shutdownNow() }
    }

    override fun resume(): Change {
        client.resume()
        val start = client.started()
        if (since < 0 || start != started) {
            // Prima ci si mette in ascolto, poi si legge: così niente può cambiare di nascosto fra le due cose.
            since = client.events(0, 1, last = true).lastOrNull()?.optLong("id") ?: 0
            started = start
            generation++
            facts.clear(); index.clear()
            return Change(everything = true)
        }
        return read(client.events(since, 0)).also { generation++; facts.clear() }
    }

    override fun await(): Change = read(client.events(since, 30))

    private fun read(events: List<JSONObject>): Change {
        if (events.isEmpty()) return Change()
        // Syncthing ricorda solo gli ultimi eventi: se ne manca qualcuno, si ricomincia.
        var all = events.first().optLong("id") != since + 1 && since > 0
        since = events.last().optLong("id")
        val roots = config().folders.associate { it.getString("id") to root(it) }
        generation++
        val paths = HashSet<String>()
        val arrived = ArrayList<String>()
        fun drop(folder: String, file: String) { index.remove("$folder|$file"); roots[folder]?.let { paths += "$it/$file" } }
        for (e in events) {
            val d = e.optJSONObject("data") ?: JSONObject()
            val folder = d.optString("folder")
            when (e.optString("type")) {
                "StateChanged" -> Unit
                "LocalIndexUpdated" -> d.optJSONArray("filenames")?.let { a -> for (i in 0 until a.length()) drop(folder, a.optString(i)) } ?: run { all = true }
                "ItemFinished" -> {
                    drop(folder, d.optString("item"))
                    if (d.isNull("error") && d.optString("type") == "file") roots[folder]?.let { arrived += "$it/${d.optString("item")}" }
                }
                else -> all = true
            }
        }
        facts.clear()
        if (all) index.clear()
        return Change(all, paths, arrived, other = true)
    }

    override fun pause() = client.pause()

    override fun folder(folder: MusicFolder): FolderSync {
        val view = Syncthing.ask(this, folder.signals, folder.path, folder.files, clock())
        val (f, inside) = Syncthing.match(folders(), folder.path, folder.signals.marker?.folderId) ?: return FolderSync(folder, view)
        return describe(folder, view, f, inside)
    }

    private fun describe(folder: MusicFolder, view: StView, f: JSONObject, inside: String): FolderSync {
        val id = f.getString("id")
        val connected = connected()
        val peers = others(f).map { Peer(devices()[it] ?: it.take(7), it in connected, lastSeen()[it]) }
        if (f.optBoolean("paused")) return FolderSync(folder, view, peers, paused = true)
        val missing = status(id).optInt("needTotalItems")
        val incoming = if (missing == 0) emptyList() else incoming(id).filter { it.first.startsWith(inside) }.map { it.first.removePrefix(inside) to it.second }
        val last = fact("last") { client.lastFiles() }!![id]
        return FolderSync(folder, view, peers, last, incoming, missing, errors(id).filterKeys { it.startsWith(inside) })
    }

    private fun incoming(id: String) = fact("$id|incoming") { client.incoming(id).filter { isAudio(it.first) } }!!

    override fun arriving(known: List<MusicFolder>): List<FolderSync> {
        val seen = known.mapNotNull { Syncthing.match(folders(), it.path, it.signals.marker?.folderId)?.first?.optString("id") }.toSet()
        return folders().filter { it.getString("id") !in seen && !it.optBoolean("paused") }.mapNotNull { f ->
            val id = f.getString("id")
            if (status(id).optInt("needTotalItems") == 0 || incoming(id).isEmpty()) return@mapNotNull null
            val folder = MusicFolder(root(f), Signals(Marker(id)), emptyList())
            describe(folder, Syncthing.ask(this, folder.signals, folder.path, emptyList(), clock()), f, "")
        }
    }

    private fun others(f: JSONObject) = f.optJSONArray("devices").objects().map { it.getString("deviceID") } - me()

    override fun song(file: MusicFile): SongSync {
        val now = clock()
        val (f, inside) = Syncthing.match(folders(), file.path.substringBeforeLast('/'), null) ?: return SongSync(SongState.OUTSIDE, Msg(R.string.sy_why_outside), at = now)
        val id = f.getString("id")
        val name = f.optString("label").ifEmpty { id }
        if (f.optBoolean("paused")) return SongSync(SongState.UNKNOWN, Msg(R.string.sy_why_paused), remembered(file.path), name, now)
        val path = inside + file.path.substringAfterLast('/')
        val info = index(id, path)
        val connected = connected()
        val others = others(f).map { d ->
            val c = completion(id, d)
            DeviceFacts(d, devices()[d] ?: d.take(7), d in connected, d in config().paused, c?.optString("remoteState"), c != null && c.optLong("sequence", 1) > 0)
        }
        val reliable = Syncthing.reliable(version())
        val saved = archive.of(file.path).associateBy { it.device }
        val result = SongJudge.judge(
            file, path, info, name, f.optString("type").startsWith("receive"), others, reliable,
            excluded = info == null && rules(id).matches(path), error = errors(id)[path], hasConflictCopy = file.path in conflicts, now = now,
            needed = { d ->
                val c = completion(id, d.id)
                when {
                    c == null -> null
                    c.optInt("needItems") + c.optInt("needDeletes") == 0 -> false
                    else -> missing(id, d.id).let { if (path in it) true else if (it.size >= StClient.NEED) null else false }
                }
            },
            confirmation = { saved[it.id]?.confirmation },
        )
        if (reliable && info != null) for (d in others) when {
            d.id in info.available -> if (result.devices.any { it.name == d.name && it.has == Has.NOW }) archive.save(file.path, d.id, d.name, info.local.version, now)
            // Collegato, cartella attiva, ma non dice più di averlo: la vecchia conferma non vale.
            d.connected && d.remoteState == "valid" && d.id in saved -> archive.forget(file.path, d.id)
        }
        return result
    }

    /** Le ultime conferme, da mostrare quando adesso non si può chiedere. */
    private fun remembered(path: String) = remembered(archive, path)

    /** I brani di cui esiste anche una copia in conflitto. Lo aggiorna chi conosce la libreria. */
    @Volatile var conflicts: Set<String> = emptySet()

    companion object {
        private const val PARALLEL = 3
        private val AUDIO = setOf("mp3", "flac", "m4a", "m4b", "aac", "ogg", "oga", "opus", "wav", "wma", "aif", "aiff", "ape", "mpc", "mka", "wv", "dsf", "dff")
        fun isAudio(name: String) = name.substringAfterLast('.', "").lowercase() in AUDIO

        /** Su Android `~` è la memoria interna. */
        fun root(f: JSONObject): String = Syncthing.normal(f.optString("path").let { if (it == "~" || it.startsWith("~/")) "/storage/emulated/0" + it.drop(1) else it })

        fun remembered(archive: Confirmations, path: String) = archive.of(path).map { DeviceHas(it.name, Has.LAST_TIME, it.confirmation.at) }
    }
}
