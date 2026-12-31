// Ortix Musica, GPL-3.0-or-later. Le regole di scrittura e unione sono quelle di ortix/OrtixStore.kt di Ortix Scrobbler.
package it.ortix.musica.ascolti

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import kotlin.math.abs

data class NewListen(
    val ts: Long,
    val artist: String,
    val track: String,
    val album: String? = null,
    val albumArtist: String? = null,
    val durationMs: Long? = null,
    /** l'altra app che suonava; null se è stata Musica */
    val app: String? = null,
)

/** Che cosa cambierebbe un'importazione, prima di farla. */
data class ImportPreview(
    val events: List<OrtixEvent>,
    /** ascolti in più rispetto a ora (negativo se le cancellazioni importate ne tolgono) */
    val plays: Int,
    val alreadyPresent: Int,
    val from: Long?,
    val to: Long?,
)

/**
 * Lo storico degli ascolti, tutto in file di testo nella memoria privata dell'app: un evento JSON per riga.
 *
 * `miei/` contiene ciò che è nato qui (ascolti, correzioni, importazioni) ed è ciò che si scrive nella cartella condivisa;
 * `altri.jsonl` ciò che è arrivato da fuori. Lo stesso evento ha lo stesso id e conta una volta sola, perciò
 * registrare, sincronizzare e importare due volte non crea doppioni. Non c'è un database da migrare.
 */
