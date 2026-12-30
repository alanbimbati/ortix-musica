// Ortix Musica, GPL-3.0-or-later. Solo dati inventati.
package it.ortix.musica

import android.media.MediaMetadata
import it.ortix.musica.ascolti.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Le altre app annunciano i brani a pezzi, a volte con posizioni inventate: qui si provano i casi storti. */
class OtherAppsTest {
    private val root = Files.createTempDirectory("ortix-altre").toFile()

    @After fun clean() { root.deleteRecursively() }

    private class Phone(var saved: Listening? = null) {
        val recorded = mutableListOf<NewListen>()
        var wall = 1_000_000L
        var at = 0L
        fun tracker() = ListenTracker(saved, { wall }, { saved = it }) { recorded += it }
        fun pass(ms: Long) { at += ms; wall += ms }
        fun run(t: ListenTracker, ms: Long) { pass(ms); t.tick(at) }
    }

    private fun song(title: String = "Brano", duration: Long = 200_000) =
        Track(OrtixEvent.key("Artista finto", title), "Artista finto", title, durationMs = duration)

    @Test fun `i dati che arrivano a pezzi non raddoppiano l'ascolto`() {
        val p = Phone(); val t = p.tracker()
        t.follow(song(duration = 0), null, p.at)
        t.followPlaying(true, 0, p.at)
        p.run(t, 1_000); t.follow(song(), 1_000, p.at)      // ora c'è la durata
        p.run(t, 60_000); t.follow(song(), 61_000, p.at)    // ora la copertina
        assertTrue(p.recorded.isEmpty())
        p.run(t, 40_000)
        assertEquals(1, p.recorded.size)
        assertEquals(1_000_000L, p.recorded[0].ts)
        t.follow(song(), 101_000, p.at); t.follow(null, null, p.at); t.follow(song(), 101_500, p.at)
        t.followPlaying(false, 101_500, p.at); p.pass(3_600_000); t.followPlaying(true, 101_500, p.at)
        p.run(t, 98_000)
        assertEquals(1, p.recorded.size)
    }

    @Test fun `un'app che dice sempre zero non fa contare due volte`() {
        val p = Phone(); val t = p.tracker()
        t.follow(song(), 0, p.at); t.followPlaying(true, 0, p.at)
        p.run(t, 110_000)
        t.followPlaying(false, 0, p.at); p.pass(1_000); t.followPlaying(true, 0, p.at)
        p.run(t, 60_000)
        assertEquals(1, p.recorded.size)
    }

    @Test fun `lo stesso brano da capo è un ascolto nuovo`() {
        val p = Phone(); val t = p.tracker()
        t.follow(song(), 0, p.at); t.followPlaying(true, 0, p.at)
        p.run(t, 200_000); t.followPlaying(true, 0, p.at)    // ripetizione in fondo, senza posizioni vere prima
        p.run(t, 120_000); t.followPlaying(true, 120_000, p.at); t.followPlaying(true, 0, p.at) // «indietro» a metà
        p.run(t, 120_000)
        assertEquals(3, p.recorded.size)
        assertEquals(3, p.recorded.map { it.ts }.distinct().size)
    }

    @Test fun `il servizio che riparte a metà brano non conta di nuovo`() {
        val p = Phone(); val long = song(duration = 1_200_000)
        p.tracker().let { t -> t.follow(long, 0, p.at); t.followPlaying(true, 0, p.at); p.run(t, 250_000) }
        assertEquals(1, p.recorded.size)
        p.pass(60_000) // chiusi per un minuto, l'altra app continua
        p.tracker().let { t -> t.follow(long, 310_000, p.at); t.followPlaying(true, 310_000, p.at); p.run(t, 600_000) }
        assertEquals(1, p.recorded.size)
        // Il giorno dopo, dall'inizio: è un altro ascolto.
        p.pass(86_400_000)
        p.tracker().let { t -> t.follow(long, 0, p.at); t.followPlaying(true, 0, p.at); p.run(t, 250_000) }
        assertEquals(2, p.recorded.size)
    }

    @Test fun `un ascolto a metà riprende dopo una chiusura`() {
        val p = Phone()
        p.tracker().let { t -> t.follow(song(), 0, p.at); t.followPlaying(true, 0, p.at); p.run(t, 60_000) }
        p.pass(5_000)
        p.tracker().let { t -> t.follow(song(), 65_000, p.at); t.followPlaying(true, 65_000, p.at); p.run(t, 41_000) }
        assertEquals(listOf(1_000_000L), p.recorded.map { it.ts })
    }

