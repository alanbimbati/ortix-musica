// Da Ortix Note e Ortix Calendario, adattato alle cartelle di musica. La regola prima e dopo Syncthing 2.2 viene da Ortix File.
// GPL-3.0-or-later.
package it.ortix.musica.sync

import android.content.Context
import com.mardous.booming.R
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.text.Normalizer
import java.time.OffsetDateTime
import java.util.zip.ZipInputStream
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/** Gli stati, con le stesse parole in tutte le app Ortix. Solo [UPDATED] può essere verde. */
enum class StState(val label: Int) {
    NONE(R.string.st_none),
    LINKED(R.string.st_linked),
    SYNCING(R.string.st_syncing),
    UPDATED(R.string.st_updated),
    OFF(R.string.st_off),
}

/** Una frase da tradurre, con l'eventuale nome del dispositivo davanti. */
data class Msg(val id: Int, val args: List<Any> = emptyList(), val device: String? = null) {
    fun text(c: Context) = (device?.let { "$it: " } ?: "") + c.getString(id, *args.toTypedArray())
}

enum class StTrouble { WRONG_KEY, NEW_CERTIFICATE }

/** Ciò che l'app può dire, e da che cosa lo sa. [marker]: c'è il segnale. [confirmed]: lo ha detto Syncthing. */
data class StView(
    val state: StState = StState.NONE,
    val devices: List<String> = emptyList(),
    val details: List<Msg> = emptyList(),
    val marker: Boolean = false,
    val confirmed: Boolean = false,
    val trouble: StTrouble? = null,
    /** I dettagli dicono di un dispositivo che «ha tutto», anche se lo stato è un altro. */
    val someHasAll: Boolean = false,
) {
    /** Da mostrare sempre accanto a ciò che dà i file per arrivati: Syncthing conta come ricevuti anche i file ignorati là. */
    val warning get(): Int? = R.string.st_ignored.takeIf { state == StState.UPDATED || someHasAll }

    fun title(c: Context) = c.getString(state.label) + if (state == StState.UPDATED) " " + devices.joinToString(", ") else ""
}

/** Il segnale `.stfolder`. [folderId] c'è solo se scritto nel segnale (Syncthing recenti). [above]: in una cartella superiore. */
data class Marker(val folderId: String?, val above: Boolean = false)

/** Ciò che si vede nella cartella senza chiedere nulla a Syncthing. */
data class Signals(val marker: Marker? = null, val versions: Boolean = false, val incoming: Int = 0, val conflicts: Int = 0) {
    companion object {
        const val MARKER = ".stfolder"
        const val VERSIONS = ".stversions"

        fun incoming(name: String) = (name.startsWith(".syncthing.") || name.startsWith("~syncthing~")) && name.endsWith(".tmp")
        fun conflict(name: String) = name.contains(".sync-conflict-")

        fun folderId(text: String): String? =
            text.lineSequence().firstOrNull { it.startsWith("folderID:") }?.substringAfter(':')?.trim()?.takeIf { it.isNotEmpty() }

        /** Cerca il segnale sopra [folder], fino a [top] compresa. Android può nasconderlo: non trovarlo non prova che manchi. */
        fun above(folder: File, top: File): Boolean {
            var f = folder
            while (f != top) {
                f = f.parentFile ?: return false
                if (runCatching { File(f, MARKER).exists() }.getOrDefault(false)) return true
            }
            return false
        }
    }
}

/** Un file di musica così come lo vede Android, da confrontare con quello che Syncthing conosce. [modified] in secondi. */
class MusicFile(val path: String, val size: Long, val modified: Long)

/** Come raggiungere Syncthing su questo telefono. La chiave non compare mai in [toString]. */
class StLink(val https: Boolean, val port: Int, val certificate: String?, val key: String) {
    override fun toString() = "StLink(porta $port)"
}

class WrongKey : IOException("Chiave non accettata")
class NewCertificate : IOException("Certificato diverso da quello conosciuto")