class ListenStore(
    private val dir: File,
    private val defaultName: String,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val own = File(dir, "miei")
    private val others = File(dir, "altri.jsonl")

    private val events = LinkedHashMap<String, OrtixEvent>()
    private var loaded = false
    private var maxHlc = 0L
    private var playsCache: List<Play>? = null

    /** Di un file della cartella condivisa: dimensione e data, id e righe illeggibili già letti. */
    private class Seen(val file: FolderFile, val ids: Set<String>, val bad: Int)

    private val seen = HashMap<String, Seen>()

    /** Cambia a ogni modifica dello storico. */
    @Volatile var revision = 0
        private set

    /** Righe illeggibili incontrate nella cartella condivisa. */
    val badLines: Int
        @Synchronized get() = seen.values.sumOf { it.bad }

    private fun load() {
        if (loaded) return
        own.mkdirs()
        (own.listFiles().orEmpty().filter { OrtixEvent.isEventFile(it.name) }.sortedBy { it.name } + others)
            .filter { it.isFile }
            .forEach { file -> parse(file.readBytes()).first.forEach(::keep) }
        loaded = true
    }

    private fun keep(e: OrtixEvent): Boolean {
        if (events.putIfAbsent(e.id, e) != null) return false
        maxHlc = maxOf(maxHlc, e.hlc)
        playsCache = null
        revision++
        return true
    }

    /** Casuale, creato al primo uso, mai copiato altrove: [dir] sta fuori dai backup. */
    @Synchronized
    fun deviceId(): String {
        val file = File(dir, "dispositivo")
        if (file.isFile) file.readText().trim().takeIf { it.length == 10 }?.let { return it }
        val id = UUID.randomUUID().toString().replace("-", "").take(10)
        dir.mkdirs()
        replace(file, id)
        load()
        write(listOf(deviceEvent(id, deviceName().ifBlank { id })))
        return id
    }

    fun deviceName(): String = File(dir, "nome").takeIf { it.isFile }?.readText()?.trim() ?: defaultName

    @Synchronized
    fun setDeviceName(name: String) {
        val clean = name.trim()
        if (clean.isEmpty() || clean == deviceName()) return
        val id = deviceId()
        replace(File(dir, "nome"), clean)
        write(listOf(deviceEvent(id, clean)))
    }

    private fun replace(file: File, text: String) {
        val tmp = File(file.path + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file)) throw IOException("Non riesco a scrivere ${file.name}")
    }

    private fun nextHlc(): Long {
        maxHlc = maxOf(now(), maxHlc + 1).coerceAtMost(OrtixEvent.MAX_TIME)
        return maxHlc
    }

    private fun deviceEvent(dev: String, name: String): OrtixEvent {
        val hlc = nextHlc()
        return OrtixEvent(id = OrtixEvent.eventId(OrtixEvent.DEVICE, dev, hlc, name), op = OrtixEvent.DEVICE, dev = dev, hlc = hlc, name = name)
    }

    /** In coda al file del mese, con scrittura forzata su disco. */
    private fun write(list: List<OrtixEvent>) {
        if (list.isEmpty()) return
        own.mkdirs()
        append(File(own, OrtixEvent.fileName(deviceId(), now())), list)
        list.forEach(::keep)
    }

    private fun append(file: File, list: List<OrtixEvent>) {
        // una scrittura interrotta: si chiude quella riga, per non incollarle la nostra
        val torn = file.isFile && file.length() > 0 && FileSyncFolder(file.parentFile!!).lastByte(file.name) != NEWLINE
        val text = list.joinToString("\n", prefix = if (torn) "\n" else "", postfix = "\n") { it.toLine() }
        FileOutputStream(file, true).use {
            it.write(text.toByteArray())
            it.fd.sync()
        }
    }

    /**
     * Falso se quell'ascolto c'era già. Due ascolti dello stesso brano sullo stesso telefono, iniziati a meno della soglia l'uno
     * dall'altro, non possono essere tutti e due validi: sono due sessioni che annunciano la stessa musica, e conta la prima.
     */
    @Synchronized
    fun record(listen: NewListen): Boolean {
        val dev = deviceId()
        load()
        val id = OrtixEvent.scrobbleId(dev, listen.ts, listen.artist, listen.track)
        if (id in events) return false
        val key = OrtixEvent.key(listen.artist, listen.track)
        val same = events.values.any {
            it.op == OrtixEvent.SCROBBLE && it.dev == dev &&
                    abs(it.ts!! - listen.ts) < minOf(ListenTracker.threshold(it.durationMs ?: 0), ListenTracker.threshold(listen.durationMs ?: 0)) &&
                    OrtixEvent.key(it.artist!!, it.track!!) == key
        }
        if (same) return false
        write(
            listOf(
                OrtixEvent(
                    id = id, op = OrtixEvent.SCROBBLE, dev = dev, hlc = nextHlc(), ts = listen.ts,
                    artist = listen.artist, track = listen.track,
                    album = listen.album?.ifBlank { null }, albumArtist = listen.albumArtist?.ifBlank { null },
                    durationMs = listen.durationMs?.takeIf { it > 0 }, app = listen.app ?: APP,
                )
            )
        )
        return true
    }

    @Synchronized
    fun edit(play: Play, artist: String, track: String, album: String?) {
        if (artist.isBlank() || track.isBlank()) return
        val dev = deviceId()
        load()
        val hlc = nextHlc()
        write(
            listOf(
                OrtixEvent(
                    id = OrtixEvent.eventId(OrtixEvent.EDIT, dev, hlc, play.id), op = OrtixEvent.EDIT, dev = dev, hlc = hlc,
                    artist = artist.trim(), track = track.trim(), album = album?.trim()?.ifEmpty { null },
                    albumArtist = play.albumArtist, refs = play.members,
                )
            )
        )
    }

    @Synchronized
    fun delete(play: Play) {
        val dev = deviceId()
        load()
        val hlc = nextHlc()
        write(listOf(OrtixEvent(id = OrtixEvent.eventId(OrtixEvent.DELETE, dev, hlc, play.id), op = OrtixEvent.DELETE, dev = dev, hlc = hlc, refs = play.members)))
    }

    @Synchronized
    fun setLoved(artist: String, track: String, loved: Boolean) {
        val dev = deviceId()
        load()
        if (loved == (OrtixEvent.key(artist, track) in loved())) return
        val op = if (loved) OrtixEvent.LOVE else OrtixEvent.UNLOVE
        val hlc = nextHlc()
        write(listOf(OrtixEvent(id = OrtixEvent.eventId(op, dev, hlc, OrtixEvent.key(artist, track)), op = op, dev = dev, hlc = hlc, artist = artist, track = track)))
    }

    @Synchronized
    fun plays(): List<Play> {
        load()
        return playsCache ?: OrtixMerge.plays(events.values).also { playsCache = it }
    }

    @Synchronized
    fun loved(): Set<String> {
        load()
        return OrtixMerge.loved(events.values)
    }

    /** Nome di ogni dispositivo che compare nello storico. */
    @Synchronized
    fun devices(): Map<String, String> {
        load()
        return events.values.filter { it.op == OrtixEvent.DEVICE }.sortedWith(OrtixMerge.latestLast).associate { it.dev to it.name!! }
    }

    /** Dimentica che cosa si è letto: da chiamare quando cambia la cartella. */
    @Synchronized
    fun folderChanged() {
        seen.clear()
    }

    /**
     * Legge la cartella condivisa e vi aggiunge, solo nei propri file, ciò che manca. Non cancella e non riscrive mai.
     * Ripeterla non cambia niente. Lancia [IOException] o [SecurityException] se la cartella non si può usare.
     */
    @Synchronized
    fun sync(folder: SyncFolder) {
        deviceId()
        load()
        val listed = folder.list().filter { OrtixEvent.isEventFile(it.name) }
        seen.keys.retainAll(listed.mapTo(HashSet()) { it.name })
        var failed: IOException? = null

        for (file in listed) {
            if (seen[file.name]?.file == file) continue
            val bytes = try {
                folder.read(file.name)
            } catch (e: IOException) {
                failed = e // forse lo stanno sostituendo: al prossimo giro
                continue
            }
            val (read, broken) = parse(bytes)
            val new = read.filterNot { it.id in events }.distinctBy { it.id }
            if (new.isNotEmpty()) {
                append(others, new)
                new.forEach(::keep)
            }
            seen[file.name] = Seen(file, read.mapTo(HashSet()) { it.id }, broken)
        }

        val inFolder = seen.values.flatMapTo(HashSet()) { it.ids }
        val sizes = listed.associate { it.name to it.size }
        own.listFiles().orEmpty().filter { OrtixEvent.isEventFile(it.name) }.forEach { file ->
            val missing = parse(file.readBytes()).first.filterNot { it.id in inFolder }
            if (missing.isEmpty()) return@forEach
            val torn = (sizes[file.name] ?: 0) > 0 && folder.lastByte(file.name) != NEWLINE
            val text = missing.joinToString("\n", prefix = if (torn) "\n" else "", postfix = "\n") { it.toLine() }
            folder.append(file.name, text.toByteArray())
            // La data e la dimensione restano quelle di prima: al prossimo giro si rilegge.
            val old = seen[file.name]
            seen[file.name] = Seen(old?.file ?: FolderFile(file.name, -1, -1), old?.ids.orEmpty() + missing.map { it.id }, old?.bad ?: 0)
        }
        failed?.let { throw it }
    }

    /** Rilegge la cartella da capo: quanti eventi nati qui non ci sono davvero. È la prova che la copia è riuscita. */
    @Synchronized
    fun missing(folder: SyncFolder): Int {
        load()
        val there = folder.list().filter { OrtixEvent.isEventFile(it.name) }
            .flatMapTo(HashSet()) { file -> parse(folder.read(file.name)).first.map { it.id } }
        return own.listFiles().orEmpty().filter { OrtixEvent.isEventFile(it.name) }
            .sumOf { file -> parse(file.readBytes()).first.count { it.id !in there } }
    }

    /** Quanti eventi nati qui la cartella non ha ancora, per ciò che si è letto finora. */
    @Synchronized
    fun pending(): Int {
        load()
        val inFolder = seen.values.flatMapTo(HashSet()) { it.ids }
        return own.listFiles().orEmpty().filter { OrtixEvent.isEventFile(it.name) }
            .sumOf { file -> parse(file.readBytes()).first.count { it.id !in inFolder } }
    }

    @Synchronized
    fun preview(incoming: List<OrtixEvent>): ImportPreview {
        load()
        val unique = incoming.distinctBy { it.id }
        val new = unique.filterNot { it.id in events }
        val times = new.mapNotNull { it.ts }
        return ImportPreview(
            events = new,
            plays = OrtixMerge.plays(events.values + new).size - plays().size,
            alreadyPresent = unique.size - new.size,
            from = times.minOrNull(),
            to = times.maxOrNull(),
        )
    }

    /** @return quanti eventi sono stati aggiunti */
    @Synchronized
    fun import(incoming: List<OrtixEvent>): Int {
        deviceId()
        val new = preview(incoming).events
        write(new)
        return new.size
    }

    /** Tutto lo storico, nel formato che si può reimportare. */
    @Synchronized
    fun export(): ByteArray {
        load()
        return events.values.sortedWith(OrtixMerge.latestLast).joinToString("") { it.toLine() + "\n" }.toByteArray()
    }

    companion object {
        const val APP = "it.ortix.musica"
        private const val NEWLINE = '\n'.code.toByte()

        /** Ciò che segue l'ultimo a capo è ancora in scrittura, o è stato troncato. */
        fun parse(bytes: ByteArray): Pair<List<OrtixEvent>, Int> {
            val end = bytes.lastIndexOf('\n'.code.toByte())
            if (end < 0) return emptyList<OrtixEvent>() to 0
            var bad = 0
            val events = bytes.decodeToString(0, end).removePrefix("\uFEFF").lineSequence()
                .filter { it.isNotBlank() }
                .mapNotNull {
                    when (val parsed = OrtixEvent.parse(it)) {
                        is OrtixEvent.Parsed.Ok -> parsed.event
                        OrtixEvent.Parsed.Unknown -> null
                        OrtixEvent.Parsed.Bad -> { bad++; null }
                    }
                }
                .toList()
            return events to bad
        }
    }
}
