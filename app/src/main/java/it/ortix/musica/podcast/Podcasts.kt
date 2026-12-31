// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica.podcast

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import com.mardous.booming.BuildConfig
import de.danoeh.antennapod.model.feed.Feed
import de.danoeh.antennapod.net.common.AntennapodHttpClient
import de.danoeh.antennapod.net.common.UserAgentInterceptor
import de.danoeh.antennapod.net.download.serviceinterface.AutoDownloadManager
import de.danoeh.antennapod.net.download.serviceinterface.DownloadServiceInterface
import de.danoeh.antennapod.net.download.serviceinterface.FeedUpdateManager
import de.danoeh.antennapod.net.sync.serviceinterface.EpisodeAction
import de.danoeh.antennapod.net.sync.serviceinterface.SynchronizationQueue
import de.danoeh.antennapod.storage.database.DBWriter
import de.danoeh.antennapod.storage.database.PodDBAdapter
import de.danoeh.antennapod.storage.preferences.PlaybackPreferences
import de.danoeh.antennapod.storage.preferences.UserPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import org.greenrobot.eventbus.EventBus
import org.greenrobot.eventbus.Subscribe
import java.util.concurrent.Future

/**
 * Avvio del motore di AntennaPod e impostazioni che sono solo di Ortix Musica.
 * Nessuna funzione qui scrive indirizzi o password nei registri.
 */
object Podcasts {
    private const val NETWORK = "ortix_podcast_network"
    private const val AUTO_REFRESH = "ortix_podcast_auto_refresh"
    private const val DOWNLOAD_METERED = "ortix_podcast_download_metered"
    private const val SYNC = "ortix_podcast_sync"
    private const val SYNC_AUDIO = "ortix_podcast_sync_audio"
    private const val TREE = "ortix_podcast_tree"
    private const val DIRECTORY = "ortix_podcast_directory"
    private const val LAST_SYNC = "ortix_podcast_last_sync"
    private const val LAST_BACKUP = "ortix_podcast_last_backup"

    lateinit var context: Context
        private set
    lateinit var prefs: SharedPreferences
        private set

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Un'operazione alla volta sul database: aggiornamento dei feed, sincronizzazione, ripristino. */
    val lock = Mutex()

    /** Cambia quando cambiano i dati: le schermate rileggono. */
    val revision = MutableStateFlow(0)

    fun changed() {
        revision.value++
    }

    @Synchronized
    fun init(app: Context) {
        if (::context.isInitialized) return
        context = app.applicationContext
        prefs = PreferenceManager.getDefaultSharedPreferences(context)
        PodDBAdapter.init(context)
        UserPreferences.init(context)
        PlaybackPreferences.init(context)
        AntennapodHttpClient.setCacheDirectory(context.cacheDir.resolve("podcast-http"))
        UserAgentInterceptor.USER_AGENT = "OrtixMusica/${BuildConfig.VERSION_NAME}"
        installHooks()
        if (!EventBus.getDefault().isRegistered(this)) EventBus.getDefault().register(this)
        // Senza WorkManager (nei test) l'app parte lo stesso.
        runCatching { Jobs.schedule(context); Downloads.restore(context) }
    }

    /** Le scritture di AntennaPod avvisano con eventi: qui basta sapere che qualcosa è cambiato. */
    @Subscribe
    fun onEvent(event: Any) {
        if (event.javaClass.name.startsWith("de.danoeh.antennapod.event")) changed()
    }

    private fun installHooks() {
        DownloadServiceInterface.setImpl(Downloads)
        AutoDownloadManager.setInstance(object : AutoDownloadManager() {
            override fun autodownloadUndownloadedItems(context: Context): Future<*>? = null
            override fun performAutoCleanup(context: Context) = Unit
        })
        FeedUpdateManager.setInstance(object : FeedUpdateManager() {
            override fun restartUpdateAlarm(context: Context, replace: Boolean) = Unit
            override fun runOnce(context: Context) = Jobs.refreshNow(context)
            override fun runOnce(context: Context, feed: Feed) = Jobs.refreshNow(context)
            override fun runOnce(context: Context, feed: Feed, nextPage: Boolean) = Jobs.refreshNow(context)
            override fun runOnceOrAsk(context: Context) = Jobs.refreshNow(context)
            override fun runOnceOrAsk(context: Context, feed: Feed?) = Jobs.refreshNow(context)
        })
        // Niente gpodder né Nextcloud: la sincronizzazione è quella dei file nella cartella Ortix.
        SynchronizationQueue.setInstance(object : SynchronizationQueue() {
            override fun sync() = Unit
            override fun syncImmediately() = Unit
            override fun fullSync() = Unit
            override fun syncIfNotSyncedRecently() = Unit
            override fun clear() = Unit
            override fun enqueueFeedAdded(downloadUrl: String?) = Unit
            override fun enqueueFeedRemoved(downloadUrl: String?) = Unit
            override fun enqueueEpisodeAction(action: EpisodeAction?) = Unit
            override fun enqueueEpisodePlayed(
                media: de.danoeh.antennapod.model.feed.FeedMedia?, startPosition: Int, completed: Boolean
            ) = Unit
        })
    }

    /** La rete per i podcast è spenta finché l'utente non la sceglie. */
    var network: Boolean
        get() = prefs.getBoolean(NETWORK, false)
        set(value) {
            prefs.edit { putBoolean(NETWORK, value) }
            Jobs.schedule(context)
        }
    var autoRefresh: Boolean
        get() = prefs.getBoolean(AUTO_REFRESH, false)
        set(value) {
            prefs.edit { putBoolean(AUTO_REFRESH, value) }
            Jobs.schedule(context)
        }
    /** Gli episodi si scaricano solo su Wi-Fi o reti non a consumo, finché l'utente non sceglie altro. */
    var downloadMetered: Boolean
        get() = prefs.getBoolean(DOWNLOAD_METERED, false)
        set(value) {
            prefs.edit { putBoolean(DOWNLOAD_METERED, value) }
            Downloads.networkChanged(context)
        }
    var sync: Boolean
        get() = prefs.getBoolean(SYNC, false)
        set(value) = prefs.edit { putBoolean(SYNC, value) }
    var syncAudio: Boolean
        get() = prefs.getBoolean(SYNC_AUDIO, false)
        set(value) = prefs.edit { putBoolean(SYNC_AUDIO, value) }
    var tree: Uri?
        get() = prefs.getString(TREE, null)?.let(Uri::parse)
        set(value) = prefs.edit { putString(TREE, value?.toString()); remove(DIRECTORY) }
    var directory: String?
        get() = prefs.getString(DIRECTORY, null)
        set(value) = prefs.edit { putString(DIRECTORY, value); remove(TREE) }
    /** La cartella l'ha data Ortix: quelle scelte a mano passano sempre dal selettore, con un altro fornitore. */
    val fromOrtix: Boolean get() = directory != null || fromOrtix(tree)
    var lastSync: Long
        get() = prefs.getLong(LAST_SYNC, 0)
        set(value) = prefs.edit { putLong(LAST_SYNC, value) }
    var lastBackup: Long
        get() = prefs.getLong(LAST_BACKUP, 0)
        set(value) = prefs.edit { putLong(LAST_BACKUP, value) }

    /** Aspetta una scrittura di [DBWriter], che lavora su un suo filo. */
    fun await(future: Future<*>) {
        future.get()
        changed()
    }
}