/** Ciò che serve per giudicare una cartella. Lo dà [StClient], oppure [SyncthingSource] con le risposte già avute. */
interface StReads {
    fun folders(): List<JSONObject>
    fun devices(): Map<String, String>
    fun me(): String
    fun version(): String
    fun connected(): Set<String>
    fun status(folder: String): JSONObject
    fun completion(folder: String, device: String): JSONObject?
    fun index(folder: String, path: String): IndexInfo?
    /** Avviso: fra poco si chiederà di tutti questi file. */
    fun prepare(folder: String, paths: List<String>) = Unit
}

/** Letture dall'API di Syncthing su 127.0.0.1. Nessun'altra destinazione, nessuna scrittura, nessuna redirezione. */
class StClient(private val https: Boolean, private val port: Int, private val certificate: String?, private val key: String?) : StReads {
    constructor(l: StLink) : this(l.https, l.port, l.certificate, l.key)

    var seen: String? = null; private set
    private var changed = false

    /** Una sola per client: con migliaia di file la connessione va riusata, non rifatta ogni volta. */
    private val sockets by lazy {
        // Il certificato di Syncthing è autofirmato: vale la sua impronta, non un'autorità.
        val trust = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, type: String) = throw CertificateException()
            override fun checkServerTrusted(chain: Array<X509Certificate>, type: String) {
                val print = MessageDigest.getInstance("SHA-256").digest(chain[0].encoded).joinToString("") { "%02x".format(it) }
                seen = print
                // Con la chiave in mano serve un'impronta già nota; senza chiave si guarda soltanto.
                if (if (certificate == null) key != null else certificate != print) { changed = true; throw CertificateException("impronta diversa") }
            }
            override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
        }
        SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }.socketFactory
    }
    private val anyName = HostnameVerifier { _, _ -> true }

    /** Null se l'oggetto non esiste (404). */
    private fun get(path: String, vararg query: Pair<String, String>, wait: Int = 5000): String? {
        val q = query.joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8") }
        val url = URL(if (https) "https" else "http", HOST, port, "/rest/$path" + if (q.isEmpty()) "" else "?$q")
        val c = url.openConnection(Proxy.NO_PROXY) as HttpURLConnection
        val long = wait > 5000
        try {
            if (long) waiting = c
            if (closed) throw IOException("Chiuso")
            c.connectTimeout = 2000; c.readTimeout = wait
            c.instanceFollowRedirects = false; c.useCaches = false
            if (c is HttpsURLConnection) { c.sslSocketFactory = sockets; c.hostnameVerifier = anyName }
            if (key != null) c.setRequestProperty("X-API-Key", key)
            return when (val code = c.responseCode) {
                200 -> c.inputStream.use { it.readUpTo(MAX) }.toString(Charsets.UTF_8)
                401, 403 -> throw WrongKey()
                404 -> { c.errorStream?.use { it.readUpTo(MAX) }; null }
                else -> throw IOException("Risposta $code")
            }
        } catch (e: IOException) {
            c.disconnect()
            throw if (changed) NewCertificate() else e
        } finally {
            if (long) waiting = null
        }
    }

    @Volatile private var waiting: HttpURLConnection? = null
    @Volatile private var closed = false

    /** Interrompe l'attesa di eventi e le letture in fila: ad app chiusa non resta niente in corso. */
    fun pause() { closed = true; waiting?.disconnect() }
    fun resume() { closed = false }

    private fun obj(path: String, vararg q: Pair<String, String>) = parse(path, *q) as? JSONObject
    private fun list(path: String) = (parse(path) as? JSONArray)?.let { a -> List(a.length()) { a.getJSONObject(it) } } ?: throw IOException("Risposta inattesa")
    private fun parse(path: String, vararg q: Pair<String, String>): Any? = try {
        get(path, *q)?.let { JSONTokener(it).nextValue() }
    } catch (_: org.json.JSONException) { throw IOException("Risposta inattesa") }

    fun alive() = obj("noauth/health")?.optString("status") == "OK"
    override fun version() = obj("system/version")?.optString("version").orEmpty()
    override fun me() = obj("system/status")?.optString("myID")?.ifEmpty { null } ?: throw IOException("Risposta inattesa")
    override fun folders() = list("config/folders")
    override fun devices() = deviceList().associate { it.getString("deviceID") to it.optString("name").ifEmpty { it.getString("deviceID").take(7) } }
    fun deviceList() = list("config/devices")
    /** Cambia quando Syncthing riparte: da quel momento i numeri degli eventi ricominciano. */
    fun started() = obj("system/status")?.optString("startTime").orEmpty()
    override fun connected() = obj("system/connections")?.optJSONObject("connections")?.let { c -> c.keys().asSequence().filter { c.getJSONObject(it).optBoolean("connected") }.toSet() } ?: emptySet()
    override fun status(folder: String) = obj("db/status", "folder" to folder) ?: throw IOException("Risposta inattesa")
    override fun completion(folder: String, device: String) = obj("db/completion", "folder" to folder, "device" to device)
    override fun index(folder: String, path: String): IndexInfo? {
        val o = obj("db/file", "folder" to folder, "file" to path)
        // Su disco un accento può essere scritto in due modi: Syncthing di norma usa quello composto.
        if (o == null) return Normalizer.normalize(path, Normalizer.Form.NFC).takeIf { it != path }?.let { index(folder, it) }
        return IndexInfo.of(o)
    }

    /** Ultima volta che ogni dispositivo è stato collegato, in millisecondi. Chi non lo è mai stato non compare. */
    fun lastSeen(): Map<String, Long> = obj("stats/device")?.let { o ->
        o.keys().asSequence().mapNotNull { id -> time(o.getJSONObject(id).optString("lastSeen")).takeIf { it > 0 }?.let { id to it } }.toMap()
    }.orEmpty()

    /** Ultimo file arrivato in ogni cartella: nome e momento. */
    fun lastFiles(): Map<String, Pair<String, Long>> = obj("stats/folder")?.let { o ->
        o.keys().asSequence().mapNotNull { id ->
            val f = o.getJSONObject(id).optJSONObject("lastFile") ?: return@mapNotNull null
            time(f.optString("at")).takeIf { it > 0 && f.optString("filename").isNotEmpty() }?.let { id to (f.getString("filename") to it) }
        }.toMap()
    }.orEmpty()

    /** Che cosa deve ancora arrivare qui: percorso e dimensione. Le cancellazioni non sono brani in arrivo. */
    fun incoming(folder: String, limit: Int = NEED): List<Pair<String, Long>> = obj("db/need", "folder" to folder, "perpage" to "$limit")?.let { o ->
        listOf("progress", "queued", "rest").flatMap { k -> o.optJSONArray(k).objects() }.filter { !it.optBoolean("deleted") }.map { it.getString("name") to it.optLong("size") }
    }.orEmpty()

    /** Che cosa manca ancora a un altro dispositivo. */
    fun missing(folder: String, device: String): Set<String> = obj("db/remoteneed", "folder" to folder, "device" to device, "perpage" to "$NEED")
        ?.optJSONArray("files").objects().mapTo(HashSet()) { it.getString("name") }

    fun errors(folder: String): Map<String, String> = obj("folder/errors", "folder" to folder)?.optJSONArray("errors").objects()
        .associate { it.optString("path") to it.optString("error") }

    fun ignores(folder: String): List<String> = obj("db/ignores", "folder" to folder)?.optJSONArray("expanded")?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty()

    /** Aspetta fino a [seconds] che succeda qualcosa dopo [since]. Con [last] basta l'ultimo evento, per sapere da dove cominciare. */
    fun events(since: Long, seconds: Int, last: Boolean = false): List<JSONObject> {
        val q = arrayOf("events" to EVENTS, "since" to "$since", "timeout" to "$seconds") + if (last) arrayOf("limit" to "1") else emptyArray()
        return try { (get("events", *q, wait = (seconds + 10) * 1000)?.let { JSONTokener(it).nextValue() } as? JSONArray).objects() }
        catch (_: org.json.JSONException) { throw IOException("Risposta inattesa") }
    }

    companion object {
        const val HOST = "127.0.0.1"
        const val PORT = 8384
        private const val MAX = 8 shl 20
        const val NEED = 5000
        const val EVENTS = "LocalIndexUpdated,RemoteIndexUpdated,DeviceConnected,DeviceDisconnected,ItemFinished,StateChanged,ConfigSaved,FolderErrors,FolderPaused,FolderResumed,DevicePaused,DeviceResumed"

        /** Millisecondi, 0 se la data manca, non si legge o è quella convenzionale di «mai». */
        fun time(text: String): Long = runCatching { OffsetDateTime.parse(text).toInstant().toEpochMilli() }.getOrDefault(0L).coerceAtLeast(0)

        /** Primo contatto, senza chiave: trova Syncthing e ne annota il certificato. Poi prova la chiave. */
        fun link(port: Int, key: String): StLink {
            val link = try {
                val c = StClient(true, port, null, null)
                if (!c.alive()) throw IOException("Non è Syncthing")
                StLink(true, port, c.seen, key)
            } catch (e: ConnectException) {
                throw e
            } catch (_: IOException) {
                if (!StClient(false, port, null, null).alive()) throw IOException("Non è Syncthing")
                StLink(false, port, null, key)
            }
            StClient(link).me()
            return link
        }
    }
}

