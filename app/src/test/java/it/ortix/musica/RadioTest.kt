// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica

import it.ortix.musica.radio.*
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class RadioTest {
    private fun catalog(songs: Int, speeches: Int) = RadioCatalog(List(songs) { "b$it.mp3" }, List(speeches) { "parlati/p$it.mp3" })
    private fun RadioEngine.draw(c: RadioCatalog, n: Int, s: RadioState = RadioState()) = draw(s, c, n)

    @Test fun `non ripete finché non sono usciti tutti`() {
        for (seed in 0..50) {
            val c = catalog(37, 0)
            val (_, out) = RadioEngine(Random(seed)).draw(c, 37 * 3)
            out.chunked(37).forEach { assertEquals(37, it.toSet().size) }
            out.zipWithNext { a, b -> assertNotEquals("due volte di fila", a, b) }
        }
    }

    @Test fun `vale anche estraendo a pezzi e salvando lo stato`() {
        val c = catalog(25, 7); var s = RadioState(); val out = ArrayList<String>()
        repeat(10) { val (n, p) = RadioEngine().draw(c, 5, s); s = Json.decodeFromString(Json.encodeToString(RadioState.serializer(), n)); out += p }
        assertEquals(25, out.filter { it.startsWith("b") }.toSet().size)
        assertEquals("alternati", List(50) { it % 2 == 1 }, out.map { it.startsWith("parlati") })
        out.filter { it.startsWith("parlati") }.chunked(7).filter { it.size == 7 }.forEach { assertEquals(7, it.toSet().size) }
    }

    @Test fun `solo brani, solo parlati, vuota, un file`() {
        assertTrue(RadioEngine().draw(catalog(0, 0), 5).second.isEmpty())
        assertTrue(RadioEngine().draw(catalog(0, 3), 6).second.all { it.startsWith("parlati") })
        assertEquals(listOf("b0.mp3", "b0.mp3"), RadioEngine().draw(catalog(1, 0), 2).second)
    }

    @Test fun `file aggiunti e tolti durante il giro`() {
        val e = RadioEngine(Random(1))
        val (s, first) = e.draw(catalog(10, 0), 5)
        val now = RadioCatalog(catalog(10, 0).songs.filter { it != "b9.mp3" } + "nuovo.mp3", emptyList())
        val left = now.songs.count { it !in first }
        val (_, rest) = e.draw(now, left, s)
        assertTrue("il nuovo entra subito", "nuovo.mp3" in rest); assertFalse("b9.mp3" in rest)
        assertTrue(rest.none { it in first })
    }

    @Test fun `ripartendo, ciò che era solo in coda non risulta ascoltato`() {
        val e = RadioEngine(Random(3)); val c = catalog(10, 0)
        val (s, q) = e.draw(c, 8)
        val heard = q.take(3)
        val back = e.putBack(e.started(s, q[2]), c)
        assertEquals(heard.toSet(), back.songs.drawn); assertTrue(back.pending.isEmpty())
        assertEquals((c.songs - heard.toSet()).toSet(), e.draw(c, 7, back).second.toSet())
    }

    @Test fun `ripartendo a cavallo di due giri si finisce prima il vecchio`() {
        val e = RadioEngine(Random(4)); val c = catalog(5, 0)
        val (s, q) = e.draw(c, 9)
        val back = e.putBack(e.started(s, q[1]), c)
        assertEquals(q.take(2).toSet(), back.songs.drawn)
    }

    @Test fun `il conteggio segue il giro che si ascolta, non quello già in coda`() {
        val e = RadioEngine(Random(5)); val c = catalog(5, 1)
        var (s, q) = e.draw(c, 40) // 20 brani: quattro giri in coda
        val songs = q.filter { it.startsWith("b") }
        var n = 0
        for (path in q) {
            s = e.started(s, path)
            if (!path.startsWith("b")) continue
            n++
            if (n == songs.size) break
            // Finito un giro il conteggio riparte da zero.
            assertEquals("brano $n", songs.take(n).takeLast(n % 5).toSet(), e.heard(s, c.songs))
            assertEquals("ripartendo dal brano $n", songs.take(n).takeLast(n % 5).toSet(), e.putBack(s, c).songs.drawn)
        }
    }

    @Test fun `brani e parlati`() {
        for (p in listOf("Parlati/uno.mp3", "x/DJ/due.mp3", "dj-0a1b.mp3", "stacco-01.mp3", "Voce-ora.ogg", "sub/JINGLE/a.mp3")) assertTrue(p, RadioRules.isSpeech(p))
        for (p in listOf("Djavan - Oceano.mp3", "parlatimi.mp3", "djset.mp3", "voci di notte.mp3", "Voci bianche/a.mp3")) assertFalse(p, RadioRules.isSpeech(p))
        assertTrue(RadioRules.isSpeech("a.mp3", "Speech")); assertFalse(RadioRules.isSpeech("a.mp3", "Spoken word & rock"))
    }

    @Test fun `i file interni di Syncthing restano fuori`() {
        val c = RadioCatalog.of(listOf("a.mp3", ".stversions/a~20260101-000000.mp3", "x/.syncthing.b.mp3.tmp", "~syncthing~c.mp3.tmp", "a.sync-conflict-20260101-101010-ABCDEFG.mp3", "dj-1.mp3").map { it to null })
        assertEquals(RadioCatalog(listOf("a.mp3"), listOf("dj-1.mp3")), c)
        assertNull(RadioRules.relative("/m/Radio", "/m/Radio2/a.mp3")); assertEquals("x/a.mp3", RadioRules.relative("/m/Radio/", "/m/Radio/x/a.mp3"))
    }

    @Test fun `indirizzi delle radio web`() {
        for (ok in listOf("https://radio.example/stream", " http://192.0.2.1:8000/live.mp3 ", "HTTPS://radio.example/")) assertNull(ok, Stations.check(ok))
        for (no in listOf("", "radio.example", "file:///sdcard/a.mp3", "ftp://x/y", "https://", "http://due parole/")) assertEquals(no, StationError.NOT_AN_ADDRESS, Stations.check(no))
        assertEquals(StationError.PLAYLIST, Stations.check("https://radio.example/ascolta.M3U?x=1"))
        assertEquals(StationError.CREDENTIALS, Stations.check("https://utente:segreto@radio.example/live"))
    }
}
