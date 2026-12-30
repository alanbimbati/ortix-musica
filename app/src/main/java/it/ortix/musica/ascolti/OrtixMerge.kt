// Da Ortix Scrobbler (fork di Pano Scrobbler), GPL-3.0-or-later: ortix/OrtixMerge.kt, commit a3d2e972.
// Modificato: lavora direttamente sugli eventi, senza database.
package it.ortix.musica.ascolti

/** Un ascolto da mostrare. [members] sono gli id degli eventi che rappresenta. */
data class Play(
    val id: String,
    val ts: Long,
    val artist: String,
    val track: String,
    val album: String?,
    val albumArtist: String?,
    val durationMs: Long?,
    val app: String?,
    val dev: String,
    val members: List<String>,
)

/** Dagli eventi agli ascolti. Il risultato dipende solo dall'insieme degli eventi, mai dall'ordine di arrivo. */
object OrtixMerge {
    private const val DEFAULT_WINDOW = 120_000L
    private const val MIN_WINDOW = 30_000L
    private const val MAX_WINDOW = 300_000L

    fun window(durationMs: Long?) =
        if (durationMs == null || durationMs <= 0) DEFAULT_WINDOW
        else (durationMs / 2).coerceIn(MIN_WINDOW, MAX_WINDOW)

    /** Ordine totale uguale su tutti i dispositivi, qualunque ora segnino. */
    val latestLast = compareBy<OrtixEvent>({ it.hlc }, { it.dev }, { it.id })

    /** Dal più recente. */
    fun plays(events: Collection<OrtixEvent>): List<Play> {
        val changes = HashMap<String, MutableList<OrtixEvent>>()
        for (e in events) {
            if (e.op != OrtixEvent.EDIT && e.op != OrtixEvent.DELETE) continue
            e.refs.orEmpty().forEach { changes.getOrPut(it) { mutableListOf() }.add(e) }
        }
        return events.filter { it.op == OrtixEvent.SCROBBLE }
            .groupBy { OrtixEvent.key(it.artist!!, it.track!!) }
            .values
            .flatMap { merge(it, changes) }
            .sortedWith(compareByDescending<Play> { it.ts }.thenBy { it.id })
    }

    private fun merge(scrobbles: List<OrtixEvent>, changes: Map<String, List<OrtixEvent>>): List<Play> {
        // lo stesso brano iniziato quasi insieme su dispositivi *diversi* è un ascolto solo
        val clusters = mutableListOf<MutableList<OrtixEvent>>()
        scrobbles
            .sortedWith(compareBy({ it.ts }, { it.id }))
            .forEach { scrobble ->
                val cluster = clusters
                    .asReversed()
                    .asSequence()
                    .takeWhile { scrobble.ts!! - it.first().ts!! <= MAX_WINDOW }
                    .filter { cluster ->
                        scrobble.ts!! - cluster.first().ts!! < window(cluster.first().durationMs) &&
                                cluster.none { it.dev == scrobble.dev }
                    }
                    .lastOrNull()

                if (cluster != null) cluster += scrobble else clusters += mutableListOf(scrobble)
            }

        return clusters.mapNotNull { cluster ->
            val clusterChanges = cluster.flatMap { changes[it.id].orEmpty() }
            if (clusterChanges.any { it.op == OrtixEvent.DELETE }) return@mapNotNull null

            val first = cluster.first()
            val edit = clusterChanges.filter { it.op == OrtixEvent.EDIT }.maxWithOrNull(latestLast)
            val withAlbum = edit ?: cluster.firstOrNull { !it.album.isNullOrBlank() }

            Play(
                id = first.id,
                ts = first.ts!!,
                artist = (edit?.artist ?: first.artist!!).trim(),
                track = (edit?.track ?: first.track!!).trim(),
                album = withAlbum?.album?.trim()?.ifBlank { null },
                albumArtist = withAlbum?.albumArtist?.trim()?.ifBlank { null },
                durationMs = cluster.firstNotNullOfOrNull { it.durationMs },
                app = first.app,
                dev = first.dev,
                members = cluster.map { it.id },
            )
        }
    }

    /** Le chiavi normalizzate dei brani preferiti. */
    fun loved(events: Collection<OrtixEvent>): Set<String> = events
        .filter { it.op == OrtixEvent.LOVE || it.op == OrtixEvent.UNLOVE }
        .groupBy { OrtixEvent.key(it.artist!!, it.track!!) }
        .filterValues { it.maxWith(latestLast).op == OrtixEvent.LOVE }
        .keys
}
