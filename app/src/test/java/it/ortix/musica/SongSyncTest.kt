// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica

import com.mardous.booming.R
import it.ortix.musica.sync.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.text.Normalizer

/** Lo stato di ogni brano, letto dal Syncthing finto passando da rete, indice, regole e conferme. */
class SongSyncTest {
    private val fake = FakeSyncthing()
    private val archive = FakeArchive()
    private val now = System.currentTimeMillis() / 1000
    private var clock = now * 1000
    private val root = "/storage/emulated/0/Sync"
    private val source by lazy { SyncthingSource(fake.link, archive) { clock }.apply { resume() } }

    @After fun stop() = fake.stop()

    private fun file(name: String, size: Long = 100, modified: Long = now - 600) = MusicFile("$root/$name", size, modified)
    private fun know(name: String, on: List<String> = listOf("TABLET"), size: Long = 100, modified: Long = now - 600, ignored: Boolean = false, temporary: Boolean = false, version: String = "IO:1", global: String = version) {
        fake.known[name] = FakeSyncthing.Known(size, modified, on, temporary, ignored, version, global)
    }
    private fun three() { fake.folders.getJSONObject(0).getJSONArray("devices").put(JSONObject().put("deviceID", "PC")) }
    private fun reload() { fake.event("ConfigSaved"); source.await() }
    private fun ask(name: String = "a.mp3") = source.song(file(name))
    private fun check(state: SongState, why: Int?, vararg has: Has, name: String = "a.mp3"): SongSync = ask(name).also {
        assertEquals(state, it.state); assertEquals(why, it.why?.id); if (has.isNotEmpty()) assertEquals(has.toList(), it.devices.map(DeviceHas::has))
    }

    @Test fun `presente ovunque, solo su alcuni, solo qui`() {
        know("a.mp3")
        check(SongState.COPIED, null, Has.NOW).let { assertEquals("Musica", it.folder); assertEquals(clock, it.at) }
        three(); reload()
        check(SongState.PARTIAL, R.string.sy_why_partial, Has.NOW, Has.PROBABLY)
        fake.online += "PC"; reload()
        check(SongState.PARTIAL, R.string.sy_why_partial, Has.NOW, Has.NOT_WANTED)
        know("a.mp3", on = listOf("TABLET", "PC")); reload()
        check(SongState.COPIED, null, Has.NOW, Has.NOW)
        know("a.mp3", on = emptyList()); reload()
        check(SongState.ONLY_HERE, R.string.sy_why_nobody, Has.NOT_WANTED, Has.NOT_WANTED)
        fake.folders.getJSONObject(0).put("devices", JSONArray("""[{"deviceID":"IO"}]""")); reload()
        check(SongState.ONLY_HERE, R.string.sy_why_alone)
    }

    @Test fun `una copia a metà non è una copia`() {
        know("a.mp3", temporary = true); fake.missing = 1; fake.remoteNeed += "a.mp3"
        check(SongState.MOVING, R.string.sy_why_sending, Has.RECEIVING)
    }

    @Test fun `prima della 2_2 mai la spunta e nessuna conferma salvata`() {
        fake.version = "v2.1.7"; know("a.mp3")
        check(SongState.DOUBTFUL, R.string.sy_why_doubtful, Has.PROBABLY)
        assertTrue(archive.saved.isEmpty())
    }

    @Test fun `ultimo stato noto con la sua ora, solo per la stessa versione`() {
        know("a.mp3"); check(SongState.COPIED, null)
        val then = clock
        clock += 3_600_000; fake.connected = false; know("a.mp3", on = emptyList()); reload()
        check(SongState.LAST_KNOWN, R.string.sy_why_last_known, Has.LAST_TIME).let { assertEquals(then, it.knownAt) }
        know("a.mp3", on = emptyList(), version = "IO:2"); reload()
        check(SongState.UNKNOWN, R.string.sy_why_probably, Has.PROBABLY)
        // Collegato, ma non dice più di averlo: la vecchia conferma cade.
        know("a.mp3", on = emptyList()); fake.connected = true; reload()
        check(SongState.ONLY_HERE, R.string.sy_why_nobody, Has.NOT_WANTED); assertTrue(archive.saved.isEmpty())
    }

    @Test fun `conflitto, sull'originale e sulla copia`() {
        val copy = "a.sync-conflict-20261226-101010-ABCDEFG.mp3"
        know("a.mp3"); know(copy)
        source.conflicts = setOf("$root/a.mp3")
        check(SongState.CONFLICT, R.string.sy_why_conflict, Has.NOW)
        check(SongState.CONFLICT, R.string.sy_why_conflict_copy, name = copy)
        assertEquals("a.mp3", SongJudge.original(copy)); assertNull(SongJudge.original("Sync-conflict.mp3")); assertNull(SongJudge.original("a.sync-conflict-ieri.mp3"))
    }

    @Test fun `errore, escluso, fuori, in pausa`() {
        know("a.mp3"); fake.errors["a.mp3"] = "permission denied"
        assertEquals(listOf("permission denied"), check(SongState.ERROR, R.string.sy_why_error).why!!.args)
        know("b.mp3", ignored = true); check(SongState.IGNORED, R.string.sy_why_ignored, Has.MISSING, name = "b.mp3")
        fake.ignores = listOf("/bozze", "bozze/**"); reload()
        check(SongState.IGNORED, R.string.sy_why_ignored, name = "bozze/c.mp3")
        assertEquals(SongState.OUTSIDE, source.song(MusicFile("/storage/emulated/0/Sync2/a.mp3", 1, 1)).state)
        fake.errors.clear(); fake.folders.getJSONObject(0).put("paused", true); reload()
        check(SongState.UNKNOWN, R.string.sy_why_paused)
    }

