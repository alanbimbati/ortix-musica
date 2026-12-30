// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica.podcast

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

/** Un solo dato, con l'ora (mai all'indietro) e il dispositivo che l'ha scritto. `v` nullo: cancellato. */
data class Entry(val k: List<String>, val v: String?, val t: Long, val d: String)

/**
 * Lo stato dei podcast come mappa di singoli dati. Per ogni chiave vince l'ultima scrittura:
 * il risultato non dipende dall'ordine in cui si leggono i file. Formato in docs/podcast.md.
 */
object State {
    const val FORMAT = "ortix-podcast"
    const val VERSION = 1

    /** Chiavi il cui valore appartiene a un episodio: sparito l'episodio, non è una cancellazione. */
    private val PER_EPISODE = setOf("played", "pos", "fav")

    private val ORDER = compareBy<Entry>({ it.t }, { it.d }, { it.v ?: "" })

    fun merge(vararg sources: Iterable<Entry>): Map<List<String>, Entry> {
        val result = HashMap<List<String>, Entry>()
        sources.forEach { source ->
            source.forEach { e ->
                val old = result[e.k]
                if (old == null || ORDER.compare(e, old) > 0) result[e.k] = e
            }
        }
        return result
    }

    /** Valori presenti, senza le cancellazioni. */
    fun values(state: Map<List<String>, Entry>): Map<List<String>, String> =
        state.values.mapNotNull { e -> e.v?.let { e.k to it } }.toMap()

    /**
     * Che cosa è cambiato su questo dispositivo da [base], l'ultima fotografia applicata.
     *
     * Senza [base] (primo collegamento, o database importato) non si scavalca niente: entra solo
     * ciò che lo stato comune non conosce. [episodes] sono gli episodi che esistono qui: serve a
     * distinguere «tolto» da «episodio che non c'è più».
     */
    fun changes(
        base: Map<List<String>, String>?,
        current: Map<List<String>, String>,
        known: Map<List<String>, Entry>,
        episodes: Set<Pair<String, String>>,
        now: Long,
        device: String,
    ): List<Entry> {
        val time = maxOf(now, (known.values.maxOfOrNull { it.t } ?: 0) + 1)
        if (base == null) return current.filterKeys { it !in known }.map { Entry(it.key, it.value, time, device) }
        return (base.keys + current.keys).mapNotNull { k ->
            val value = current[k]
            if (base[k] == value) null
            else if (value == null && k[0] in PER_EPISODE && (k[1] to k[2]) !in episodes) null
            else Entry(k, value, time, device)
        }
    }

    /** Lo stesso feed scritto in due modi è un feed solo. Percorso e parametri restano com'erano. */
    fun feedKey(url: String): String {
        val trimmed = url.trim()
        return try {
            val uri = URI(trimmed)
            var scheme = uri.scheme?.lowercase() ?: return trimmed
            if (scheme == "feed" || scheme == "itpc" || scheme == "pcast") scheme = "http"
            val host = uri.host?.lowercase() ?: return trimmed
            val port = if (uri.port == -1 || scheme == "http" && uri.port == 80 || scheme == "https" && uri.port == 443) ""
            else ":${uri.port}"
            val user = uri.rawUserInfo?.let { "$it@" } ?: ""
            val path = uri.rawPath?.takeUnless { it == "/" } ?: ""
            val query = uri.rawQuery?.let { "?$it" } ?: ""
            "$scheme://$user$host$port$path$query"
        } catch (e: java.net.URISyntaxException) {
            trimmed
        }
    }

    /** L'indirizzo senza nome e password: è quello che può uscire dal telefono. */
    fun withoutCredentials(url: String): String = url.replaceFirst(Regex("^([a-zA-Z][a-zA-Z0-9+.-]*://)[^/?#]*@"), "$1")

    fun encode(entries: Collection<Entry>, device: String): String {
        val array = JSONArray()
        entries.sortedBy { it.k.joinToString("\u0000") }.forEach { e ->
            array.put(
                JSONObject().put("k", JSONArray(e.k)).put("v", e.v ?: JSONObject.NULL).put("t", e.t).put("d", e.d)
            )
        }
        return JSONObject().put("formato", FORMAT).put("v", VERSION).put("dispositivo", device).put("voci", array).toString()
    }

    class TooNew : Exception()

    /** Lancia [TooNew] per un formato successivo, [IllegalArgumentException] se non è un nostro file. */
    fun decode(text: String): List<Entry> = try {
        val root = JSONObject(text)
        require(root.getString("formato") == FORMAT)
        if (root.getInt("v") > VERSION) throw TooNew()
        val array = root.getJSONArray("voci")
        (0 until array.length()).mapNotNull { i ->
            val o = array.getJSONObject(i)
            val key = o.getJSONArray("k")
            val k = (0 until key.length()).map { key.getString(it) }
            // Una chiave incompleta non si applica a niente: si salta, il resto del file vale.
            if (!valid(k)) null else Entry(k, if (o.isNull("v")) null else o.getString("v"), o.getLong("t"), o.getString("d"))
        }
    } catch (e: org.json.JSONException) {
        throw IllegalArgumentException("file non valido")
    }

    private fun valid(k: List<String>): Boolean = when (k.firstOrNull()) {
        "sub", "name", "set" -> k.size == 2
        "pref" -> k.size == 3
        "played", "pos", "fav", "queue" -> k.size == 3
        // Chiavi di una versione successiva: si conservano.
        null -> false
        else -> true
    }

    /**
     * Posti in coda: la più lunga serie già in ordine tiene i suoi numeri, gli altri ne prendono uno in mezzo,
     * così uno spostamento tocca poche voci.
     */
    fun ranks(order: List<List<String>>, previous: Map<List<String>, String>): Map<List<String>, String> {
        val old = order.map { previous[it]?.toDoubleOrNull()?.takeIf { rank -> rank > 0 } }
        val kept = longestIncreasing(old)
        val result = LinkedHashMap<List<String>, String>()
        var last = 0.0
        order.forEachIndexed { i, key ->
            val rank = if (i in kept) old[i]!! else {
                val next = kept.firstOrNull { it > i }?.let { old[it]!! }
                if (next == null) last + 1 else (last + next) / 2
            }
            // Finito lo spazio tra due numeri: si rinumera tutto.
            if (rank <= last) return order.withIndex().associate { it.value to (it.index + 1.0).toString() }
            result[key] = rank.toString()
            last = rank
        }
        return result
    }

    /** Le posizioni, in ordine, della più lunga sottosequenza crescente; i nulli non contano. */
    private fun longestIncreasing(values: List<Double?>): Set<Int> {
        val length = IntArray(values.size)
        val previous = IntArray(values.size) { -1 }
        var best = -1
        values.forEachIndexed { i, value ->
            if (value == null) return@forEachIndexed
            length[i] = 1
            for (j in 0 until i) {
                val other = values[j] ?: continue
                if (other < value && length[j] + 1 > length[i]) {
                    length[i] = length[j] + 1
                    previous[i] = j
                }
            }
            if (best < 0 || length[i] > length[best]) best = i
        }
        return generateSequence(best.takeIf { it >= 0 }) { previous[it].takeIf { p -> p >= 0 } }.toList().reversed().toSet()
    }
}
