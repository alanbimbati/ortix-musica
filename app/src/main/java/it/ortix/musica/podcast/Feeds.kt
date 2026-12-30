// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica.podcast

import de.danoeh.antennapod.model.feed.Feed
import de.danoeh.antennapod.net.common.AntennapodHttpClient
import de.danoeh.antennapod.net.common.HttpCredentialEncoder
import de.danoeh.antennapod.parser.feed.FeedHandler
import de.danoeh.antennapod.storage.database.DBReader
import de.danoeh.antennapod.storage.database.FeedDatabaseWriter
import de.danoeh.antennapod.storage.database.PodDBAdapter
import de.danoeh.antennapod.storage.importexport.OpmlReader
import de.danoeh.antennapod.storage.importexport.OpmlWriter
import kotlinx.coroutines.sync.withLock
import okhttp3.CacheControl
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.Reader
import java.io.Writer
import java.net.URI

/** Iscrizioni: aggiunta, aggiornamento dalla rete, OPML. */
object Feeds {
    /** Un feed più grande di così non è un feed. */
    private const val MAX_FEED_BYTES = 30L * 1024 * 1024

    fun subscribed(): List<Feed> = DBReader.getFeedList().filter { it.state == Feed.STATE_SUBSCRIBED }

    fun byKey(): Map<String, Feed> = subscribed().associateBy { State.feedKey(it.downloadUrl) }

    fun isWebAddress(url: String): Boolean =
        runCatching { URI(url).scheme in setOf("http", "https") && !URI(url).host.isNullOrEmpty() }.getOrDefault(false)

    /**
     * Aggiunge senza toccare la rete gli indirizzi che mancano. Gli episodi arrivano al primo
     * aggiornamento. Restituisce quanti ne ha aggiunti.
     */
    fun add(entries: List<Pair<String, String?>>): Int {
        val known = byKey().keys.toMutableSet()
        var added = 0
        entries.forEach { (address, title) ->
            val url = State.feedKey(address)
            if (!isWebAddress(url) || !known.add(url)) return@forEach
            val feed = Feed(url, null, title?.takeUnless { it.isBlank() } ?: State.withoutCredentials(url))
            feed.items = mutableListOf()
            FeedDatabaseWriter.updateFeed(Podcasts.context, feed, false)
            added++
        }
        if (added > 0) Podcasts.changed()
        return added
    }

    class OpmlResult(val added: Int, val found: Int)

    suspend fun importOpml(reader: Reader): OpmlResult {
        val elements = OpmlReader().readDocument(reader)
        return Podcasts.lock.withLock { OpmlResult(add(elements.map { it.xmlUrl to it.text }), elements.size) }
    }

    /** Gli indirizzi escono senza nome e password. */
    fun exportOpml(writer: Writer) {
        val feeds = subscribed()
        feeds.forEach { it.downloadUrl = State.withoutCredentials(it.downloadUrl) }
        OpmlWriter.writeDocument(feeds, writer)
    }

    class RefreshResult(val done: Int, val failed: List<String>)

    suspend fun refresh(only: Long? = null): RefreshResult {
        if (!Podcasts.network) return RefreshResult(0, emptyList())
        var done = 0
        val failed = ArrayList<String>()
        subscribed().filter { only == null || it.id == only }.forEach { feed ->
            if (only == null && !feed.preferences.keepUpdated) return@forEach
            val ok = runCatching { refreshOne(feed) }.isSuccess
            if (ok) done++ else failed += feed.title
            Podcasts.lock.withLock { setFailed(feed.id, !ok) }
            Podcasts.changed()
        }
        return RefreshResult(done, failed)
    }

    private fun setFailed(id: Long, failed: Boolean) {
        val adapter = PodDBAdapter.getInstance()
        adapter.open()
        adapter.setFeedLastUpdateFailed(id, failed)
        adapter.close()
    }

    private suspend fun refreshOne(feed: Feed) {
        val temp = File.createTempFile("feed", ".xml", Podcasts.context.cacheDir)
        try {
            val request = request(feed.downloadUrl, feed.preferences?.username, feed.preferences?.password)
            AntennapodHttpClient.getHttpClient().newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                val source = response.body.source()
                if (source.request(MAX_FEED_BYTES + 1)) throw IOException("feed troppo grande")
                temp.outputStream().use { it.write(source.buffer.readByteArray()) }
            }
            val parsed = Feed(feed.downloadUrl, null, feed.feedTitle)
            parsed.localFileUrl = temp.path
            parsed.lastRefreshAttempt = System.currentTimeMillis()
            val result = FeedHandler().parseFeed(parsed).feed
            // Stesso numero: AntennaPod aggiorna il feed salvato invece di crearne un altro.
            result.id = feed.id
            Podcasts.lock.withLock { FeedDatabaseWriter.updateFeed(Podcasts.context, result, false) }
        } finally {
            temp.delete()
        }
    }

    fun request(url: String, username: String?, password: String?): Request {
        // Come in AntennaPod: un feed non si prende dalla memoria del client, o «Aggiorna» può restituire quello vecchio.
        val builder = Request.Builder().url(url).cacheControl(CacheControl.Builder().noStore().build())
        authorization(url, username, password)?.let { builder.header("Authorization", it) }
        return builder.build()
    }

    fun authorization(url: String, username: String?, password: String?): String? {
        val info = runCatching { URI(url).userInfo }.getOrNull()
        val user = info?.substringBefore(':') ?: username
        val secret = info?.substringAfter(':', "") ?: password
        if (user.isNullOrEmpty()) return null
        return HttpCredentialEncoder.encode(user, secret.orEmpty(), "UTF-8")
    }

    fun setCredentials(feed: Feed, username: String, password: String) {
        feed.preferences.username = username
        feed.preferences.password = password
        val adapter = PodDBAdapter.getInstance()
        adapter.open()
        adapter.setFeedPreferences(feed.preferences)
        adapter.close()
        Podcasts.changed()
    }
}
