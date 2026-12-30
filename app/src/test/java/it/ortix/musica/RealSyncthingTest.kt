// Impalcatura da Ortix Note e Ortix Calendario. GPL-3.0-or-later.
package it.ortix.musica

import com.mardous.booming.R
import it.ortix.musica.ascolti.FileSyncFolder
import it.ortix.musica.ascolti.ListenStore
import it.ortix.musica.ascolti.NewListen
import it.ortix.musica.sync.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.Files

/**
 * Due istanze vere di Syncthing, isolate: configurazione temporanea, solo 127.0.0.1, nessun annuncio.
 * Si attiva con `ORTIX_SYNCTHING=1 ./gradlew testDebugUnitTest --tests '*RealSyncthing*'`.
 */
class RealSyncthingTest {
    private class Node(val name: String, val gui: Int, val port: Int) {
        val home: File = Files.createTempDirectory("ortix-st-$name").toFile()
        val dir = File(home, "Music").apply { mkdirs() }
        lateinit var process: Process
        lateinit var id: String

        fun start() {
            val conf = File(home, "conf").path
            ProcessBuilder("syncthing", "generate", "--home=$conf", "--no-port-probing").redirectErrorStream(true).redirectOutput(File(home, "gen.log")).start().waitFor()
            File(conf, "config.xml").apply {
                var x = readText()
                x = Regex("<folder .*?</folder>", RegexOption.DOT_MATCHES_ALL).replace(x, "")
                x = x.replace(Regex("<listenAddress>.*?</listenAddress>"), "<listenAddress>tcp://127.0.0.1:$port</listenAddress>")
                for (o in listOf("globalAnnounceEnabled", "localAnnounceEnabled", "relaysEnabled", "natEnabled", "crashReportingEnabled", "startBrowser"))
                    x = x.replace(Regex("<$o>.*?</$o>"), "<$o>false</$o>")
                x = x.replace(Regex("<urAccepted>.*?</urAccepted>"), "<urAccepted>-1</urAccepted>").replace(Regex("<autoUpgradeIntervalH>.*?</autoUpgradeIntervalH>"), "<autoUpgradeIntervalH>0</autoUpgradeIntervalH>")
                writeText(x)
            }
            serve()
            id = Regex("\"myID\"\\s*:\\s*\"([^\"]+)").find(rest("GET", "system/status")!!)!!.groupValues[1]
        }

        /** Riaccende con la configurazione che ha già. */
        fun serve() {
            val conf = File(home, "conf").path
            process = ProcessBuilder("syncthing", "serve", "--home=$conf", "--no-browser", "--no-restart", "--no-upgrade", "--gui-address=127.0.0.1:$gui", "--gui-apikey=chiave-di-prova")
                .redirectErrorStream(true).redirectOutput(File(home, "st.log")).start()
            waitFor("avvio $name") { rest("GET", "system/ping") != null }
        }

        fun rest(method: String, path: String, body: String? = null): String? = runCatching {
            val c = URI("http://127.0.0.1:$gui/rest/$path").toURL().openConnection() as HttpURLConnection
            c.requestMethod = method; c.setRequestProperty("X-API-Key", "chiave-di-prova"); c.connectTimeout = 1000; c.readTimeout = 5000
            if (body != null) { c.doOutput = true; c.outputStream.use { it.write(body.toByteArray()) } }
            if (c.responseCode >= 300) error("${c.responseCode}")
            c.inputStream.reader().readText()
        }.getOrNull()

        fun pair(o: Node) {
            checkNotNull(rest("PUT", "config/devices/${o.id}", """{"deviceID":"${o.id}","name":"${o.name}","addresses":["tcp://127.0.0.1:${o.port}"]}"""))
            checkNotNull(rest("PUT", "config/folders/musica", """{"id":"musica","path":"${dir.path}","type":"sendreceive","devices":[{"deviceID":"$id"},{"deviceID":"${o.id}"}],"fsWatcherEnabled":true,"fsWatcherDelayS":1,"rescanIntervalS":3}"""))
        }
    }

