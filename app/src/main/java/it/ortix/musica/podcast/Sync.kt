// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica.podcast

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** Sincronizzazione tramite i file nella cartella Ortix, backup giornaliero e ripristino. */
object Sync {
    private const val BACKUPS_KEPT = 7
    private const val NO_MEDIA = "audio/.nomedia"

    class Result(val unreadable: Int, val newer: Int)

    class NoFolder : Exception()

    private val context get() = Podcasts.context
    private val private get() = File(context.noBackupFilesDir, "podcast").apply { mkdirs() }

    /** Casuale, fuori dai backup: un'installazione ripristinata ne prende uno suo. */
    val device: String
        get() {
            val file = File(private, "dispositivo")
            if (!file.isFile) file.writeText(UUID.randomUUID().toString().replace("-", "").take(10))
            return file.readText().trim()
        }

    fun folder(): SyncFolder? =
        Podcasts.directory?.let { FileFolder(File(it)) } ?: Podcasts.tree?.let { TreeFolder(context, it) }

    private fun knownFile() = File(private, "noto.json")
    private fun baseFile() = File(private, "base.json")

    private fun known(): Map<List<String>, Entry> =
        knownFile().takeIf { it.isFile }?.let { State.merge(State.decode(it.readText())) }.orEmpty()

    private fun base(): Map<List<String>, String>? = baseFile().takeIf { it.isFile }?.let { file ->
        val array = JSONArray(file.readText())
        (0 until array.length()).associate { i ->
            val pair = array.getJSONArray(i)
            val key = pair.getJSONArray(0)
            (0 until key.length()).map { key.getString(it) } to pair.getString(1)
        }
    }

    private fun save(file: File, text: String) {
        val temp = File(file.parentFile, ".${file.name}.tmp")
        temp.writeText(text)
        check(temp.renameTo(file))
    }

    private fun saveKnown(state: Map<List<String>, Entry>) = save(knownFile(), State.encode(state.values, device))

    private fun saveBase(values: Map<List<String>, String>) {
        val array = JSONArray()
        values.forEach { (key, value) -> array.put(JSONArray().put(JSONArray(key)).put(value)) }
        save(baseFile(), array.toString())
    }

    /** Dopo aver sostituito il database: ciò che manca non è una cancellazione. */
    fun forgetBase() {
        baseFile().delete()
    }

    /** Annota che cosa è cambiato qui. Restituisce lo stato comune aggiornato. */
    private fun record(): Map<List<String>, Entry> {
        val known = known()
        val base = base()
        val snapshot = Store.snapshot(base ?: State.values(known))
        val mine = State.changes(base, snapshot.values, known, snapshot.index.keys, System.currentTimeMillis(), device)
        val state = State.merge(known.values, mine)
        saveKnown(state)
        saveBase(snapshot.values)
        return state
    }

    private fun applyAndSave(state: Map<List<String>, Entry>) {
        saveKnown(state)
        // Fra qui e la fine un arresto lascia la base vecchia: al giro dopo si riapplica lo stesso stato.
        Store.apply(state)
        saveBase(Store.snapshot(State.values(state)).values)
    }

    private fun isState(name: String) = name.startsWith("stato-") && name.endsWith(".json")

    suspend fun now(): Result = withContext(Dispatchers.IO) {
        Podcasts.lock.withLock {
            val folder = folder() ?: throw NoFolder()
            var unreadable = 0
            var newer = 0
            val remote = ArrayList<Entry>()
            folder.list("").filter(::isState).forEach { name ->
                try {
                    folder.read(name)?.let { remote += State.decode(it) }
                } catch (e: State.TooNew) {
                    newer++
                } catch (e: IllegalArgumentException) {
                    unreadable++
                }
            }
            val state = State.merge(record().values, remote)
            applyAndSave(state)
            val text = State.encode(state.values, device)
            val mine = "stato-$device.json"
            if (folder.read(mine) != text) folder.write(mine, text)
            if (Podcasts.syncAudio) runCatching { audio(folder) }.onFailure { Log.w("OrtixPodcast", "audio non copiato") }
            Podcasts.lastSync = System.currentTimeMillis()
            Result(unreadable, newer)
        }
    }

    /** Rilegge dalla cartella ciò che [now] ci ha scritto e lo confronta con lo stato dell'app. */
    suspend fun verified(): Boolean = withContext(Dispatchers.IO) {
        Podcasts.lock.withLock {
            val folder = folder() ?: throw NoFolder()
            folder.read("stato-$device.json") == State.encode(known().values, device)
        }
    }

    /** Se la sincronizzazione è accesa. Gli errori restano: li mostra la schermata. */
    suspend fun ifEnabled(): Boolean = !Podcasts.sync || folder() == null || runCatching { now() }.isSuccess

    fun audioName(feed: String, episode: String, extension: String): String =
        MessageDigest.getInstance("SHA-256").digest("$feed\u0000$episode".toByteArray())
            .take(16).joinToString("") { "%02x".format(it) } + "." + extension

    /** Solo se scelto: gli episodi scaricati e ancora da ascoltare passano dalla cartella. */
    private fun audio(folder: SyncFolder) {
        // La cartella Ortix sta dentro la musica: senza questo gli episodi sarebbero brani, e ascolti nello storico.
        // Si sincronizza anche lui, quindi vale su ogni dispositivo.
        if (folder.open(NO_MEDIA)?.close() == null) folder.write(NO_MEDIA, "")
        val snapshot = Store.snapshot(emptyMap())
        val there = folder.list("audio").toSet()
        snapshot.index.forEach { (key, item) ->
            val media = item.media ?: return@forEach
            val name = audioName(key.first, key.second, Downloads.extension(media))
            val path = "audio/$name"
            when {
                item.isPlayed -> if (name in there) folder.delete(path)
                media.isDownloaded && name !in there -> media.localFileUrl?.let { local ->
                    File(local).takeIf { it.isFile }?.let { file ->
                        folder.write(path) { out -> file.inputStream().use { it.copyTo(out) } }
                    }
                }
                !media.isDownloaded && name in there && item.isTagged(de.danoeh.antennapod.model.feed.FeedItem.TAG_QUEUE) ->
                    folder.open(path)?.use { Downloads.adopt(media, it) }
            }
        }
    }

    private fun today() = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    /** Tutto lo stato, password escluse. Restituisce il nome del file. */
    suspend fun backup(): String = withContext(Dispatchers.IO) {
        Podcasts.lock.withLock {
            val folder = folder() ?: throw NoFolder()
            val text = State.encode(record().values, device)
            val name = "$device-${today()}.json"
            folder.write("backup/$name", text)
            folder.list("backup").filter { it.startsWith("$device-") && it.endsWith(".json") }
                .sorted().dropLast(BACKUPS_KEPT).forEach { folder.delete("backup/$it") }
            Podcasts.lastBackup = System.currentTimeMillis()
            name
        }
    }

    /**
     * Riporta ciò che c'è nel backup: le sue voci valgono come scritte adesso, quindi vincono
     * anche su una cancellazione fatta dopo. Ciò che il backup non ha resta com'è.
     */
    suspend fun restore(text: String): Int = withContext(Dispatchers.IO) {
        val saved = State.decode(text)
        Podcasts.lock.withLock {
            val current = record()
            val time = maxOf(System.currentTimeMillis(), (current.values.maxOfOrNull { it.t } ?: 0) + 1)
            val back = saved.filter { it.v != null }.map { it.copy(t = time, d = device) }
            applyAndSave(State.merge(current.values, back))
            back.count { it.k[0] == "sub" }
        }
    }
}