internal fun JSONArray?.objects(): List<JSONObject> = this?.let { a -> List(a.length()) { a.getJSONObject(it) } }.orEmpty()

private fun InputStream.readUpTo(max: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(16384)
    while (true) {
        val n = read(buffer)
        if (n < 0) return out.toByteArray()
        out.write(buffer, 0, n)
        if (out.size() > max) throw IOException("Contenuto troppo grande")
    }
}

object Syncthing {
    /** Una chiave API plausibile, ripulita dagli spazi della copia. */
    fun cleanKey(text: String): String? = text.trim().takeIf { t -> t.length in 8..256 && t.all { it in '!'..'~' } }

    /** Lo stesso posto può essere scritto in più modi: `/sdcard` è la memoria interna. */
    fun normal(path: String): String {
        var p = path.trimEnd('/')
        for (alias in listOf("/sdcard", "/mnt/sdcard", "/storage/self/primary", "/storage/emulated/legacy"))
            if (p == alias || p.startsWith("$alias/")) p = "/storage/emulated/0" + p.removePrefix(alias)
        return p
    }

    /** La cartella di Syncthing che contiene [path], e il percorso di [path] al suo interno. */
    internal fun match(folders: List<JSONObject>, path: String?, id: String?): Pair<JSONObject, String>? {
        if (path == null) return folders.firstOrNull { id != null && it.getString("id") == id }?.let { it to "" }
        val p = normal(path)
        return folders.map { it to SyncthingSource.root(it) }
            .filter { (_, f) -> f.isNotEmpty() && (p.equals(f, true) || p.startsWith("$f/", true)) }
            .maxByOrNull { it.second.length }
            ?.let { (o, f) -> o to p.drop(f.length).trimStart('/').let { r -> if (r.isEmpty()) "" else "$r/" } }
    }

