// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica.podcast

import androidx.core.content.edit
import de.danoeh.antennapod.model.feed.Feed
import de.danoeh.antennapod.model.feed.FeedItem
import de.danoeh.antennapod.model.feed.FeedItemFilter
import de.danoeh.antennapod.model.feed.FeedPreferences
import de.danoeh.antennapod.model.feed.SortOrder
import de.danoeh.antennapod.storage.database.DBReader
import de.danoeh.antennapod.storage.database.DBWriter
import de.danoeh.antennapod.storage.database.PodDBAdapter
import de.danoeh.antennapod.storage.preferences.UserPreferences

/** Il database di AntennaPod visto come le chiavi di [State], e ritorno. */
object Store {
    fun episodeId(item: FeedItem): String =
        item.itemIdentifier?.takeUnless { it.isEmpty() }
            ?: item.media?.downloadUrl?.let(State::withoutCredentials)
            ?: item.title.orEmpty()

    fun items(feed: Feed): List<FeedItem> =
        DBReader.getFeedItemList(feed, FeedItemFilter.unfiltered(), SortOrder.DATE_NEW_OLD, 0, Int.MAX_VALUE)

    fun favorites(): List<FeedItem> = DBReader.getEpisodes(
        0, Int.MAX_VALUE, FeedItemFilter(FeedItemFilter.IS_FAVORITE), SortOrder.DATE_NEW_OLD
    )

    class Snapshot(
        val values: Map<List<String>, String>,
        /** Gli episodi presenti, per (indirizzo del feed, identificativo). */
        val index: Map<Pair<String, String>, FeedItem>,
        val feeds: Map<String, Feed>,
    )

    /** La chiave di un feed non porta mai nome e password fuori dal telefono. */
    fun key(feed: Feed): String = State.withoutCredentials(State.feedKey(feed.downloadUrl))

    /** [ranks] sono i posti in coda già noti, da conservare quando l'ordine non cambia. */
    fun snapshot(ranks: Map<List<String>, String>): Snapshot {
        val values = HashMap<List<String>, String>()
        val index = HashMap<Pair<String, String>, FeedItem>()
        val ids = HashMap<Long, Pair<String, String>>()
        val feeds = Feeds.subscribed().associateBy(::key)

        feeds.forEach { (url, feed) ->
            // Il titolo sta a parte: cambia leggendo il feed, e non deve far rinascere un'iscrizione tolta.
            values[listOf("sub", url)] = "1"
            feed.feedTitle?.let { values[listOf("name", url)] = it }
            preferences(feed).forEach { (name, value) -> values[listOf("pref", url, name)] = value }
            items(feed).forEach { item ->
                val episode = url to episodeId(item)
                // Un feed con due episodi uguali: vale il primo, il più recente.
                if (index.putIfAbsent(episode, item) == null) {
                    ids[item.id] = episode
                    if (item.isPlayed) values[listOf("played", url, episode.second)] = "1"
                    val position = item.media?.position ?: 0
                    if (position > 0) values[listOf("pos", url, episode.second)] = position.toString()
                }
            }
        }
        favorites().forEach { item ->
            ids[item.id]?.let { values[listOf("fav", it.first, it.second)] = "1" }
        }
        val queue = DBReader.getQueue().mapNotNull { item -> ids[item.id]?.let { listOf("queue", it.first, it.second) } }
        values.putAll(State.ranks(queue, ranks))
        globals().forEach { (name, value) -> values[listOf("set", name)] = value }
        return Snapshot(values, index, feeds)
    }

    /** Solo le impostazioni diverse da quelle di partenza: così non coprono quelle di un altro dispositivo. */
    private fun preferences(feed: Feed): Map<String, String> {
        val p = feed.preferences ?: return emptyMap()
        return buildMap {
            feed.customTitle?.let { put("title", it) }
            if (p.feedPlaybackSpeed != FeedPreferences.SPEED_USE_GLOBAL) put("speed", p.feedPlaybackSpeed.toString())
            if (p.feedSkipIntro != 0) put("skipIntro", p.feedSkipIntro.toString())
            if (p.feedSkipEnding != 0) put("skipEnding", p.feedSkipEnding.toString())
            if (p.autoDeleteAction != FeedPreferences.AutoDeleteAction.GLOBAL) put("autoDelete", p.autoDeleteAction.name)
            if (!p.keepUpdated) put("keepUpdated", "false")
            if (p.newEpisodesAction != FeedPreferences.NewEpisodesAction.GLOBAL) put("newEpisodes", p.newEpisodesAction.name)
        }
    }

