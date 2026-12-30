// Da Ortix Note e Ortix Calendario. GPL-3.0-or-later.
package it.ortix.musica

import com.mardous.booming.R
import it.ortix.musica.sync.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Riconoscimento di Syncthing: segnale, chiave, stati onesti prima e dopo la 2.2. */
class SyncthingTest {
    private val fake = FakeSyncthing()
    private val now = System.currentTimeMillis() / 1000
    private val key get() = fake.key
    private val link get() = fake.link

    @After fun stop() = fake.stop()

    private val marked = Signals(Marker("cal"))
    private fun file(name: String = "a.mp3", age: Long = 600, size: Long = 100) = MusicFile(name, size, now - age)
    private fun know(vararg f: MusicFile, on: List<String> = listOf("TABLET")) = f.forEach { fake.known["Note/${it.path}"] = FakeSyncthing.Known(it.size, it.modified, on) }
    private fun check(s: Signals = marked, path: String? = "/storage/emulated/0/Sync/Note", f: List<MusicFile> = listOf(file()), l: StLink? = link) = Syncthing.check(s, path, f, l).also { v ->
        // Vale per ogni prova: mai uno stato positivo senza avviso sui file ignorati, e mai l'avviso a vuoto.
        val positive = v.state == StState.UPDATED || v.details.any { it.id in setOf(R.string.st_has_all, R.string.st_maybe, R.string.st_confirmed_some, R.string.st_nothing_missing) }
        assertEquals("avviso in $v", positive, v.warning != null)
    }

    @Test fun `senza chiave conta solo il segnale e non si usa la rete`() {
        val v = check(l = null)
        assertEquals(StState.LINKED, v.state); assertFalse(v.confirmed)
        assertEquals(StState.NONE, check(Signals(), l = null).state)
        assertTrue(fake.requests.isEmpty())
    }

    @Test fun `aggiornata solo se il dispositivo dichiara ogni file`() {
        know(file())
        val v = check()
        assertEquals(StState.UPDATED, v.state); assertEquals(listOf("Tablet di prova"), v.devices); assertTrue(v.confirmed)
        // 100% per Syncthing, ma quel file là non c'è: per esempio è escluso da un filtro.
        val two = listOf(file(), file("escluso.mp3")); know(two[1], on = emptyList())
        check(f = two).let { assertEquals(StState.LINKED, it.state); assertEquals(Msg(R.string.st_confirmed_some, listOf(1, 2), "Tablet di prova"), it.details.single()) }
        // Una copia ancora in arrivo non vale.
        fake.known["Note/escluso.mp3"] = FakeSyncthing.Known(100, two[1].modified, listOf("TABLET"), temporary = true)
        assertEquals(StState.LINKED, check(f = two).state)
        assertTrue("solo letture", fake.requests.all { it.first == "GET" })
    }

    @Test fun `prima della 2_2 non si dice mai aggiornata`() {
        know(file())
        for (old in listOf("v2.1.9", "v1.30.0", "v2.1.10-rc.1")) {
            fake.version = old
            check().let {
                assertEquals(old, StState.LINKED, it.state); assertTrue(it.devices.isEmpty())
                assertEquals(listOf(R.string.st_maybe, R.string.st_old_version), it.details.map(Msg::id))
            }
        }
        fake.version = "sconosciuta"; assertEquals(R.string.st_odd_version, check().details.last().id)
        fake.version = ""; assertEquals(StState.LINKED, check().state)
        for (new in listOf("v2.2.0", "v2.10.0", "v3.0.0")) { fake.version = new; assertEquals(new, StState.UPDATED, check().state) }
    }

    @Test fun `file cambiato o che Syncthing non conosce`() {
        val f = file(age = 5); know(f)
        assertEquals(StState.UPDATED, check(f = listOf(f)).state)
        assertEquals("modifica recente", StState.SYNCING, check(f = listOf(MusicFile(f.path, 101, now - 5))).state)
        assertEquals("stessa dimensione, altra data", StState.SYNCING, check(f = listOf(MusicFile(f.path, 100, now - 3))).state)
        fake.known.clear()
        assertEquals("ignorato da tempo", StState.LINKED, check(f = listOf(file())).state)
        assertEquals(R.string.st_unknown_files, check(f = listOf(file())).details.first().id)
    }

    @Test fun `cartella vuota o troppo grande non è aggiornata`() {
        assertEquals(StState.LINKED, check(f = emptyList()).state)
        val many = List(Syncthing.MAX_FILES + 1) { file("$it.mp3") }; know(*many.toTypedArray())
        check(f = many).let { assertEquals(StState.LINKED, it.state); assertTrue(it.details.any { d -> d.id == R.string.st_too_many }) }
    }

    @Test fun `sincronizzazione incompleta, in un verso e nell'altro`() {
        know(file())
        fake.missing = 2
        check().let { assertEquals(StState.SYNCING, it.state); assertEquals(listOf(Msg(R.string.st_missing_many, listOf(2), "Tablet di prova")), it.details) }
        fake.connected = false; fake.remote = "unknown"
        check().let { assertEquals("nulla si muove", StState.LINKED, it.state); assertEquals(Msg(R.string.st_offline_missing, listOf(2), "Tablet di prova"), it.details.single()) }
        fake.missing = 0
        check().let { assertEquals("scollegato: non si può confermare", StState.LINKED, it.state); assertEquals(R.string.st_has_all, it.details.single().id) }
        fake.connected = true; fake.remote = "valid"; fake.needHere = 1
        assertEquals(StState.SYNCING, check().state)
    }

