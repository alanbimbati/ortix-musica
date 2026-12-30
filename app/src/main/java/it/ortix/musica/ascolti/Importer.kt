// Ortix Musica, GPL-3.0-or-later. I formati sono quelli di Ortix Scrobbler: i file ortix-*.jsonl della sua cartella e il
// «Scrobble su file» (CSV o JSONL) ereditato da Pano Scrobbler, api/file/FileScrobblable.kt.
package it.ortix.musica.ascolti

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Legge un file scelto dall'utente. Non lo tocca: riceve solo il suo contenuto. */
object Importer {
    class Result(val events: List<OrtixEvent>, val bad: Int)

    /** Il «dispositivo» degli ascolti di un file su file: uno solo, così reimportare non raddoppia. */
    private const val SOURCE = "pano"

    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class Entry(
        val timeMs: Long,
        val event: String = "scrobble",
        val artist: String,
        val track: String,
        val album: String? = null,
        val albumArtist: String? = null,
        val durationMs: Long? = null,
        val mediaPlayerPackage: String? = null,
    )

    fun read(bytes: ByteArray): Result {
        val text = bytes.decodeToString().removePrefix("\uFEFF")
        val first = text.lineSequence().firstOrNull { it.isNotBlank() } ?: return Result(emptyList(), 0)
        return if (first.trimStart().startsWith("{")) readJson(text) else readCsv(text)
    }

    /** Qui anche l'ultima riga senza a capo vale: il file è di un'esportazione finita. */
    private fun readJson(text: String): Result {
        val events = mutableListOf<OrtixEvent>()
        var bad = 0
        text.lineSequence().filter { it.isNotBlank() }.forEach { line ->
            when (val parsed = OrtixEvent.parse(line)) {
                is OrtixEvent.Parsed.Ok -> events += parsed.event
                OrtixEvent.Parsed.Unknown -> {}
                OrtixEvent.Parsed.Bad -> {
                    val event = runCatching { json.decodeFromString<Entry>(line) }.getOrNull()?.let(::event)
                    if (event != null) events += event else bad++
                }
            }
        }
        return Result(events, bad)
    }

    private fun readCsv(text: String): Result {
        val events = mutableListOf<OrtixEvent>()
        var bad = 0
        val rows = csv(text)
        // Colonne: timeHuman,timeMs,artist,track,album,albumArtist,durationMs,…, event è l'undicesima.
        rows.forEachIndexed { i, row ->
            if (i == 0 && row.firstOrNull() == "timeHuman") return@forEachIndexed
            val time = row.getOrNull(1)?.toLongOrNull()
            val event = if (time != null && row.size >= 4) event(
                Entry(
                    timeMs = time, artist = row[2], track = row[3], album = row.getOrNull(4), albumArtist = row.getOrNull(5),
                    durationMs = row.getOrNull(6)?.toLongOrNull(), mediaPlayerPackage = row.getOrNull(7),
                    event = row.getOrNull(10)?.ifBlank { null } ?: "scrobble",
                )
            ) else null
            if (event != null) events += event else bad++
        }
        return Result(events, bad)
    }

    private fun event(e: Entry): OrtixEvent? {
        if (e.artist.isBlank() || e.track.isBlank() || e.timeMs !in 1..OrtixEvent.MAX_TIME) return null
        return when (e.event) {
            OrtixEvent.SCROBBLE -> OrtixEvent(
                id = OrtixEvent.scrobbleId(SOURCE, e.timeMs, e.artist, e.track), op = e.event, dev = SOURCE, hlc = e.timeMs, ts = e.timeMs,
                artist = e.artist, track = e.track, album = e.album?.ifBlank { null }, albumArtist = e.albumArtist?.ifBlank { null },
                durationMs = e.durationMs?.takeIf { it > 0 }, app = e.mediaPlayerPackage?.ifBlank { null },
            )
            // l'ora dell'evento è quella di allora: non scavalca una scelta fatta dopo
            OrtixEvent.LOVE, OrtixEvent.UNLOVE -> OrtixEvent(
                id = OrtixEvent.eventId(e.event, SOURCE, e.timeMs, OrtixEvent.key(e.artist, e.track)), op = e.event, dev = SOURCE, hlc = e.timeMs,
                artist = e.artist, track = e.track,
            )
            else -> null
        }
    }

    /** RFC 4180: virgolette, virgole e a capo dentro i campi. */
    fun csv(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0
        fun endField() { row.add(field.toString()); field.clear() }
        fun endRow() {
            endField()
            if (row.size > 1 || row[0].isNotEmpty()) rows.add(row)
            row = mutableListOf()
        }
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && text.getOrNull(i + 1) == '"' -> { field.append('"'); i++ }
                c == '"' && (quoted || field.isEmpty()) -> quoted = !quoted
                quoted -> field.append(c)
                c == ',' -> endField()
                c == '\n' -> endRow()
                c != '\r' -> field.append(c)
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) endRow()
        return rows
    }
}