    private fun setPreference(feed: Feed, name: String, value: String?) {
        val p = feed.preferences
        when (name) {
            "title" -> feed.setCustomTitle(value)
            "speed" -> p.feedPlaybackSpeed = value?.toFloatOrNull() ?: FeedPreferences.SPEED_USE_GLOBAL
            "skipIntro" -> p.feedSkipIntro = value?.toIntOrNull() ?: 0
            "skipEnding" -> p.feedSkipEnding = value?.toIntOrNull() ?: 0
            "autoDelete" -> p.autoDeleteAction = enum(value, FeedPreferences.AutoDeleteAction.GLOBAL)
            "keepUpdated" -> p.keepUpdated = value != "false"
            "newEpisodes" -> p.newEpisodesAction = enum(value, FeedPreferences.NewEpisodesAction.GLOBAL)
        }
    }

    private inline fun <reified T : Enum<T>> enum(value: String?, fallback: T): T =
        enumValues<T>().firstOrNull { it.name == value } ?: fallback

    private const val AUTO_DELETE = "prefAutoDelete"

    private fun globals(): Map<String, String> = buildMap {
        if (UserPreferences.getPlaybackSpeed() != 1f) put("speed", UserPreferences.getPlaybackSpeed().toString())
        if (UserPreferences.getRewindSecs() != 10) put("rewind", UserPreferences.getRewindSecs().toString())
        if (UserPreferences.getFastForwardSecs() != 30) put("forward", UserPreferences.getFastForwardSecs().toString())
        if (UserPreferences.isAutoDelete()) put("autoDelete", "true")
    }

    fun setGlobal(name: String, value: String?) {
        when (name) {
            "speed" -> UserPreferences.setPlaybackSpeed(value?.toFloatOrNull() ?: 1f)
            "rewind" -> UserPreferences.setRewindSecs(value?.toIntOrNull() ?: 10)
            "forward" -> UserPreferences.setFastForwardSecs(value?.toIntOrNull() ?: 30)
            "autoDelete" -> Podcasts.prefs.edit { putBoolean(AUTO_DELETE, value == "true") }
        }
    }

    /** Porta il database a [state]. Ciò che non si trova qui resta nello stato, per la prossima volta. */
    fun apply(state: Map<List<String>, Entry>) {
        val values = State.values(state)
        var snapshot = snapshot(values)

        val missing = state.values.filter { it.k[0] == "sub" && it.v != null && it.k[1] !in snapshot.feeds }
        val removed = state.values.filter { it.k[0] == "sub" && it.v == null }.mapNotNull { snapshot.feeds[it.k[1]] }
        if (missing.isNotEmpty() || removed.isNotEmpty()) {
            Feeds.add(missing.map { it.k[1] to values[listOf("name", it.k[1])] })
            removed.forEach { DBWriter.deleteFeed(Podcasts.context, it.id).get() }
            snapshot = snapshot(values)
        }

        val adapter = PodDBAdapter.getInstance()
        adapter.open()
        val changedFeeds = LinkedHashSet<Feed>()
        state.values.forEach { e ->
            if (snapshot.values[e.k] == e.v) return@forEach
            val item = if (e.k.size == 3) snapshot.index[e.k[1] to e.k[2]] else null
            when (e.k[0]) {
                "pref" -> snapshot.feeds[e.k[1]]?.let { setPreference(it, e.k[2], e.v); changedFeeds += it }
                "set" -> setGlobal(e.k[1], e.v)
                "played" -> item?.let {
                    adapter.setFeedItemsRead(if (e.v != null) FeedItem.PLAYED else FeedItem.UNPLAYED, false, listOf(it))
                }
                "pos" -> item?.media?.let {
                    it.position = e.v?.toIntOrNull() ?: 0
                    // AntennaPod scrive anche questa data e non la vuole nulla; zero vale «mai».
                    if (it.lastPlayedTimeHistory == null) it.setLastPlayedTimeHistory(java.util.Date(0))
                    adapter.setFeedMediaPlaybackInformation(it)
                }
                "fav" -> item?.let {
                    if (e.v != null) adapter.addFavoriteItems(listOf(it)) else adapter.removeFavoriteItems(listOf(it))
                }
            }
        }
        changedFeeds.forEach {
            adapter.setFeedPreferences(it.preferences)
            adapter.setFeedCustomTitle(it.id, it.customTitle)
        }

        val wanted = values.entries.filter { it.key[0] == "queue" }
            .sortedWith(compareBy({ it.value.toDoubleOrNull() ?: 0.0 }, { it.key.joinToString("\u0000") }))
            .mapNotNull { snapshot.index[it.key[1] to it.key[2]] }
        val current = DBReader.getQueue()
        // Ciò che non è nello stato (un episodio senza posto noto) resta in fondo.
        val inState = state.keys.filter { it[0] == "queue" }.mapNotNull { snapshot.index[it[1] to it[2]]?.id }.toSet()
        val queue = wanted + current.filter { it.id !in inState }
        if (queue.map { it.id } != current.map { it.id }) adapter.setQueue(queue)
        adapter.close()
        Podcasts.changed()
    }
}
