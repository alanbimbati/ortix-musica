// Ortix Musica, GPL-3.0-or-later. Solo dati inventati.
package it.ortix.musica

import it.ortix.musica.ascolti.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

class ListensTest {
    private val root = Files.createTempDirectory("ortix-ascolti").toFile()

    @After fun clean() { root.deleteRecursively() }

    private var time = 1_800_000_000_000L
    private fun store(name: String) = ListenStore(File(root, name), name) { time++ }
    private fun shared(name: String = "cartella") = File(root, name).apply { mkdirs() }
    private fun listen(ts: Long, track: String = "Brano", duration: Long = 200_000) =
        NewListen(ts, "Artista finto", track, "Disco finto", durationMs = duration)

    // l'ascolto valido

    private class Player(var saved: Listening? = null) {
        val recorded = mutableListOf<NewListen>()
        var wall = 1_000_000L
        var at = 0L
        var fail = false

        fun start() = ListenTracker(saved, { wall }, { saved = it }) { if (fail) throw IOException("disco pieno"); recorded += it }
        fun run(tracker: ListenTracker, ms: Long) { at += ms; wall += ms; tracker.tick(at) }
    }

    private val song = Track("1", "Artista finto", "Brano", durationMs = 200_000)

    private fun Player.playing(position: Long = 0, track: Track = song): ListenTracker = start().also {
        it.track(track, position, false, at)
        it.playing(true, position, at)
    }

    @Test fun `la soglia è quella di Ortix Scrobbler`() {
        assertEquals(100_000, ListenTracker.threshold(200_000))
        assertEquals(240_000, ListenTracker.threshold(3_600_000))
        assertEquals(29_400, ListenTracker.threshold(40_000))
        assertEquals(30_000, ListenTracker.threshold(0))
    }

    @Test fun `un ascolto valido si conta una volta sola, fra pause e salti`() {
        val p = Player()
        val t = p.playing()
        p.run(t, 99_000)
        assertTrue(p.recorded.isEmpty())
        t.playing(false, 99_000, p.at)
        p.run(t, 600_000) // in pausa il tempo non conta
        assertTrue(p.recorded.isEmpty())
        t.playing(true, 99_000, p.at)
        p.run(t, 1_000)
        assertEquals(1, p.recorded.size)
        assertEquals(1_000_000L, p.recorded[0].ts)
        t.seek(20_000, p.at)
        p.run(t, 150_000)
        t.track(song, 170_000, false, p.at) // la coda cambia sotto lo stesso brano
        p.run(t, 30_000)
        assertEquals(1, p.recorded.size)
    }

    @Test fun `saltare avanti non vale, e un brano troppo breve non si conta`() {
        val p = Player()
        val t = p.playing()
        p.run(t, 5_000)
        t.seek(190_000, p.at)
        p.run(t, 10_000)
        t.track(Track("2", "Artista finto", "Corto", durationMs = 20_000), 0, false, p.at)
        p.run(t, 20_000)
        t.track(null, 0, false, p.at)
        assertTrue(p.recorded.isEmpty())
    }

    @Test fun `ripetere il brano e tornare all'inizio sono ascolti distinti`() {
        val p = Player()
        val t = p.playing()
        p.run(t, 200_000)
        t.track(song, 0, true, p.at)
        p.run(t, 120_000)
        t.seek(0, p.at)
        p.run(t, 120_000)
        assertEquals(3, p.recorded.size)
        assertEquals(3, p.recorded.map { it.ts }.distinct().size)
    }

    @Test fun `dopo un riavvio riprende lo stesso ascolto, con la stessa ora di inizio`() {
        val p = Player()
        var t = p.playing()
        p.run(t, 60_000)
        // il processo muore; il lettore ripristina la coda un po' indietro
        p.wall += 3_600_000
        t = p.playing(position = 55_000)
        p.run(t, 39_000)
        assertTrue(p.recorded.isEmpty())
        p.run(t, 1_000)
        assertEquals(1_000_000L, p.recorded.single().ts)
        // secondo riavvio, ad ascolto già contato
        t = p.playing(position = 100_000)
        p.run(t, 100_000)
        assertEquals(1, p.recorded.size)
    }