    @Test fun `un dispositivo ha tutto e a un altro manca qualcosa`() {
        know(file())
        fake.folders.getJSONObject(0).getJSONArray("devices").put(JSONObject().put("deviceID", "PC"))
        fake.missingFor["PC"] = 2; fake.online += "PC"; fake.connected = false
        check().let { assertEquals(StState.SYNCING, it.state); assertTrue(it.details.any { d -> d.id == R.string.st_has_all }); assertEquals(R.string.st_ignored, it.warning) }
    }

    @Test fun `in pausa, non accettata, non condivisa, sconosciuta`() {
        know(file())
        fake.remote = "notSharing"; check().let { assertEquals(StState.LINKED, it.state); assertEquals(R.string.st_not_accepted, it.details.single().id) }
        fake.folders.getJSONObject(0).put("paused", true); assertEquals(StState.LINKED, check().state)
        fake.folders.getJSONObject(0).put("paused", false).put("devices", JSONArray("""[{"deviceID":"IO"}]""")); assertEquals(StState.LINKED, check().state)
        // Un segnale rimasto da un vecchio collegamento non basta se Syncthing dice di non conoscere la cartella.
        assertEquals(StState.NONE, check(path = "/storage/emulated/0/Altra").state)
        assertEquals("nome simile", StState.NONE, check(path = "/storage/emulated/0/Sync2").state)
    }

    @Test fun `spento e chiave errata`() {
        val wrong = check(l = StLink(false, fake.port, null, "un'altra-chiave"))
        assertEquals(StState.LINKED, wrong.state); assertEquals(StTrouble.WRONG_KEY, wrong.trouble); assertFalse(wrong.confirmed)
        assertThrows(WrongKey::class.java) { StClient.link(fake.port, "un'altra-chiave") }
        val l = link
        fake.stop()
        assertEquals(StState.OFF, check(l = l).state)
        assertThrows(java.io.IOException::class.java) { StClient.link(l.port, key) }
    }

    @Test fun `il primo contatto non manda la chiave`() {
        StClient.link(fake.port, key)
        assertEquals("noauth/health" to null, fake.requests.first().let { it.second.removePrefix("/rest/") to it.third })
        assertFalse(link.toString().contains(key))
    }

    @Test fun `segnale nella cartella superiore e identificativo`() {
        val top = Files.createTempDirectory("memoria").toFile(); val leaf = File(top, "Sync/Dentro/Calendario").apply { mkdirs() }
        assertFalse(Signals.above(leaf, top))
        File(top, "Sync/.stfolder").mkdir(); assertTrue(Signals.above(leaf, top))
        assertFalse("il segnale nella cartella stessa non è sopra", Signals.above(File(top, "Sync"), top))
        assertEquals("calendario", Signals.folderId("# This directory is a Syncthing folder marker.\n# Do not delete.\n\nfolderID: calendario\ncreated: 2026-12-25T09:40:00+01:00\n"))
        assertNull(Signals.folderId(""))
        assertTrue(Signals.incoming(".syncthing.a.ics.tmp")); assertTrue(Signals.conflict("a.sync-conflict-20261225-101010-ABCDEFG.ics"))
        top.deleteRecursively()
    }

    @Test fun `le cartelle seguono il segnale più vicino`() {
        val m = "/storage/emulated/0"
        fun files(vararg p: String) = p.map { MusicFile(it, 1, 1) }
        val marks = setOf("$m/Music/Radio/.stfolder", "$m/Sync/.stfolder")
        val g = MusicFolders.group(files("$m/Music/a.mp3", "$m/Music/Radio/parlati/b.mp3", "$m/Music/Altro/Disco/f.mp3", "$m/Sync/x/y/c.mp3", "$m/d.mp3", "/storage/1A2B-3C4D/Musica/Rock/e.mp3")) { it in marks }
        // Music contiene già una cartella di Syncthing: si propone Music/Altro, non Music intera.
        assertEquals(setOf("$m/Music", "$m/Music/Altro", "$m/Music/Radio", "$m/Sync", m, "/storage/1A2B-3C4D/Musica"), g.keys)
        assertEquals("$m/Sync", MusicFolders.syncRoot("$m/Sync/x/y", { it in marks }))
        assertNull(MusicFolders.syncRoot("$m/Music", { it in marks }))
        assertEquals("segnale nella radice", m, MusicFolders.syncRoot("$m/Music/A", { it == "$m/.stfolder" }))
        assertEquals("/storage/emulated/0", MusicFolders.volume("/sdcard/Music/a.mp3"))
    }

    @Test fun `chiave da un'esportazione, solo quella`() {
        val xml = """<configuration><folder id="cal"><apikey>non-questa-qui</apikey></folder><gui enabled="true" tls="true"><address>127.0.0.1:8384</address><apikey>$key</apikey></gui></configuration>"""
        val zip = ByteArrayOutputStream().also { o -> ZipOutputStream(o).use { z -> for ((n, t) in listOf("key.pem" to "segreto", "config.xml" to xml)) { z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()) } } }.toByteArray()
        assertEquals(key, Syncthing.keyFromExport(zip.inputStream())); assertEquals(key, Syncthing.keyFromExport(xml.byteInputStream()))
        assertNull(Syncthing.keyFromExport("altro".byteInputStream()))
        assertNull(Syncthing.cleanKey("due parole qui")); assertEquals(key, Syncthing.cleanKey(" $key\n"))
    }
}