    /** Dimensione e data: rileggere tutta la musica per confrontarne l'impronta costerebbe troppo. */
    private fun same(f: MusicFile, local: IndexEntry): Boolean =
        !local.deleted && !local.ignored && !local.invalid && local.size == f.size && local.modified != 0L && Math.floorDiv(local.modified, 1000L) == f.modified

    /**
     * Dalla 2.2 `availability` dice il vero. Prima può elencare anche un dispositivo che esclude il file e non ce l'ha.
     * Una versione non riconosciuta vale come vecchia.
     */
    fun reliable(version: String): Boolean {
        val (major, minor) = Regex("^v?(\\d+)\\.(\\d+)").find(version)?.destructured ?: return false
        val a = major.toIntOrNull() ?: return false
        val b = minor.toIntOrNull() ?: return false
        return a > 2 || a == 2 && b >= 2
    }

    /** Oltre questo numero di file non si chiede la conferma di tutti, e quindi non si dice «aggiornata». */
    const val MAX_FILES = 10_000

    private fun items(n: Int, device: String? = null) = if (n == 1) Msg(R.string.st_missing_one, emptyList(), device) else Msg(R.string.st_missing_many, listOf(n), device)

    /** Lo stato da mostrare. Senza [link] non si usa la rete. */
    fun check(signals: Signals, path: String?, files: List<MusicFile>, link: StLink?, now: Long = System.currentTimeMillis()): StView {
        val marker = signals.marker != null
        if (link == null) return StView(if (marker) StState.LINKED else StState.NONE, marker = marker)
        return try { ask(StClient(link), signals, path, files, now) } catch (e: Exception) { failed(signals, e) }
    }

