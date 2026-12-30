// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica.radio

import java.net.URI

/** Che cosa è un brano e che cosa un parlato, dentro la cartella della radio. Codice puro. */
object RadioRules {
    /** Sottocartelle dedicate ai parlati: vale il nome intero, senza badare alle maiuscole. */
    private val folders = setOf("parlati", "parlato", "stacchi", "voci", "dj", "speech", "jingle", "jingles")
    private val prefixes = listOf("dj-", "stacco-", "parlato-", "voce-", "jingle-")
    private val genres = setOf("speech", "parlato")

    /** [path] è relativo alla cartella della radio. */
    fun isSpeech(path: String, genre: String? = null): Boolean {
        val parts = path.trim('/').split('/')
        if (parts.dropLast(1).any { it.lowercase() in folders }) return true
        val name = parts.last().lowercase()
        return prefixes.any(name::startsWith) || genre?.trim()?.lowercase() in genres
    }

    /** Versioni vecchie, file in arrivo e copie in conflitto di Syncthing. */
    fun isSyncthingInternal(path: String): Boolean = path.split('/').any {
        it == ".stversions" || it == ".stfolder" || it.startsWith(".syncthing.") || it.startsWith("~syncthing~")
    }

    fun isConflictCopy(path: String) = path.substringAfterLast('/').contains(".sync-conflict-")

    /** [path] dentro [folder], oppure null se sta altrove. */
    fun relative(folder: String, path: String): String? {
        val f = folder.trimEnd('/')
        return if (f.isNotEmpty() && path.startsWith("$f/")) path.substring(f.length + 1) else null
    }
}

/** Una radio web aggiunta a mano. */
data class Station(val name: String, val url: String)

enum class StationError { NOT_AN_ADDRESS, PLAYLIST, CREDENTIALS }

object Stations {
    val String.isWebAddress get() = startsWith("http://", true) || startsWith("https://", true)

    /** Null se l'indirizzo va bene. Si accettano solo flussi diretti http e https. */
    fun check(address: String): StationError? {
        val uri = runCatching { URI(address.trim()) }.getOrNull() ?: return StationError.NOT_AN_ADDRESS
        if (uri.scheme?.lowercase() !in setOf("http", "https") || uri.host.isNullOrEmpty()) return StationError.NOT_AN_ADDRESS
        // Nome utente e password finirebbero in chiaro nelle preferenze.
        if (uri.userInfo != null) return StationError.CREDENTIALS
        val file = uri.path.orEmpty().lowercase()
        if (listOf(".m3u8", ".m3u", ".pls", ".xspf", ".mpd").any(file::endsWith)) return StationError.PLAYLIST
        return null
    }

    fun host(address: String): String = runCatching { URI(address.trim()).host }.getOrNull().orEmpty()
}
