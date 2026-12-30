// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica.podcast

import de.danoeh.antennapod.model.feed.Feed
import de.danoeh.antennapod.model.feed.FeedItem
import de.danoeh.antennapod.model.feed.FeedItemFilter
import de.danoeh.antennapod.model.feed.SortOrder
import de.danoeh.antennapod.storage.database.DBReader
import de.danoeh.antennapod.storage.database.DBWriter

/** Le schede, nell'ordine di AntennaPod. */
enum class Tab(val title: Int) {
    Queue(com.mardous.booming.R.string.pc_queue),
    Inbox(com.mardous.booming.R.string.pc_inbox),
    Episodes(com.mardous.booming.R.string.pc_episodes),
    Subscriptions(com.mardous.booming.R.string.pc_subscriptions),
    Downloads(com.mardous.booming.R.string.pc_downloads),
    Favorites(com.mardous.booming.R.string.pc_favorites),
}

class Listing(
    val episodes: List<FeedItem> = emptyList(),
    val feeds: List<Feed> = emptyList(),
    val unplayed: Map<Long, Int> = emptyMap(),
    val queue: Set<Long> = emptySet(),
    val favorites: Set<Long> = emptySet(),
) {
    companion object {
        private fun episodes(limit: Int, vararg filter: String) =
            DBReader.getEpisodes(0, limit, FeedItemFilter(*filter), SortOrder.DATE_NEW_OLD)

        fun load(tab: Tab, feedId: Long?, limit: Int): Listing {
            val queue = DBReader.getQueueIDList().toArray().toSet()
            val favorites = Store.favorites().map { it.id }.toSet()
            if (feedId != null) {
                val feed = DBReader.getFeed(feedId, false, 0, limit) ?: return Listing()
                return Listing(feed.items, listOf(feed), queue = queue, favorites = favorites)
            }
            val episodes = when (tab) {
                Tab.Queue -> DBReader.getQueue()
                Tab.Inbox -> episodes(limit, FeedItemFilter.NEW)
                Tab.Episodes -> episodes(limit)
                Tab.Downloads -> episodes(limit, FeedItemFilter.DOWNLOADED)
                Tab.Favorites -> episodes(limit, FeedItemFilter.IS_FAVORITE)
                Tab.Subscriptions -> emptyList()
            }
            val feeds = if (tab == Tab.Subscriptions) Feeds.subscribed().sortedBy { it.title.lowercase() } else emptyList()
            val unplayed = feeds.associate {
                it.id to DBReader.getFeedEpisodeCount(it.id, FeedItemFilter(FeedItemFilter.UNPLAYED))
            }
            return Listing(episodes, feeds, unplayed, queue, favorites)
        }
    }
}

/** Le azioni su un episodio, con gli stessi nomi di AntennaPod. */
object Actions {
    private val context get() = Podcasts.context

    fun addToQueue(item: FeedItem) = Podcasts.await(DBWriter.addQueueItem(context, item))
    fun removeFromQueue(item: FeedItem) = Podcasts.await(DBWriter.removeQueueItem(context, false, item))
    fun move(item: FeedItem, to: (Int, Int) -> Int) {
        val ids = DBReader.getQueueIDList().toArray()
        val from = ids.indexOf(item.id)
        val target = to(from, ids.size - 1).coerceIn(0, ids.size - 1)
        if (from >= 0 && target != from) Podcasts.await(DBWriter.moveQueueItem(from, target, true))
    }

    fun favorite(item: FeedItem, on: Boolean) = Podcasts.await(
        if (on) DBWriter.addFavoriteItems(listOf(item)) else DBWriter.removeFavoriteItems(listOf(item))
    )

    fun played(item: FeedItem, on: Boolean) =
        Podcasts.await(DBWriter.markItemsPlayed(if (on) FeedItem.PLAYED else FeedItem.UNPLAYED, true, listOf(item)))

    fun download(item: FeedItem) = Downloads.download(context, item)

    fun delete(item: FeedItem) {
        item.media?.let { Podcasts.await(DBWriter.deleteFeedMediaOfItem(context, it)) }
    }

    fun unsubscribe(feed: Feed) = Podcasts.await(DBWriter.deleteFeed(context, feed.id))

    fun clearNew() = Podcasts.await(DBWriter.removeAllNewFlags())
}