    /** Che cosa resta da dire quando Syncthing non ha risposto. */
    fun failed(signals: Signals, e: Exception): StView {
        val marker = signals.marker != null
        val base = StView(if (marker) StState.LINKED else StState.NONE, marker = marker)
        return when (e) {
            is WrongKey -> base.copy(details = listOf(Msg(R.string.st_wrong_key)), trouble = StTrouble.WRONG_KEY)
            is NewCertificate -> base.copy(details = listOf(Msg(R.string.st_new_certificate)), trouble = StTrouble.NEW_CERTIFICATE)
            is IOException, is org.json.JSONException -> base.copy(state = StState.OFF)
            else -> throw e
        }
    }

    /** Come [check], con un collegamento già aperto. Gli errori di rete arrivano a chi chiama. */
    fun ask(c: StReads, signals: Signals, path: String?, files: List<MusicFile>, now: Long): StView =
        judge(c, signals, path, files, now).copy(marker = signals.marker != null, confirmed = true)

    private fun judge(c: StReads, signals: Signals, path: String?, files: List<MusicFile>, now: Long): StView {
        val (folder, inside) = match(c.folders(), path, signals.marker?.folderId) ?: return StView(StState.NONE, details = listOf(
            if (signals.marker != null) Msg(R.string.st_unknown_marker) else Msg(R.string.st_unknown)))
        fun linked(vararg d: Msg) = StView(StState.LINKED, details = d.toList())
        if (folder.optBoolean("paused")) return linked(Msg(R.string.st_paused))
        val id = folder.getString("id")
        val me = c.me()
        val others = folder.getJSONArray("devices").let { a -> List(a.length()) { a.getJSONObject(it).getString("deviceID") } } - me
        if (others.isEmpty()) return linked(Msg(R.string.st_alone))
        val names = c.devices()
        val version = c.version()
        val reliable = reliable(version)

        val status = c.status(id)
        val error = status.optString("error").ifEmpty { status.optString("watchError") }
        if (status.optString("state") == "error") return linked(Msg(R.string.st_error, listOf(error)))
        val connected = c.connected()
        val receiving = status.optInt("needTotalItems")
        // Mentre arrivano o partono dei file la risposta è già «in sincronizzazione»: chiedere di ogni brano non serve.
        val busy = connected.any { it in others } && (receiving > 0 || others.any { d ->
            d in connected && c.completion(id, d)?.let { it.optString("remoteState") !in setOf("notSharing", "paused") && it.optInt("needItems") + it.optInt("needDeletes") > 0 } == true
        })

        // Prima i file, poi le percentuali: se un file è noto, la percentuale chiesta dopo ne tiene conto.
        // I più nuovi per primi: se sono troppi, si controllano almeno quelli.
        val some = if (busy) emptyList() else files.sortedByDescending { it.modified }.take(MAX_FILES)
        val unknown = ArrayList<MusicFile>()
        val having = HashMap<String, Int>()
        c.prepare(id, some.map { inside + it.path })
        for (f in some) {
            val o = c.index(id, inside + f.path)
            if (o?.local?.let { same(f, it) } != true) { unknown += f; continue }
            for (d in o.available) having.merge(d, 1, Int::plus)
        }
        val notes = ArrayList<Msg>()
        val done = ArrayList<String>()
        var moving = false
        var positive = false
        for (d in others) {
            val name = names[d] ?: d.take(7)
            val r = c.completion(id, d)
            val missing = r?.let { it.optInt("needItems") + it.optInt("needDeletes") } ?: -1
            val on = d in connected
            when {
                r == null || r.optString("remoteState") == "notSharing" -> notes += Msg(R.string.st_not_accepted, device = name)
                r.optString("remoteState") == "paused" -> notes += Msg(R.string.st_device_paused, device = name)
                missing == 0 && r.optLong("needBytes") == 0L && (r.optInt("globalItems") > 0 || on) -> {
                    // La percentuale conta come arrivati anche i file che là sono esclusi: da sola non basta mai.
                    val n = having[d] ?: 0
                    val confirmed = on && reliable && files.isNotEmpty() && files.size == some.size && n == files.size
                    // Se tutto è confermato lo dice lo stato, non un dettaglio.
                    if (!confirmed) positive = true
                    when {
                        !on -> notes += Msg(R.string.st_has_all, device = name)
                        busy -> notes += Msg(R.string.st_nothing_missing, device = name)
                        !reliable -> notes += Msg(R.string.st_maybe, listOf(name))
                        confirmed -> done += name
                        else -> notes += Msg(R.string.st_confirmed_some, listOf(n, files.size), name)
                    }
                }
                on -> { moving = true; notes += items(missing, name) }
                missing > 0 -> notes += if (missing == 1) Msg(R.string.st_offline_missing_one, device = name) else Msg(R.string.st_offline_missing, listOf(missing), name)
                else -> notes += Msg(R.string.st_never_connected, device = name)
            }
        }
        if (positive && !reliable) notes += version.removePrefix("v").takeIf { it.firstOrNull()?.isDigit() == true }
            ?.let { Msg(R.string.st_old_version, listOf(it)) } ?: Msg(R.string.st_odd_version)
        if (!busy && files.size > some.size) notes += Msg(R.string.st_too_many, listOf(some.size, files.size))
        if (receiving > 0) notes.add(0, if (receiving == 1) Msg(R.string.st_here_missing_one) else Msg(R.string.st_here_missing, listOf(receiving)))
        if (folder.optString("type") == "receiveonly") notes += Msg(R.string.st_receive_only)
        val fresh = unknown.filter { now / 1000 - it.modified < 120 }
        return when {
            receiving > 0 && connected.any { it in others } -> StView(StState.SYNCING, details = notes)
            unknown.size > fresh.size -> StView(StState.LINKED, details = listOf(Msg(R.string.st_unknown_files)) + notes)
            fresh.isNotEmpty() -> StView(StState.SYNCING, details = listOf(Msg(R.string.st_reading)) + notes)
            moving -> StView(StState.SYNCING, details = notes)
            receiving == 0 && done.isNotEmpty() -> StView(StState.UPDATED, done, notes)
            else -> StView(StState.LINKED, details = notes)
        }.copy(someHasAll = positive)
    }

    /** Solo la chiave API da un'esportazione scelta dall'utente. Il resto (chiavi private comprese) non viene né tenuto né mostrato. */
    fun keyFromExport(input: InputStream): String? {
        val s = input.buffered()
        s.mark(4)
        val zip = s.read() == 'P'.code && s.read() == 'K'.code
        s.reset()
        val text = if (!zip) s.readUpTo(4 shl 20) else ZipInputStream(s).use { z ->
            generateSequence { z.nextEntry }.firstOrNull { it.name.substringAfterLast('/') == "config.xml" }?.let { z.readUpTo(4 shl 20) }
        }
        val gui = text?.toString(Charsets.UTF_8)?.let { Regex("<gui[ >].*?</gui>", RegexOption.DOT_MATCHES_ALL).find(it)?.value } ?: return null
        return Regex("<apikey>([^<]*)</apikey>").find(gui)?.groupValues?.get(1)?.let(::cleanKey)
    }
}