    @Test fun `due sessioni con lo stesso brano, un ascolto`() {
        var now = 1_800_000_000_000L
        val store = ListenStore(File(root, "a"), "Finto") { now++ }
        fun listen(ts: Long, app: String?, title: String = "Brano", duration: Long? = 200_000) = store.record(NewListen(ts, "Artista finto", title, durationMs = duration, app = app))
        assertTrue(listen(1_000_000, null))
        assertFalse(listen(1_001_500, "it.finta.ponte"))
        assertFalse(listen(999_000, "it.finta.ponte", "  BRANO ", null))
        assertTrue(listen(1_001_500, "it.finta.lettore", "Altro"))
        assertTrue("dopo la soglia è un riascolto", listen(1_100_000, "it.finta.lettore"))
        assertEquals(listOf("it.finta.lettore", "it.finta.lettore", ListenStore.APP), store.plays().map { it.app })
    }

    @Test fun `lo stesso ascolto dello Scrobbler, importato due volte, conta una volta`() {
        var now = 1_800_000_000_000L
        val musica = ListenStore(File(root, "m"), "Finto") { now++ }
        val scrobbler = ListenStore(File(root, "s"), "Scrobbler finto") { now++ }
        for (i in 0..4) scrobbler.record(NewListen(1_000_000L + i * 300_000, "Artista finto", "Brano $i", durationMs = 200_000, app = "it.finta"))
        musica.record(NewListen(1_000_000L + 4 * 300_000 + 700, "Artista finto", "Brano 4", durationMs = 200_000, app = "it.finta"))
        val file = scrobbler.export()
        musica.import(Importer.read(file).events)
        assertEquals(5, musica.plays().size)
        assertEquals(0, musica.import(Importer.read(file).events))
        scrobbler.record(NewListen(9_000_000, "Artista finto", "Nuovo", durationMs = 200_000, app = "it.finta"))
        assertEquals(1, musica.preview(Importer.read(scrobbler.export()).events).plays)
    }

    private fun rules(app: String, tag: String = "", number: Map<String, Long> = emptyMap(), vararg text: Pair<String, String>): Track? =
        OtherAppsRules.track(app, tag, text.toMap()::get) { number[it] ?: 0 }

    private val artist = MediaMetadata.METADATA_KEY_ARTIST
    private val title = MediaMetadata.METADATA_KEY_TITLE
    private val album = MediaMetadata.METADATA_KEY_ALBUM

    @Test fun `annunci, messaggi vocali e brani senza artista non contano`() {
        assertNotNull(rules("it.finta", text = arrayOf(artist to " Artista ", title to "Brano")))
        assertNull(rules("it.finta", text = arrayOf(title to "Video")))
        assertNull(rules("it.finta", number = mapOf("android.media.metadata.ADVERTISEMENT" to 1L), text = arrayOf(artist to "A", title to "B")))
        assertNull(rules("com.spotify.music", text = arrayOf(artist to "A", title to "B", MediaMetadata.METADATA_KEY_MEDIA_ID to "spotify:episode:1")))
        assertNull(rules("it.finta.tg", "telegramAudioPlayer", text = arrayOf(artist to "A", MediaMetadata.METADATA_KEY_ALBUM_ARTIST to "A", title to "Voce")))
    }

    @Test fun `le correzioni per singola app`() {
        assertEquals("Artista", rules("com.spotify.music", text = arrayOf(artist to "Artista • Riproduzione smart", title to "B"))!!.artist)
        val t = rules("com.sonos.acr2", text = arrayOf(artist to "Artista • Disco", title to "B"))!!
        assertEquals("Artista" to "Disco", t.artist to t.album)
        assertEquals("Titolo", rules("com.audioaddict.di", text = arrayOf(artist to "Artista - Titolo", title to "Canale", album to "Titolo"))!!.title)
        assertEquals(0L, rules("it.finta", number = mapOf(MediaMetadata.METADATA_KEY_DURATION to -1L), text = arrayOf(artist to "A", title to "B"))!!.durationMs)
        assertTrue(OtherAppsRules.remote("com.spotify.music", "", 1, spotifyLocal = false))
        assertTrue(OtherAppsRules.remote("it.finta", "CastMediaSession", 1, spotifyLocal = true))
        assertFalse(OtherAppsRules.remote("it.finta", "", 0, spotifyLocal = true))
    }
}
