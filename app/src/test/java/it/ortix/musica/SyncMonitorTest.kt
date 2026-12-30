// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica

import com.mardous.booming.R
import it.ortix.musica.sync.*
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/** Il giro completo: indicatore, righe lette a gruppi, eventi, e silenzio quando l'app non si vede. */
class SyncMonitorTest {
    private val fake = FakeSyncthing()
    private val archive = FakeArchive()
    private val now = System.currentTimeMillis() / 1000
    private val root = "/storage/emulated/0/Sync"
    private val arrived = CopyOnWriteArrayList<String>()
    @Volatile private var library = listOf<MusicFolder>()
    @Volatile private var link: StLink? = fake.link
    private val monitor = SyncMonitor({ library }, { link?.let { SyncthingSource(it, archive) } }, archive, { arrived += it }, pace = 20)

    @After fun stop() = fake.stop()

    private fun songs(n: Int, on: List<String> = listOf("TABLET")) {
        val names = List(n) { "Artista ${it / 100}/Album ${it / 10}/Però $it.mp3" }
        for (x in names) fake.known[x] = FakeSyncthing.Known(100, now - 600, on)
        library = listOf(MusicFolder(root, Signals(Marker("cal")), names.map { MusicFile(it, 100, now - 600) }))
    }
    private fun path(i: Int) = "$root/Artista ${i / 100}/Album ${i / 10}/Però $i.mp3"
    private suspend fun until(what: String, ok: () -> Boolean) = withTimeoutOrNull(20_000) { while (!ok()) delay(10) } ?: fail("Tempo scaduto: $what, ${head()}")
    private fun head() = Headline.of(monitor.overview.value)
    /** Riletto solo il file cambiato. Cartella e riga visibile possono chiederlo nello stesso istante: allora le letture sono due, mai di più. */
    private fun once(before: Int) = fake.count("db/file").let { assertTrue("$it letture", it - before in 1..2) }
    private fun live(block: suspend CoroutineScope.() -> Unit) = runBlocking(Dispatchers.Default) { val w = launch { monitor.watch() }; try { block() } finally { w.cancelAndJoin() } }

    @Test fun `senza chiave solo il segnale, mai la spunta e nessuna richiesta`() = live {
        link = null; songs(3)
        until("letto") { head().kind == HeadKind.UNVERIFIED }
        assertTrue(head().noKey); assertEquals(R.string.hd_unverified, head().kind.title)
        monitor.song(path(0))!!.let { assertEquals(SongState.UNKNOWN, it.state); assertEquals(R.string.sy_why_no_key, it.why!!.id) }
        assertEquals(0, fake.total())
    }

    @Test fun `aggiornata, poi un brano in arrivo, poi arrivato`() = live {
        songs(20)
        until("aggiornata") { head().kind == HeadKind.UPDATED }
        assertEquals(listOf("Tablet di prova"), head().names)
        assertFalse(monitor.arriving(listOf(path(0))))
        fake.need = listOf("Artista 0/Album 0/nuovo.mp3" to 3000L); fake.needHere = 1; fake.event("RemoteIndexUpdated", "folder" to "cal")
        until("in arrivo") { head().let { it.kind == HeadKind.SYNCING && it.songs == 1 && it.bytes == 3000L } }
        assertTrue(monitor.arriving(listOf(path(0)))); assertFalse(monitor.arriving(listOf(path(15)))); assertTrue(monitor.arriving(emptyList(), "$root/Artista 0"))
        fake.need = emptyList(); fake.needHere = 0
        fake.event("ItemFinished", "folder" to "cal", "item" to "Artista 0/Album 0/nuovo.mp3", "type" to "file", "error" to null)
        until("arrivato") { arrived == listOf("$root/Artista 0/Album 0/nuovo.mp3") && head().kind == HeadKind.UPDATED }
    }

    @Test fun `spento, chiave rifiutata, ripreso`() = live {
        songs(3)
        until("aggiornata") { head().kind == HeadKind.UPDATED }
        until("spunta") { monitor.song(path(0))?.state == SongState.COPIED }
        link = StLink(false, fake.port, null, "un'altra-chiave"); monitor.recheck()
        until("chiave") { head().kind == HeadKind.KEY }
        // Quello che si sapeva resta nei dettagli, con la sua ora: l'icona non è più la spunta.
        monitor.song(path(0))!!.let { assertEquals(SongState.UNKNOWN, it.state); assertEquals(Has.LAST_TIME, it.devices.single().has); assertNotNull(it.knownAt) }
        link = fake.link; monitor.recheck(); until("ripreso") { head().kind == HeadKind.UPDATED }
        val good = head().good
        fake.stop(); until("spento") { head().kind == HeadKind.OFF }
        assertEquals(SongState.UNKNOWN, monitor.song(path(0))!!.state); assertTrue(head().good!! >= good!!)
    }

