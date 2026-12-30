// Ortix Musica, GPL-3.0-or-later. La soglia di un ascolto valido è quella di partenza di Ortix Scrobbler
// (media/MediaListener.kt): metà della durata, al massimo 4 minuti e almeno 30 secondi; 30 secondi se la durata manca.
package it.ortix.musica.ascolti

import kotlinx.serialization.Serializable

@Serializable
data class Track(
    val mediaId: String,
    val artist: String,
    val title: String,
    val album: String? = null,
    val albumArtist: String? = null,
    val durationMs: Long = 0,
)

/** L'ascolto in corso, salvato per riprenderlo dopo un riavvio. */
@Serializable
data class Listening(
    val track: Track,
    /** ora di inizio */
    val startTs: Long,
    val playedMs: Long = 0,
    val positionMs: Long = 0,
    val recorded: Boolean = false,
)

/**
 * Segue il lettore e dice quando un ascolto diventa valido, una volta sola.
 *
 * Conta il tempo suonato davvero, non la posizione: saltare avanti non vale. Ogni chiamata porta [at], un orologio che
 * non torna indietro (elapsedRealtime). Non è fatta per più thread insieme.
 */
class ListenTracker(
    private var saved: Listening?,
    private val wall: () -> Long,
    private val save: (Listening?) -> Unit,
    private val record: (NewListen) -> Unit,
) {
    private var current: Listening? = null
    private var playing = false
    private var since = 0L

    /** Il lettore passa a [track]: null se non c'è niente, o non è un brano da contare. */
    fun track(track: Track?, positionMs: Long, repeat: Boolean, at: Long) {
        count(at)
        // All'avvio il lettore può essere ancora vuoto: l'ascolto salvato resta in attesa della coda ripristinata.
        if (track == null && current == null) return
        val old = current ?: saved
        saved = null
        current = when {
            track == null -> null
            // Lo stesso file già avviato: la coda è cambiata, o il lettore è ripartito da dov'era.
            old != null && !repeat && old.track.mediaId == track.mediaId && positionMs > START &&
                    (current != null || positionMs <= old.positionMs + SLACK) ->
                old.copy(track = if (old.recorded) old.track else track, positionMs = positionMs)
            else -> Listening(track, wall(), positionMs = positionMs)
        }
        persist()
    }

    fun playing(isPlaying: Boolean, positionMs: Long, at: Long) {
        count(at)
        // L'ora di inizio è quella in cui ha cominciato a suonare, non quella in cui è stato messo in coda.
        if (isPlaying && !playing) current?.let { if (it.playedMs == 0L) current = it.copy(startTs = wall()) }
        playing = isPlaying
        since = at
        current = current?.copy(positionMs = positionMs)
        persist()
    }

    fun seek(positionMs: Long, at: Long) {
        count(at)
        val now = current ?: return
        // Tornare all'inizio di un brano già contato è riascoltarlo.
        current = if (now.recorded && positionMs <= START) Listening(now.track, wall(), positionMs = positionMs)
        else now.copy(positionMs = positionMs)
        persist()
    }

    fun tick(at: Long) {
        count(at)
        persist()
    }

    /** Quanto manca, suonando, perché l'ascolto diventi valido. Null se non c'è da aspettare. */
    fun remaining(): Long? = current?.takeIf { playing && !it.recorded }?.let { (threshold(it.track.durationMs) - it.playedMs).coerceAtLeast(0) }

    private fun count(at: Long) {
        val now = current
        if (now != null && playing) {
            val elapsed = (at - since).coerceAtLeast(0)
            current = now.copy(playedMs = now.playedMs + elapsed, positionMs = now.positionMs + elapsed)
        }
        since = at
        qualify()
    }

    private fun qualify() {
        val now = current ?: return
        if (now.recorded || now.playedMs < threshold(now.track.durationMs)) return
        val t = now.track
        // Se la scrittura fallisce resta da fare: al prossimo giro, con la stessa ora e quindi lo stesso id.
        if (runCatching { record(NewListen(now.startTs, t.artist, t.title, t.album, t.albumArtist, t.durationMs)) }.isSuccess)
            current = now.copy(recorded = true)
    }

    private fun persist() = save(current)

    companion object {
        private const val START = 5_000L
        private const val SLACK = 10_000L

        fun threshold(durationMs: Long): Long =
            if (durationMs <= 0) 30_000L
            else minOf(durationMs / 2, 240_000L).coerceAtLeast(29_400L) // c'è chi dà 29988 ms per 30 secondi
    }
}
