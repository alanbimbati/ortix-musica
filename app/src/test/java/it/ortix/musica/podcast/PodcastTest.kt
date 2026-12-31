// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica.podcast

import android.app.Application
import androidx.work.NetworkType
import de.danoeh.antennapod.model.feed.Feed
import de.danoeh.antennapod.model.feed.FeedItem
import de.danoeh.antennapod.parser.feed.FeedHandler
import de.danoeh.antennapod.storage.database.DBReader
import de.danoeh.antennapod.storage.database.DBWriter
import de.danoeh.antennapod.storage.database.FeedDatabaseWriter
import de.danoeh.antennapod.storage.database.PodDBAdapter
import de.danoeh.antennapod.storage.preferences.UserPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.io.StringReader
import java.io.StringWriter

/** Il motore vero di AntennaPod su un database vero, con feed inventati. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PodcastTest {
    private val address = "https://esempio.test/uno.xml"
    private val context get() = RuntimeEnvironment.getApplication()

    private lateinit var shared: File

    @Before
    fun start() {
        // Il motore è fatto di oggetti unici: ogni prova riparte da zero.
        reset(Podcasts::class.java, "context")
        Podcasts.init(context)
        shared = File(context.cacheDir, "cartella").apply { deleteRecursively(); mkdirs() }
        Podcasts.directory = shared.path
    }

    @After
    fun stop() {
        DBWriter.tearDownTests()
        PodDBAdapter.tearDownTests()
    }

    private fun reset(type: Class<*>, field: String) {
        type.getDeclaredField(field).apply { isAccessible = true }.set(null, null)
    }

    @Test
    fun `gli episodi si scaricano solo su reti non a consumo, finché non si sceglie altro`() {
        assertFalse(Podcasts.downloadMetered)
        assertEquals(NetworkType.UNMETERED, Downloads.networkType(Podcasts.downloadMetered))
        Podcasts.prefs.edit().putBoolean("ortix_podcast_download_metered", true).commit()
        assertEquals(NetworkType.CONNECTED, Downloads.networkType(Podcasts.downloadMetered))
    }

    /** Le chiamate al database fuori dal filo principale, come nell'app. */
    private fun <T> io(block: suspend () -> T): T = runBlocking(Dispatchers.IO) { block() }

    private fun rss(count: Int) = """<?xml version="1.0" encoding="UTF-8"?>
<rss version="2.0"><channel><title>Feed di prova</title><link>https://esempio.test</link>
${(1..count).joinToString("") {
        "<item><title>Episodio $it</title><guid>g$it</guid><pubDate>0$it Jan 2026 10:00:00 GMT</pubDate>" +
            "<enclosure url=\"https://esempio.test/$it.mp3\" length=\"1000\" type=\"audio/mpeg\"/></item>"
    }}
</channel></rss>"""

    /** Ciò che fa l'aggiornamento, con il feed preso da un file invece che dalla rete. */
    private fun publish(count: Int) {
        val saved = Feeds.byKey().getValue(address)
        val file = File(context.cacheDir, "feed.xml").apply { writeText(rss(count)) }
        val parsed = Feed(saved.downloadUrl, null, saved.feedTitle)
        parsed.localFileUrl = file.path
        val result = FeedHandler().parseFeed(parsed).feed
        result.id = saved.id
        FeedDatabaseWriter.updateFeed(context, result, false)
    }

    private fun episode(guid: String): FeedItem = Store.items(Feeds.byKey().getValue(address)).first { it.itemIdentifier == guid }

    private fun queue() = DBReader.getQueue().map { it.itemIdentifier }

    /** Un altro telefono: database, memoria della sincronizzazione e identificativo nuovi. */
    private fun otherDevice(): () -> Unit {
        val private = File(context.noBackupFilesDir, "podcast")
        val database = context.getDatabasePath(PodDBAdapter.DATABASE_NAME)
        val store = File(context.cacheDir, "primo").apply { deleteRecursively(); mkdirs() }
        DBWriter.tearDownTests()
        PodDBAdapter.tearDownTests()
        private.copyRecursively(File(store, "stato"), true)
        database.parentFile!!.listFiles()!!.filter { it.name.startsWith(database.name) }.forEach {
            it.copyTo(File(store, it.name)); it.delete()
        }
        private.listFiles()!!.forEach { it.delete() }
        PodDBAdapter.init(context)
        return {
            DBWriter.tearDownTests()
            PodDBAdapter.tearDownTests()
            database.parentFile!!.listFiles()!!.filter { it.name.startsWith(database.name) }.forEach { it.delete() }
            store.listFiles()!!.filter { it.isFile }.forEach { it.copyTo(File(database.parentFile, it.name), true) }
            private.deleteRecursively()
            File(store, "stato").copyRecursively(private, true)
            PodDBAdapter.init(context)
        }
    }

    private val opml = """<opml version="2.0"><body>
<outline text="Uno" xmlUrl="https://esempio.test/uno.xml"/>
<outline text="Uno ancora" xmlUrl="HTTPS://ESEMPIO.TEST:443/uno.xml"/>
<outline text="Privato" xmlUrl="https://nome:segreta@esempio.test/privato.xml"/>
<outline text="Non un feed" xmlUrl="file:///etc/passwd"/>
</body></opml>"""

    @Test
    fun `importare due volte un OPML non crea doppioni e l'esportazione non porta password`() {
        val first = io { Feeds.importOpml(StringReader(opml)) }
        val second = io { Feeds.importOpml(StringReader(opml)) }
        assertEquals(2, first.added)
        assertEquals(0, second.added)
        val out = StringWriter()
        io { Feeds.exportOpml(out) }
        assertTrue(out.toString().contains("esempio.test/privato.xml"))
        assertFalse(out.toString().contains("segreta"))
    }

    private fun prepare() = io {
        Feeds.importOpml(StringReader("""<opml><body><outline text="Uno" xmlUrl="$address"/></body></opml>"""))
        publish(1)
        publish(3)
        DBWriter.addQueueItem(context, episode("g2"), episode("g1")).get()
        DBWriter.addFavoriteItems(listOf(episode("g1"))).get()
        DBWriter.markItemsPlayed(FeedItem.PLAYED, false, listOf(episode("g3"))).get()
        val media = episode("g2").media!!
        media.position = 42_000
        media.setLastPlayedTimeHistory(java.util.Date())
        DBWriter.setFeedMediaPlaybackInformation(media).get()
        Store.setGlobal("speed", "1.5")
    }

    private fun checkPrepared() = io {
        assertEquals(listOf("g2", "g1"), queue())
        assertEquals(listOf("g1"), Store.favorites().map { it.itemIdentifier })
        assertTrue(episode("g3").isPlayed)
        assertEquals(42_000, episode("g2").media!!.position)
        assertEquals(1.5f, UserPreferences.getPlaybackSpeed())
    }

    @Test
    fun `lo stato dei podcast nella cartella si rilegge e si confronta`() {
        prepare()
        io { Sync.now() }
        assertTrue(io { Sync.verified() })
        File(shared, "Podcast").listFiles()!!.single { it.name.startsWith("stato-") }.appendText(" ")
        assertFalse(io { Sync.verified() })
        checkPrepared()
    }

    @Test
    fun `due dispositivi arrivano allo stesso stato, con modifiche, conflitti e cancellazioni`() {
        prepare()
        io { Sync.now() }
        val back = otherDevice()
        Store.setGlobal("speed", null)
        // Il secondo riceve l'iscrizione; gli episodi arrivano al suo aggiornamento, poi il resto.
        io { Sync.now() }
        assertEquals(1, io { Feeds.subscribed() }.size)
        io { publish(1); publish(3); Sync.now() }
        checkPrepared()

        io {
            DBWriter.removeQueueItem(context, false, episode("g1")).get()
            DBWriter.removeFavoriteItems(listOf(episode("g1"))).get()
            DBWriter.addQueueItem(context, episode("g3")).get()
            Sync.now()
        }
        back()
        // Sul primo intanto cambia altro, e arriva anche una copia in conflitto.
        io {
            val media = episode("g2").media!!
            media.position = 99_000
            media.setLastPlayedTimeHistory(java.util.Date())
            DBWriter.setFeedMediaPlaybackInformation(media).get()
        }
        val folder = File(shared, "Podcast")
        val other = folder.listFiles()!!.first { it.name.startsWith("stato-") }
        other.copyTo(File(folder, other.name.removeSuffix(".json") + ".sync-conflict-20260101-000000-ABC.json"))
        io { Sync.now() }
        io {
            assertEquals(listOf("g2", "g3"), queue())
            assertEquals(emptyList<FeedItem>(), Store.favorites())
            assertEquals(99_000, episode("g2").media!!.position)
            assertEquals(3, Store.items(Feeds.byKey().getValue(address)).size)
            assertEquals(1, Feeds.subscribed().size)
            // Ripetere non cambia niente.
            fun states() = folder.listFiles()!!.filter { it.isFile }.associate { it.name to it.readText() }
            val before = states()
            Sync.now()
            assertEquals(before, states())
        }
    }

    @Test
    fun `l'audio passa dalla cartella solo se lo si sceglie, e non entra nella libreria musicale`() {
        prepare()
        val audio = File(shared, "Podcast/audio")
        val sound = ByteArray(5000) { it.toByte() }
        io { Downloads.adopt(episode("g1").media!!, sound.inputStream()); Sync.now() }
        assertFalse(audio.exists())
        Podcasts.syncAudio = true
        io { Sync.now() }
        assertTrue(File(audio, ".nomedia").isFile)
        assertEquals(1, audio.listFiles()!!.count { it.extension == "mp3" })
        otherDevice()
        Downloads.root(context).deleteRecursively()
        io { Sync.now(); publish(1); publish(3); Sync.now(); Sync.now() }
        val copy = io { episode("g1").media!! }
        assertTrue(copy.isDownloaded)
        assertTrue(sound.contentEquals(File(copy.localFileUrl!!).readBytes()))
        // Ascoltato: il file nella cartella non serve più a nessuno.
        io { DBWriter.markItemsPlayed(FeedItem.PLAYED, false, listOf(episode("g1"))).get(); Sync.now() }
        assertEquals(0, audio.listFiles()!!.count { it.extension == "mp3" })
    }

    @Test
    fun `un backup si ripristina su un'installazione pulita`() {
        prepare()
        val name = io { Sync.backup() }
        val text = File(shared, "Podcast/backup/$name").readText()
        otherDevice()
        io {
            Store.setGlobal("speed", null)
            assertEquals(1, Sync.restore(text))
            publish(1)
            publish(3)
            Podcasts.sync = true
            Sync.now()
        }
        checkPrepared()
    }

    @Test
    fun `un backup ripristinato riporta un'iscrizione tolta per sbaglio`() {
        prepare()
        val name = io { Sync.backup() }
        val text = File(shared, "Podcast/backup/$name").readText()
        io {
            DBWriter.deleteFeed(context, Feeds.byKey().getValue(address).id).get()
            Sync.now()
            assertEquals(0, Feeds.subscribed().size)
            Sync.restore(text)
            assertEquals(1, Feeds.subscribed().size)
        }
    }

    @Test
    fun `il database esportato da AntennaPod si importa con coda, preferiti e posizioni`() {
        prepare()
        val database = context.getDatabasePath(PodDBAdapter.DATABASE_NAME)
        val export = File(context.cacheDir, "AntennaPodBackup.db")
        io {
            val adapter = PodDBAdapter.getInstance()
            adapter.open(); adapter.walCheckpoint(); adapter.close()
        }
        database.copyTo(export, true)
        io { DBWriter.clearQueue().get(); DBWriter.removeFavoriteItems(listOf(episode("g1"))).get() }
        val (file, count) = export.inputStream().use(Migration::check)
        assertEquals(1, count)
        DBWriter.tearDownTests()
        PodDBAdapter.tearDownTests()
        Migration.replace(file)
        PodDBAdapter.init(context)
        checkPrepared()
    }

    @Test
    fun `un file qualunque non passa per un database di AntennaPod`() {
        assertThrows(Migration.NotAntennaPod::class.java) { Migration.check("non è un database".byteInputStream()) }
        assertEquals(0, io { Feeds.subscribed() }.size)
    }
}
