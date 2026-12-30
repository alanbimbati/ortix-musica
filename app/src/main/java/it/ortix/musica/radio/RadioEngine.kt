// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica.radio

import kotlinx.serialization.Serializable
import kotlin.random.Random

/** I file della cartella, con percorsi relativi: così lo stato resta valido se la cartella si sposta. */
data class RadioCatalog(val songs: List<String>, val speeches: List<String>) {
    val isEmpty get() = songs.isEmpty() && speeches.isEmpty()

    companion object {
        /** [files]: percorso relativo e genere. */
        fun of(files: List<Pair<String, String?>>): RadioCatalog {
            val (speeches, songs) = files
                .filterNot { (path, _) -> RadioRules.isSyncthingInternal(path) || RadioRules.isConflictCopy(path) }
                .distinctBy { it.first }
                .partition { (path, genre) -> RadioRules.isSpeech(path, genre) }
            return RadioCatalog(songs.map { it.first }, speeches.map { it.first })
        }
    }
}

/** Un mazzo: [drawn] sono i file già usciti nel giro in corso. */
@Serializable
data class RadioDeck(val drawn: Set<String> = emptySet(), val last: String? = null, val cycle: Int = 0)

/** Un file messo in coda ma non ancora iniziato. */
@Serializable
data class RadioPending(val path: String, val speech: Boolean, val cycle: Int)

@Serializable
data class RadioState(
    val songs: RadioDeck = RadioDeck(),
    val speeches: RadioDeck = RadioDeck(),
    val pending: List<RadioPending> = emptyList(),
    val speechNext: Boolean = false,
)

/**
 * La radio locale: a caso, senza ripetere finché il mazzo non è finito, alternando brani e parlati.
 * Codice puro: riceve uno stato e ne restituisce uno nuovo.
 */
class RadioEngine(private val random: Random = Random.Default) {

    /** Estrae [count] file. Un file nuovo entra subito nel giro in corso; uno sparito non conta più. */
    fun draw(start: RadioState, catalog: RadioCatalog, count: Int): Pair<RadioState, List<String>> {
        var state = start
        val out = ArrayList<String>(count)
        while (out.size < count && !catalog.isEmpty) {
            val speech = when {
                catalog.speeches.isEmpty() -> false
                catalog.songs.isEmpty() -> true
                else -> state.speechNext
            }
            val (deck, path) = pick(if (speech) state.speeches else state.songs, if (speech) catalog.speeches else catalog.songs)
            out += path
            state = state.copy(
                songs = if (speech) state.songs else deck,
                speeches = if (speech) deck else state.speeches,
                pending = state.pending + RadioPending(path, speech, deck.cycle),
                speechNext = !speech,
            )
        }
        return state to out
    }

    private fun pick(deck: RadioDeck, all: List<String>): Pair<RadioDeck, String> {
        val left = all.filterNot { it in deck.drawn }
        if (left.isNotEmpty()) {
            val path = left[random.nextInt(left.size)]
            return deck.copy(drawn = deck.drawn + path, last = path) to path
        }
        // Giro nuovo: il primo non è l'ultimo appena uscito, se c'è scelta.
        val fresh = all.filterNot { it == deck.last }.ifEmpty { all }
        val path = fresh[random.nextInt(fresh.size)]
        return RadioDeck(setOf(path), path, deck.cycle + 1) to path
    }

    /** È iniziato [path]: lui e quelli prima di lui in coda non sono più in attesa. */
    fun started(state: RadioState, path: String): RadioState {
        val i = state.pending.indexOfFirst { it.path == path }
        return if (i < 0) state else state.copy(pending = state.pending.drop(i + 1))
    }

    /**
     * Il giro che si sta ascoltando: file già passati. La coda si prepara in anticipo e può sconfinare nei giri dopo,
     * quindi conta il giro del primo file ancora in attesa, non quello dell'ultimo estratto.
     */
    fun heard(state: RadioState, all: List<String>, speech: Boolean = false): Set<String> {
        val deck = if (speech) state.speeches else state.songs
        val waiting = state.pending.filter { it.speech == speech }
        val now = waiting.firstOrNull()?.cycle ?: deck.cycle
        val still = waiting.filter { it.cycle == now }.map { it.path }.toSet()
        // Un giro già estratto per intero comprende tutti i file.
        return (if (now < deck.cycle) all.toSet() else deck.drawn intersect all.toSet()) - still
    }

    /** Si riparte: ciò che era in coda e non è stato ascoltato torna nel mazzo. */
    fun putBack(state: RadioState, catalog: RadioCatalog): RadioState {
        fun back(deck: RadioDeck, all: List<String>, speech: Boolean) = deck.copy(
            drawn = heard(state, all, speech),
            cycle = state.pending.firstOrNull { it.speech == speech }?.cycle ?: deck.cycle,
        )
        return state.copy(
            songs = back(state.songs, catalog.songs, false),
            speeches = back(state.speeches, catalog.speeches, true),
            pending = emptyList(),
            speechNext = false,
        )
    }
}
