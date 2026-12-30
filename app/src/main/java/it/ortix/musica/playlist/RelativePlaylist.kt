// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica.playlist

/** Un brano da scrivere in una playlist m3u. */
data class PlaylistEntry(val path: String, val artist: String, val title: String, val durationMs: Long)

/** Dove va il file m3u: [volume] e [folder] assoluti, [synced] se sta in una cartella di Syncthing. */
data class PlaylistPlace(val volume: String, val folder: String, val synced: Boolean) {
    /** Come lo vuole MediaStore: `Music/…`, senza barra iniziale. */
    val relativeFolder get() = folder.removePrefix(volume).trim('/')
}

/** Playlist con percorsi relativi, perché restino valide sugli altri dispositivi. Codice puro. */
object RelativePlaylist {
    const val FOLDER = "Playlists"

    /**
     * La playlist va dentro la cartella di Syncthing che contiene tutti i suoi brani, così parte insieme a loro;
     * altrimenti in Music/Playlists. Android lascia scrivere playlist solo dentro Music, sulla memoria interna.
     */
    fun place(songs: List<String>, syncRoots: List<String>, volume: String): PlaylistPlace {
        val music = "$volume/Music"
        val root = syncRoots.map { it.trimEnd('/') }
            .filter { r -> (r == music || r.startsWith("$music/")) && songs.isNotEmpty() && songs.all { it.startsWith("$r/") } }
            .maxByOrNull { it.length }
        return if (root != null) PlaylistPlace(volume, "$root/$FOLDER", true)
        else PlaylistPlace(volume, "$music/$FOLDER", syncRoots.any { music == it.trimEnd('/') || music.startsWith(it.trimEnd('/') + "/") })
    }

    /** Il percorso di [file] visto da [folder]. Assoluto se sta su un'altra memoria: lì un percorso relativo non esiste. */
    fun relative(folder: String, file: String, volume: String): String {
        if (!file.startsWith("$volume/")) return file
        val from = folder.trim('/').split('/')
        val to = file.trim('/').split('/')
        var same = 0
        while (same < from.size && same < to.size - 1 && from[same] == to[same]) same++
        return (List(from.size - same) { ".." } + to.drop(same)).joinToString("/")
    }

    fun text(place: PlaylistPlace, entries: List<PlaylistEntry>): String = buildString {
        append("#EXTM3U\n")
        for (e in entries) {
            val seconds = if (e.durationMs > 0) (e.durationMs + 500) / 1000 else -1
            append("#EXTINF:$seconds,${line(if (e.artist.isBlank()) e.title else "${e.artist} - ${e.title}")}\n")
            val path = relative(place.folder, e.path, place.volume)
            // Una riga che comincia con # sarebbe un commento.
            append(if (path.startsWith("#")) "./$path" else path).append('\n')
        }
    }

    private fun line(text: String) = text.replace(Regex("[\\r\\n]+"), " ").trim()

    fun fileName(name: String): String {
        val clean = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trimStart('.').take(120).trim()
        return clean.ifEmpty { "playlist" } + ".m3u"
    }
}
