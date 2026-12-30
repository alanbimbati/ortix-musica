// Da Ortix Scrobbler 1.2.1 (fork di Pano Scrobbler di kawaiiDango), GPL-3.0-or-later: media/MetadataTransforms.android.kt,
// media/PlaybackInfoTransforms.android.kt e media/SessListener.kt, commit 12b95826.
// Modificato: solo ciò che serve allo storico locale, in funzioni senza Android che si possono provare da sole.
package it.ortix.musica.ascolti

import android.media.MediaMetadata

/** Che cosa conta di ciò che un'altra app annuncia, con le correzioni per le app che riempiono male i campi. */
object OtherAppsRules {
    private const val PANDORA = "com.pandora.android"
    private const val PODCAST_ADDICT = "com.bambuna.podcastaddict"
    private const val SONOS = "com.sonos.acr"
    private const val SONOS2 = "com.sonos.acr2"
    private const val DIFM = "com.audioaddict.di"
    private const val HUAWEI_MUSIC = "com.android.mediacenter"
    private const val YANDEX_MUSIC = "ru.yandex.music"
    private const val SPOTIFY = "com.spotify.music"
    private const val APPLE_CLASSICAL = "com.apple.android.music.classical"
    private const val YAMAHA_CAST = "com.yamaha.av.musiccastcontroller"
    private const val CHROMECAST_PLAYER = "com.google.android.apps.mediashell"
    private const val VRADIO = "com.ilv.vradio"

    private const val ADVERTISEMENT = "android.media.metadata.ADVERTISEMENT"

    /** [tag] è il nome che l'app dà alla propria sessione. Null se non è un brano da contare. */
    fun track(app: String, tag: String, text: (String) -> String?, number: (String) -> Long): Track? {
        fun get(key: String) = text(key)?.trim().orEmpty()
        var artist = get(MediaMetadata.METADATA_KEY_ARTIST)
        var title = get(MediaMetadata.METADATA_KEY_TITLE)
        var album = get(MediaMetadata.METADATA_KEY_ALBUM)
        var albumArtist = get(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
        val duration = number(MediaMetadata.METADATA_KEY_DURATION).takeIf { it > 0 && app != VRADIO } ?: 0

        if (number(ADVERTISEMENT) != 0L) return null
        val mediaId = get(MediaMetadata.METADATA_KEY_MEDIA_ID)
        if (mediaId.startsWith("spotify:episode:") || mediaId.startsWith("spotify:chapter:")) return null
        // I messaggi vocali di Telegram hanno lo stesso nome come artista e artista dell'album, e nessun album.
        if (("TelegramMediaSession" in tag || "telegramAudioPlayer" in tag) && artist == albumArtist && album.isEmpty()) return null

        when (app) {
            PANDORA -> { artist = artist.removePrefix("Ofln - "); albumArtist = "" }
            PODCAST_ADDICT -> {
                if (albumArtist.isNotEmpty()) { artist = albumArtist; albumArtist = "" }
                artist = artist.substringBeforeLast(" • ")
            }
            SONOS -> text(MediaMetadata.METADATA_KEY_COMPOSER)?.let { artist = it.trim(); albumArtist = "" }
            SONOS2 -> artist.split(" • ").takeIf { it.size >= 2 }?.let { artist = it[0]; album = it[1]; albumArtist = "" }
            DIFM -> { artist = artist.removeSuffix(" - $album"); title = album; album = ""; albumArtist = "" }
            HUAWEI_MUSIC -> { artist = artist.removeSuffix(" - $album"); albumArtist = "" }
            YANDEX_MUSIC -> albumArtist = ""
            SPOTIFY -> artist = artist.substringBeforeLast(" • ") // «smart shuffle» e simili
            APPLE_CLASSICAL -> if (albumArtist.isNotEmpty()) { artist = albumArtist; albumArtist = "" }
        }
        // Senza artista di solito è una pubblicità, o un video che non è musica.
        if (artist.isEmpty() || title.isEmpty() || artist == "<unknown>") return null
        return Track(OrtixEvent.key(artist, title), artist, title, album.ifEmpty { null }, albumArtist.ifEmpty { null }, duration)
    }

    /** L'app comanda un altro apparecchio: la musica non suona qui. */
    fun remote(app: String, tag: String, actions: Long, spotifyLocal: Boolean): Boolean =
        app == SPOTIFY && !spotifyLocal || app == YAMAHA_CAST && actions == 0L || tag.startsWith("CastMediaSession") && app != CHROMECAST_PLAYER
}