    @Test fun `ricominciato dall'inizio dopo un riavvio non eredita il tempo di prima`() {
        val p = Player()
        var t = p.playing()
        p.run(t, 90_000)
        t = p.playing(position = 0)
        p.run(t, 20_000)
        assertTrue(p.recorded.isEmpty())
    }

    @Test fun `se la scrittura fallisce si ritenta con la stessa ora`() {
        val p = Player()
        val t = p.playing()
        p.fail = true
        p.run(t, 150_000)
        p.fail = false
        p.run(t, 1_000)
        assertEquals(1_000_000L, p.recorded.single().ts)
    }

    // l'archivio

    @Test fun `registrare due volte, anche dopo un riavvio, non crea doppioni`() {
        val a = store("telefono")
        assertTrue(a.record(listen(1000)))
        assertFalse(a.record(listen(1000)))
        assertFalse(store("telefono").record(listen(1000)))
        assertEquals(1, store("telefono").plays().size)
    }

    @Test fun `una riga troncata da un arresto non rovina la successiva`() {
        val a = store("telefono")
        a.record(listen(1000))
        File(root, "telefono/miei").listFiles()!!.single().appendText("{\"v\":1,\"id\":\"mez")
        val again = store("telefono")
        again.record(listen(500_000, "Dopo"))
        assertEquals(listOf("Dopo", "Brano"), store("telefono").plays().map { it.track })
    }

    @Test fun `senza cartella registra, e scegliendola dopo ci scrive tutto una volta sola`() {
        val a = store("telefono")
        a.record(listen(1000))
        val dir = shared()
        a.sync(FileSyncFolder(dir))
        a.sync(FileSyncFolder(dir))
        val lines = dir.listFiles()!!.single().readLines()
        assertEquals(2, lines.size) // il nome del dispositivo e l'ascolto
        assertEquals(0, a.pending())
        // riavvio, e cartella scelta di nuovo
        store("telefono").sync(FileSyncFolder(dir))
        assertEquals(2, dir.listFiles()!!.single().readLines().size)
    }

    @Test fun `la copia si dice riuscita solo rileggendola`() {
        val a = store("telefono")
        repeat(300) { a.record(listen(1_000_000L * it, "Brano $it")) }
        val dir = shared()
        assertEquals(301, a.missing(FileSyncFolder(dir)))
        a.sync(FileSyncFolder(dir))
        assertEquals(0, a.missing(FileSyncFolder(dir)))
        // Una copia rovinata dopo la scrittura si riconosce, e il giro dopo la completa.
        val copy = dir.listFiles()!!.first { it.length() > 1000 }
        copy.writeBytes(copy.readBytes().copyOf(copy.length().toInt() / 2))
        val lost = a.missing(FileSyncFolder(dir))
        assertTrue(lost > 0)
        a.sync(FileSyncFolder(dir))
        assertEquals(0, a.missing(FileSyncFolder(dir)))
        assertEquals(300, a.plays().size)
    }

    @Test fun `la cartella che non c'è non perde niente`() {
        val a = store("telefono")
        a.record(listen(1000))
        assertThrows(IOException::class.java) { a.sync(FileSyncFolder(File(root, "assente/Ascolti"), create = true)) }
        assertEquals(1, a.plays().size)
        val dir = File(shared("Music"), "Ascolti")
        a.sync(FileSyncFolder(dir, create = true))
        assertEquals(1, dir.listFiles()!!.size)
    }

    @Test fun `due dispositivi convergono, lo stesso ascolto conta uno e quelli distinti restano`() {
        val dir = FileSyncFolder(shared())
        val a = store("telefono")
        val b = store("tablet")
        a.record(listen(1_000_000))
        b.record(listen(1_002_000)) // visto anche dal secondo: uno solo
        a.record(listen(2_000_000))
        a.record(listen(2_100_000)) // stesso dispositivo: due, appena la soglia lo permette
        b.record(listen(9_000_000, "Altro"))
        a.sync(dir); b.sync(dir); a.sync(dir); b.sync(dir)
        assertEquals(a.plays(), b.plays())
        assertEquals(4, a.plays().size)
        assertEquals(setOf("telefono", "tablet"), a.devices().values.toSet())
        assertEquals(2, shared().listFiles()!!.size)

        // correzione, preferito e cancellazione arrivano all'altro
        val play = b.plays().first { it.track == "Altro" }
        b.edit(play, "Artista finto", "Altro corretto", null)
        b.setLoved("Artista finto", "Brano", true)
        b.delete(b.plays().last())
        b.sync(dir); a.sync(dir)
        assertEquals(a.plays(), b.plays())
        assertEquals(3, a.plays().size)
        assertTrue(a.plays().any { it.track == "Altro corretto" })
        assertEquals(1, a.loved().size)
    }