    @Test fun `file cambiato, non ancora visto o con un'altra versione altrove`() {
        check(SongState.ONLY_HERE, R.string.sy_why_not_seen)
        know("a.mp3", size = 99); reload(); check(SongState.ONLY_HERE, R.string.sy_why_changed)
        know("a.mp3", modified = now - 5000); reload(); check(SongState.UNKNOWN, R.string.sy_why_date)
        know("a.mp3", modified = now - 602); reload(); check(SongState.COPIED, null)
        know("a.mp3", global = "TABLET:2"); reload(); check(SongState.MOVING, R.string.sy_why_other_version)
    }

    @Test fun `dispositivi in pausa o che non condividono`() {
        know("a.mp3", on = emptyList()); fake.remote = "notSharing"
        check(SongState.ONLY_HERE, R.string.sy_why_nobody, Has.NOT_SHARING)
    }

    @Test fun `nomi con caratteri speciali`() {
        val names = listOf("Però & così.mp3", "100% #1 [live] + bis?.mp3", "L'altra «metà».flac", "日本語 🎵.ogg", "a;b=c|d.mp3", "Sigur Rós/( )/Ágætis byrjun.m4a", "spazi  doppi .mp3")
        for (n in names) { know(n); check(SongState.COPIED, null, name = n) }
        // Un accento scritto in due caratteri, come fa un Mac.
        val nfd = Normalizer.normalize("Perché.mp3", Normalizer.Form.NFD); know("Perché.mp3")
        check(SongState.COPIED, null, name = nfd)
        val copy = "Però [1].sync-conflict-20261226-101010-ABCDEFG.mp3"
        assertEquals("Però [1].mp3", SongJudge.original(copy))
    }

    @Test fun `una risposta si chiede una volta sola, finché un evento non la smentisce`() {
        know("a.mp3"); know("b.mp3"); ask("a.mp3"); ask("b.mp3")
        val before = fake.total(); repeat(50) { ask("a.mp3"); ask("b.mp3") }
        assertEquals(before, fake.total())
        know("a.mp3", on = emptyList()); fake.event("LocalIndexUpdated", "folder" to "cal", "filenames" to JSONArray(listOf("a.mp3")))
        val files = fake.count("db/file")
        source.await().let { assertFalse(it.everything); assertEquals(setOf("$root/a.mp3"), it.paths) }
        assertEquals(SongState.ONLY_HERE, ask("a.mp3").state); assertEquals(SongState.COPIED, ask("b.mp3").state)
        assertEquals("riletto solo quello cambiato", files + 1, fake.count("db/file"))
        fake.event("ItemFinished", "folder" to "cal", "item" to "nuovo.mp3", "type" to "file", "error" to null)
        assertEquals(listOf("$root/nuovo.mp3"), source.await().arrived)
    }

    @Test fun `la cartella dice con chi è condivisa, che cosa arriva e che cosa non va`() {
        know("Note/a.mp3"); three(); fake.needHere = 3
        fake.need = listOf("Note/nuovo.mp3" to 1000L, "Note/copertina.jpg" to 5L, "Altro/x.mp3" to 7L); fake.errors["Note/a.mp3"] = "disco pieno"
        val f = source.folder(MusicFolder("$root/Note", Signals(Marker("cal")), listOf(MusicFile("a.mp3", 100, now - 600), MusicFile("a.sync-conflict-20261226-101010-ABCDEFG.mp3", 1, 1))))
        assertEquals(StState.SYNCING, f.view.state)
        assertEquals(listOf("nuovo.mp3" to 1000L), f.incoming); assertEquals(1000L, f.incomingBytes); assertEquals(3, f.missingHere)
        assertEquals(1, f.conflicts); assertEquals(mapOf("Note/a.mp3" to "disco pieno"), f.errors); assertEquals("Note/ultimo.mp3", f.last!!.first)
        assertEquals(listOf("Tablet di prova" to true, "Computer" to false), f.peers.map { it.name to it.connected }); assertNull(f.peers[1].lastSeen); assertNotNull(f.peers[0].lastSeen)
        // Una cartella ancora senza brani ma con musica in arrivo si vede lo stesso.
        assertEquals(2, source.arriving(emptyList()).single().incoming.size)
    }

    @Test fun `il riepilogo di un gruppo è lo stato peggiore`() {
        fun s(x: SongState) = SongSync(x)
        val g = GroupSync.of(List(5) { s(SongState.COPIED) } + s(SongState.PARTIAL) + s(SongState.ONLY_HERE) + s(SongState.ONLY_HERE))
        assertEquals(SongState.ONLY_HERE, g.worst); assertEquals(2, g.counts[SongState.ONLY_HERE]); assertEquals(8, g.total)
        assertEquals(SongState.UNKNOWN, GroupSync.of(listOf(s(SongState.COPIED), s(SongState.UNKNOWN))).worst)
        assertEquals(SongState.COPIED, GroupSync.of(listOf(s(SongState.COPIED))).worst); assertNull(GroupSync.of(emptyList()).worst)
    }

    @Test fun `forme e parole diverse per ogni stato`() {
        assertEquals(SongState.entries.size, SongState.entries.map { it.icon }.toSet().size)
        assertEquals(SongState.entries.size, SongState.entries.map { it.label }.toSet().size)
        assertEquals(listOf(SongState.COPIED), SongState.entries.filter { it.color == R.color.sync_green })
        assertEquals(HeadKind.entries.size, HeadKind.entries.map { it.title }.toSet().size)
    }
}