    @Test fun `con Syncthing vero un file escluso là non risulta mai copiato`() {
        assumeTrue(System.getenv("ORTIX_SYNCTHING") == "1")
        val a = Node("telefono", 28584, 28200)
        val b = Node("tablet", 28585, 28201)
        try {
            a.start(); b.start()
            File(b.dir, ".stignore").writeText("escluso.mp3\n")
            File(a.dir, "Rock").mkdirs()
            val song = File(a.dir, "Rock/però.mp3").apply { writeText("a".repeat(5000)) }
            a.pair(b); b.pair(a)
            val link = StClient.link(a.gui, "chiave-di-prova")
            val version = StClient(link).version()
            println("Syncthing $version, conferma affidabile: ${Syncthing.reliable(version)}")
            fun state(): StView {
                val f = a.dir.walkTopDown().filter { it.extension == "mp3" }.map { MusicFile(it.relativeTo(a.dir).path, it.length(), it.lastModified() / 1000) }.toList()
                return Syncthing.check(Signals(), a.dir.path, f, link)
            }
            waitFor("copia") { File(b.dir, "Rock/però.mp3").let { it.exists() && it.length() == song.length() } }
            if (Syncthing.reliable(version)) waitFor("aggiornata") { state().let { it.state == StState.UPDATED && it.devices == listOf("tablet") && it.warning != null } }
            else waitFor("forse") { state().let { it.state == StState.LINKED && it.details.any { d -> d.id == R.string.st_maybe } && it.details.any { d -> d.id == R.string.st_old_version } } }

            File(a.dir, "escluso.mp3").writeText("b".repeat(700))
            val end = System.currentTimeMillis() + 12_000
            while (System.currentTimeMillis() < end) { assertNotEquals("file escluso là", StState.UPDATED, state().state); Thread.sleep(300) }
            assertFalse(File(b.dir, "escluso.mp3").exists())
        } finally {
            for (n in listOf(a, b)) runCatching { n.process.destroy(); n.process.waitFor(); n.home.deleteRecursively() }
        }
    }

    @Test fun `lo storico di due dispositivi converge attraverso due Syncthing veri`() {
        assumeTrue(System.getenv("ORTIX_SYNCTHING") == "1")
        val a = Node("telefono", 28586, 28202)
        val b = Node("tablet", 28587, 28203)
        val private = Files.createTempDirectory("ortix-storico").toFile()
        try {
            a.start(); b.start()
            a.pair(b); b.pair(a)
            val one = ListenStore(File(private, "a"), "telefono")
            val two = ListenStore(File(private, "b"), "tablet")
            val dirA = FileSyncFolder(File(a.dir, "Ascolti"), create = true)
            val dirB = FileSyncFolder(File(b.dir, "Ascolti"), create = true)
            fun listen(ts: Long, track: String) = NewListen(ts, "Artista finto", track, durationMs = 200_000)
            fun converged(n: Int) = waitFor("$n ascolti uguali") {
                one.sync(dirA)
                // la sottocartella arriva da Syncthing: non la si crea prima
                if (File(b.dir, "Ascolti").isDirectory) two.sync(dirB)
                one.plays().size == n && one.plays() == two.plays()
            }
            one.record(listen(1_000_000, "Comune"))
            one.record(listen(2_000_000, "Solo telefono"))
            converged(2)
            two.record(listen(1_003_000, "Comune"))
            two.record(listen(3_000_000, "Solo tablet"))
            converged(3)
            // registrati con gli altri spenti: partono al ritorno
            b.process.destroy(); b.process.waitFor()
            one.record(listen(4_000_000, "A tablet spento"))
            one.sync(dirA)
            b.serve()
            converged(4)
            val files = File(a.dir, "Ascolti").list()!!.sorted()
            assertEquals("un file per dispositivo, nessun conflitto", 2, files.size)
            assertTrue(files.none { "sync-conflict" in it })
            println("Ascolti su due Syncthing: ${one.plays().size} ascolti uguali, file $files")
        } finally {
            for (n in listOf(a, b)) runCatching { n.process.destroy(); n.process.waitFor(); n.home.deleteRecursively() }
            private.deleteRecursively()
        }
    }
}

private fun waitFor(what: String, seconds: Int = 40, ok: () -> Boolean) {
    val end = System.currentTimeMillis() + seconds * 1000
    while (!ok()) { check(System.currentTimeMillis() < end) { "Tempo scaduto: $what" }; Thread.sleep(250) }
}