    // importazione

    private val csv = "timeHuman,timeMs,artist,track,album,albumArtist,durationMs,mediaPlayerPackage,mediaPlayerName,mediaPlayerVersion,event\n" +
        "x,1700000000000,Artista finto,\"Uno, \"\"due\"\"\",Disco,,200000,it.finta,Finta,1,scrobble\n" +
        "x,1700000040000,Artista finto,\"Uno, \"\"due\"\"\",Disco,,200000,it.finta,Finta,1,scrobble\n" +
        "x,1700000500000,Artista finto,Tre,,,null,,,,scrobble\n" +
        "x,1700000500000,Artista finto,Tre,,,null,,,,love\n" +
        "riga rotta\n"

    private val jsonl = """{"timeHuman":"x","timeMs":1700000000000,"event":"scrobble","artist":"Artista finto","track":"Uno, \"due\"","album":"Disco","durationMs":200000}""" + "\n" +
        """{"timeHuman":"x","timeMs":1700000900000,"event":"scrobble","artist":"Artista finto","track":"Quattro"}"""

    @Test fun `l'anteprima non cambia niente e ripetere l'importazione non raddoppia`() {
        val a = store("telefono")
        val read = Importer.read(csv.toByteArray())
        assertEquals(1, read.bad)
        val preview = a.preview(read.events)
        assertEquals(3, preview.plays)
        assertEquals(4, preview.events.size)
        assertEquals(1700000000000, preview.from)
        assertTrue(a.plays().isEmpty())

        assertEquals(4, a.import(read.events))
        assertEquals(0, a.import(read.events))
        assertEquals(0, store("telefono").import(Importer.read(csv.toByteArray()).events))
        assertEquals(3, a.plays().size) // due ascolti a 40 secondi restano due
        assertEquals(1, a.loved().size)

        // l'altro formato, con un ascolto in comune e uno nuovo
        assertEquals(1, a.import(Importer.read(jsonl.toByteArray()).events))
        assertEquals(4, a.plays().size)
    }

    @Test fun `un ascolto importato e uno registrato qui nello stesso momento contano uno`() {
        val a = store("telefono")
        a.record(NewListen(1700000501000, "artista FINTO", "Tre"))
        val read = Importer.read(csv.toByteArray()).events
        assertEquals(2, a.preview(read).plays) // solo i due che qui non c'erano
        a.import(read)
        assertEquals(3, a.plays().size)
        assertEquals(1, a.plays().count { it.track == "Tre" })
    }

    @Test fun `la cartella di Ortix Scrobbler si importa senza toccarla`() {
        val scrobbler = shared("scrobbler")
        val other = store("scrobbler-finto")
        other.record(listen(1000))
        other.record(listen(900_000, "Due"))
        other.sync(FileSyncFolder(scrobbler))
        val file = scrobbler.listFiles()!!.single()
        val before = file.readBytes() to file.lastModified()

        val a = store("telefono")
        a.import(Importer.read(file.readBytes()).events)
        a.import(Importer.read(file.readBytes()).events)
        assertEquals(2, a.plays().size)
        assertArrayEquals(before.first, file.readBytes())
        assertEquals(before.second, file.lastModified())
    }

    @Test fun `l'esportazione si reimporta senza perdite né doppioni`() {
        val a = store("telefono")
        a.record(listen(1000))
        a.record(listen(900_000, "Due"))
        a.delete(a.plays().first())
        val copy = a.export()
        val b = store("nuovo")
        b.import(Importer.read(copy).events)
        b.import(Importer.read(copy).events)
        assertEquals(a.plays(), b.plays())
        assertEquals(0, a.import(Importer.read(copy).events))
    }

    @Test fun `un file qualunque non diventa ascolti`() {
        assertTrue(Importer.read("ciao\nmondo, sì\n".toByteArray()).events.isEmpty())
        assertTrue(Importer.read("{\"a\":1}\n".toByteArray()).events.isEmpty())
        assertTrue(Importer.read(ByteArray(0)).events.isEmpty())
    }
}
