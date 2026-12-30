// Da Ortix Note e Ortix Calendario. GPL-3.0-or-later.
package it.ortix.musica

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import it.ortix.musica.sync.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.concurrent.Executors

/** Risponde come Syncthing, con i dati che la prova gli mette dentro. Nessun vero Syncthing viene toccato. */
class FakeSyncthing {
    val key = "chiave-finta-di-prova"
    val requests = ArrayList<Triple<String, String, String?>>()
    var folders = JSONArray("""[{"id":"cal","label":"Musica","path":"/sdcard/Sync","type":"sendreceive","paused":false,"devices":[{"deviceID":"IO"},{"deviceID":"TABLET"}]}]""")
    var connected = true
    var missing = 0
    var needHere = 0
    var need = emptyList<Pair<String, Long>>()
    val missingFor = HashMap<String, Int>()
    val remoteNeed = ArrayList<String>()
    val online = HashSet<String>()
    var remote = "valid"
    var version = "v2.2.1"
    var started = "2026-12-26T10:00:00Z"
    val errors = HashMap<String, String>()
    var ignores = emptyList<String>()

    /** File che Syncthing conosce: dimensione, data in secondi, dispositivi che dichiarano di averlo. */
    class Known(val size: Long, val modified: Long, val on: List<String>, val temporary: Boolean = false, val ignored: Boolean = false, val version: String = "IO:1", val global: String = version)
    val known = HashMap<String, Known>()

    private val events = ArrayList<JSONObject>()
    private var first = 1
    private val pool = Executors.newCachedThreadPool()
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0).apply { executor = pool }
    val port get() = server.address.port
    val link get() = StLink(false, port, null, key)

    init { server.createContext("/") { x -> try { answer(x) } catch (_: java.io.IOException) { } }; server.start() }
    fun stop() { server.stop(0); pool.shutdownNow() }

    @Synchronized fun event(type: String, vararg data: Pair<String, Any?>) {
        events += JSONObject().put("id", first + events.size).put("type", type).put("data", JSONObject().apply { data.forEach { (k, v) -> put(k, v ?: JSONObject.NULL) } })
        (this as Object).notifyAll()
    }
    @Synchronized fun count(path: String) = requests.count { it.second.startsWith("/rest/$path") }
    @Synchronized fun total() = requests.size

    @Synchronized private fun waitEvents(since: Int, seconds: Int, last: Boolean): String {
        fun now() = events.filter { it.getInt("id") > since }.let { if (last) it.takeLast(1) else it }
        val end = System.currentTimeMillis() + seconds * 1000L
        while (now().isEmpty()) { val left = end - System.currentTimeMillis(); if (left <= 0) break; (this as Object).wait(left) }
        return JSONArray(now()).toString()
    }

    private fun answer(x: HttpExchange) {
        val path = x.requestURI.path.removePrefix("/rest/")
        val sent = x.requestHeaders.getFirst("X-API-Key")
        synchronized(this) { requests += Triple(x.requestMethod, x.requestURI.toString(), sent) }
        val q = (x.requestURI.rawQuery ?: "").split('&').associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8") }
        if (path != "noauth/health" && sent != key) { x.sendResponseHeaders(403, -1); x.close(); return }
        val body = if (path == "events") waitEvents(q["since"]!!.toInt(), q["timeout"]!!.toInt(), "limit" in q) else synchronized(this) { body(path, q) }
        val out = (body ?: "No such object in the index").toByteArray()
        x.sendResponseHeaders(if (body == null) 404 else 200, out.size.toLong()); x.responseBody.use { it.write(out) }
    }

    private fun date(seconds: Long) = OffsetDateTime.ofInstant(Instant.ofEpochSecond(seconds, 123), ZoneOffset.ofHours(1)).toString()
    private fun files(l: List<Pair<String, Long>>) = JSONArray(l.map { JSONObject().put("name", it.first).put("size", it.second) })

    private fun body(path: String, q: Map<String, String>): String? = when (path) {
        "noauth/health" -> """{"status":"OK"}"""
        "system/status" -> """{"myID":"IO","startTime":"$started"}"""
        "config/folders" -> folders.toString()
        "config/devices" -> """[{"deviceID":"IO","name":"Telefono"},{"deviceID":"TABLET","name":"Tablet di prova"},{"deviceID":"PC","name":"Computer"}]"""
        "system/connections" -> """{"connections":{"TABLET":{"connected":$connected},"PC":{"connected":${"PC" in online}}}}"""
        "db/status" -> """{"state":"idle","error":"","needTotalItems":$needHere}"""
        "db/completion" -> (missingFor[q["device"]] ?: missing).let { n -> """{"completion":100,"needItems":$n,"needDeletes":0,"needBytes":${n * 9},"globalItems":3,"sequence":5,"remoteState":"$remote"}""" }
        "db/file" -> known[q["file"]]?.let { k ->
            fun entry(v: String) = JSONObject().put("size", k.size).put("deleted", false).put("ignored", k.ignored).put("invalid", false).put("modified", date(k.modified)).put("version", JSONArray(listOf(v)))
            JSONObject().put("local", entry(k.version)).put("global", entry(k.global)).put("availability", JSONArray(k.on.map { JSONObject().put("id", it).put("fromTemporary", k.temporary) })).toString()
        }
        "db/need" -> JSONObject().put("progress", JSONArray()).put("queued", files(need.take(1))).put("rest", files(need.drop(1))).toString()
        "db/remoteneed" -> JSONObject().put("files", files(remoteNeed.map { it to 1L })).toString()
        "db/ignores" -> JSONObject().put("expanded", JSONArray(ignores)).toString()
        "folder/errors" -> JSONObject().put("errors", if (errors.isEmpty()) JSONObject.NULL else JSONArray(errors.map { JSONObject().put("path", it.key).put("error", it.value) })).toString()
        "stats/device" -> """{"TABLET":{"lastSeen":"2026-12-26T09:00:00+01:00"},"PC":{"lastSeen":"1970-01-01T01:00:00+01:00"}}"""
        "stats/folder" -> """{"cal":{"lastFile":{"at":"2026-12-25T18:30:00Z","filename":"Note/ultimo.mp3","deleted":false}}}"""
        "system/version" -> """{"version":"$version"}"""
        else -> null
    }
}

/** Conferme tenute in memoria. */
class FakeArchive : Confirmations {
    val saved = HashMap<Pair<String, String>, Confirmations.Saved>()
    @Synchronized override fun of(path: String) = saved.filterKeys { it.first == path }.values.toList()
    @Synchronized override fun save(path: String, device: String, name: String, version: String, at: Long) { saved[path to device] = Confirmations.Saved(device, name, Confirmation(version, at)) }
    @Synchronized override fun forget(path: String, device: String) { saved -= path to device }
    @Synchronized override fun clear() = saved.clear()
}