    @Test fun `scollegati, conflitti, errori, in pausa, non sincronizzata`() = live {
        songs(3); fake.connected = false
        until("scollegati") { head().kind == HeadKind.OFFLINE }
        fake.connected = true; fake.event("DeviceConnected", "id" to "TABLET"); until("di nuovo aggiornata") { head().kind == HeadKind.UPDATED }
        val before = library
        val copy = "a.sync-conflict-20261226-101010-ABCDEFG.mp3"; fake.known[copy] = FakeSyncthing.Known(100, now - 600, listOf("TABLET"))
        library = listOf(MusicFolder(root, before[0].signals, before[0].files + MusicFile(copy, 100, now - 600))); monitor.libraryChanged()
        until("conflitto") { head().let { it.kind == HeadKind.CONFLICT && it.conflicts == 1 } }
        fake.errors["x.mp3"] = "disco pieno"; fake.event("FolderErrors", "folder" to "cal"); until("errore") { head().let { it.kind == HeadKind.PROBLEM && it.errors == 1 } }
        fake.errors.clear(); library = before; monitor.libraryChanged(); fake.folders.getJSONObject(0).put("paused", true); fake.event("ConfigSaved"); until("pausa") { head().kind == HeadKind.PAUSED }
        fake.folders = JSONArray(); fake.event("ConfigSaved")
        until("segnale rimasto da prima") { head().let { it.kind == HeadKind.NONE && it.outside == 1 } }
        library = listOf(MusicFolder("/storage/emulated/0/Music", Signals(), before[0].files)); monitor.libraryChanged(); fake.event("ConfigSaved")
        until("fuori") { head().kind == HeadKind.NONE }
        until("icona fuori") { monitor.song("/storage/emulated/0/Music/Artista 0/Album 0/Però 0.mp3")?.state == SongState.OUTSIDE }
    }

    @Test fun `prima della 2_2 non manca niente, ma non è aggiornata`() = live {
        fake.version = "v2.1.7"; songs(3)
        until("qui c'è tutto") { head().kind == HeadKind.HERE }
        until("dubbio") { monitor.song(path(0))?.state == SongState.DOUBTFUL }
    }

    @Test fun `libreria grande, una lettura per brano e niente quando l'app non si vede`() {
        songs(5000)
        live {
            until("aggiornata") { head().kind == HeadKind.UPDATED }
            assertEquals(5000, fake.count("db/file"))
            // Uno scorrimento veloce: ogni riga chiede il suo stato molte volte, dal filo principale.
            val start = System.nanoTime()
            repeat(20) { for (i in 0 until 5000) monitor.song(path(i)) }
            val each = (System.nanoTime() - start) / 100_000
            println("Lettura di uno stato già noto o in coda: $each ns"); assertTrue("$each ns", each < 200_000)
            until("tutte lette") { (0 until 5000).all { monitor.song(path(it))?.state == SongState.COPIED } }
            assertEquals("nessuna rilettura", 5000, fake.count("db/file"))
            assertEquals(SongState.COPIED, GroupSync.of(monitor.songs(monitor.under(root)).filterNotNull()).worst)
            // Un brano cambia: si rilegge quello, e il riepilogo del gruppo peggiora.
            fake.known[path(7).removePrefix("$root/")] = FakeSyncthing.Known(100, now - 600, emptyList())
            fake.event("LocalIndexUpdated", "folder" to "cal", "filenames" to JSONArray(listOf(path(7).removePrefix("$root/"))))
            until("cambiato") { monitor.song(path(7))?.state == SongState.ONLY_HERE }
            once(5000)
            assertEquals(SongState.ONLY_HERE, GroupSync.of(monitor.songs(monitor.under(root)).filterNotNull()).worst)
        }
        Thread.sleep(200)
        val before = fake.total(); monitor.song(path(1)); monitor.recheck(); fake.event("ConfigSaved"); Thread.sleep(1500)
        assertEquals("ad app chiusa silenzio", before, fake.total())
    }

    @Test fun `riaprendo si riparte dagli eventi persi`() {
        songs(50)
        live { until("aggiornata") { head().kind == HeadKind.UPDATED }; until("spunta") { monitor.song(path(3))?.state == SongState.COPIED } }
        fake.known[path(3).removePrefix("$root/")] = FakeSyncthing.Known(100, now - 600, emptyList())
        fake.event("LocalIndexUpdated", "folder" to "cal", "filenames" to JSONArray(listOf(path(3).removePrefix("$root/"))))
        live { until("riletto") { monitor.song(path(3))?.state == SongState.ONLY_HERE }; once(50) }
        // Syncthing è ripartito: i numeri degli eventi ricominciano e si rilegge tutto.
        fake.started = "2026-12-26T11:00:00Z"
        live { until("da capo") { fake.count("db/file") >= 101 } }
    }
}
