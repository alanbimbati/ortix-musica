// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica.podcast

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.mardous.booming.BuildConfig
import com.mardous.booming.MainActivity
import com.mardous.booming.R
import de.danoeh.antennapod.model.feed.FeedItem
import de.danoeh.antennapod.model.feed.FeedPreferences
import de.danoeh.antennapod.storage.database.DBReader
import de.danoeh.antennapod.storage.database.DBWriter
import de.danoeh.antennapod.storage.database.PodDBAdapter
import de.danoeh.antennapod.storage.preferences.UserPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Ciò che la schermata sa della riproduzione. */
data class Playing(
    val itemId: Long,
    val title: String,
    val podcast: String,
    val image: String?,
    val playing: Boolean,
    val position: Long,
    val duration: Long,
    val speed: Float,
    /** Millisecondi al timer, 0 se spento, -1 fino alla fine dell'episodio. */
    val sleep: Long,
    val failed: Boolean,
)

/** Comandi della schermata: servizio e schermata stanno nello stesso processo. */
object PodcastPlayer {
    val state = MutableStateFlow<Playing?>(null)
    internal var service: PodcastService? = null

    /** Falso se l'episodio non è scaricato e la rete per i podcast è spenta. */
    fun play(context: Context, item: FeedItem): Boolean {
        val media = item.media ?: return false
        val local = media.localFileUrl?.takeIf { media.isDownloaded && File(it).isFile }
        if (local == null && !Podcasts.network) return false
        context.startService(Intent(context, PodcastService::class.java).putExtra(PodcastService.EPISODE, item.id))
        return true
    }

    fun toggle() = service?.toggle() ?: Unit
    fun seekTo(position: Long) = service?.player?.seekTo(position) ?: Unit
    fun back() = service?.player?.seekBack() ?: Unit
    fun forward() = service?.player?.seekForward() ?: Unit
    fun speed(value: Float) = service?.speed(value) ?: Unit
    fun sleep(minutes: Int) = service?.sleep(minutes) ?: Unit
    fun next() = service?.finish(markPlayed = false) ?: Unit
    fun stop() = service?.close() ?: Unit
}

/**
 * Riproduzione dei podcast, con una sessione sua: il lettore e la coda della musica non si toccano.
 * Quando parte un episodio la musica si ferma perché perde l'audio, e viceversa.
 */
@OptIn(UnstableApi::class)
class PodcastService : MediaSessionService() {
    internal lateinit var player: ExoPlayer
    private lateinit var session: MediaSession
    private val main = MainScope()
    private val http = DefaultHttpDataSource.Factory()
    private var item: FeedItem? = null
    private var ticker: Job? = null
    private var sleepAt = 0L
    private var sleepAtEnd = false
    private var failed = false

    override fun onCreate() {
        super.onCreate()
        Podcasts.init(this)
        // I messaggi di errore di Media3 contengono l'indirizzo richiesto.
        if (!BuildConfig.DEBUG) androidx.media3.common.util.Log.setLogLevel(androidx.media3.common.util.Log.LOG_LEVEL_OFF)
        http.setUserAgent("OrtixMusica/${BuildConfig.VERSION_NAME}")
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http)))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(UserPreferences.getRewindSecs() * 1000L)
            .setSeekForwardIncrementMs(UserPreferences.getFastForwardSecs() * 1000L)
            .build()
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!isPlaying) pausedNow()
                publish()
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) finish(markPlayed = true)
                publish()
            }

            override fun onPlayerError(error: PlaybackException) {
                failed = true
                publish()
            }

            override fun onPositionDiscontinuity(
                old: Player.PositionInfo, new: Player.PositionInfo, reason: Int
            ) = publish()
        })
        val open = Intent(this, MainActivity::class.java).putExtra(OPEN, true)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        session = MediaSession.Builder(this, player)
            .setId("ortix-podcast")
            .setSessionActivity(PendingIntent.getActivity(this, 7106, open, PendingIntent.FLAG_IMMUTABLE))
            .build()
        session.setMediaButtonPreferences(
            listOf(
                CommandButton.Builder(CommandButton.ICON_SKIP_BACK).setDisplayName(getString(R.string.pc_rewind))
                    .setPlayerCommand(Player.COMMAND_SEEK_BACK).build(),
                CommandButton.Builder(CommandButton.ICON_SKIP_FORWARD).setDisplayName(getString(R.string.pc_forward))
                    .setPlayerCommand(Player.COMMAND_SEEK_FORWARD).build(),
            )
        )
        addSession(session)
        PodcastPlayer.service = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getLongExtra(EPISODE, 0) ?: 0
        if (id != 0L) {
            if (id == item?.id && !failed) player.play() else start(id)
            return START_NOT_STICKY
        }
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession = session

    private fun start(id: Long) {
        savePosition()
        main.launch {
            val next = withContext(Dispatchers.IO) {
                DBReader.getFeedItem(id)?.also { if (it.feed == null) return@withContext null }
            } ?: return@launch
            val media = next.media ?: return@launch
            val feed = next.feed
            val preferences = feed.preferences
            val local = media.localFileUrl?.takeIf { media.isDownloaded && File(it).isFile }
            if (local == null && !Podcasts.network) return@launch

            val authorization = if (local != null) null
            else Feeds.authorization(media.downloadUrl, preferences?.username, preferences?.password)
            http.setDefaultRequestProperties(if (authorization == null) emptyMap() else mapOf("Authorization" to authorization))
            // Con una password i reindirizzamenti li segue Android, che non la passa ad altri server.
            http.setAllowCrossProtocolRedirects(authorization == null)

            item = next
            failed = false
            val image = next.imageLocation?.takeIf { Podcasts.network }
            val metadata = MediaMetadata.Builder()
                .setTitle(next.title)
                .setArtist(feed.title)
                .setArtworkUri(image?.let(Uri::parse))
                // Ortix Scrobbler ignora gli annunci: un podcast non è un ascolto di musica.
                .setExtras(Bundle().apply { putLong("android.media.metadata.ADVERTISEMENT", 1L) })
                .build()
            var from = media.position.toLong()
            if (from <= 0) from = (preferences?.feedSkipIntro ?: 0) * 1000L
            if (media.duration > 0 && from >= media.duration - 1000) from = 0
            player.setMediaItem(
                MediaItem.Builder()
                    .setMediaId(next.id.toString())
                    .setUri(local?.let { Uri.fromFile(File(it)) } ?: Uri.parse(media.downloadUrl))
                    .setMediaMetadata(metadata)
                    .build(),
                from
            )
            val speed = preferences?.feedPlaybackSpeed ?: FeedPreferences.SPEED_USE_GLOBAL
            player.setPlaybackSpeed(if (speed == FeedPreferences.SPEED_USE_GLOBAL) UserPreferences.getPlaybackSpeed() else speed)
            player.prepare()
            player.play()
            tick()
        }
    }

    private fun tick() {
        ticker?.cancel()
        ticker = main.launch {
            var seconds = 0
            while (true) {
                delay(1000)
                if (sleepAt > 0 && System.currentTimeMillis() >= sleepAt) {
                    sleepAt = 0
                    player.pause()
                }
                if (player.isPlaying) {
                    val ending = (item?.feed?.preferences?.feedSkipEnding ?: 0) * 1000L
                    val left = player.duration - player.currentPosition
                    if (ending > 0 && player.duration > ending && left <= ending) finish(markPlayed = true)
                    else if (++seconds % 5 == 0) savePosition()
                }
                publish()
            }
        }
    }

    private fun publish() {
        val current = item ?: return
        PodcastPlayer.state.value = Playing(
            current.id, current.title.orEmpty(), current.feed.title.orEmpty(), current.imageLocation,
            player.playWhenReady && player.playbackState != Player.STATE_ENDED,
            player.currentPosition.coerceAtLeast(0),
            player.duration.takeIf { it != C.TIME_UNSET } ?: (current.media?.duration?.toLong() ?: 0),
            player.playbackParameters.speed,
            if (sleepAtEnd) -1 else (sleepAt - System.currentTimeMillis()).coerceAtLeast(0),
            failed,
        )
    }

    /** Scrive posizione e durata. Dove si è arrivati non si perde anche se l'app viene chiusa. */
    private fun savePosition() {
        val media = item?.media ?: return
        if (player.playbackState == Player.STATE_ENDED || player.playbackState == Player.STATE_IDLE) return
        val position = player.currentPosition
        if (position <= 0) return
        media.position = position.toInt()
        if (player.duration != C.TIME_UNSET) media.duration = player.duration.toInt()
        media.setLastPlayedTimeHistory(java.util.Date())
        Podcasts.scope.launch {
            val adapter = PodDBAdapter.getInstance()
            adapter.open()
            adapter.setFeedMediaPlaybackInformation(media)
            adapter.close()
        }
    }

    private fun pausedNow() {
        savePosition()
        Podcasts.scope.launch {
            Podcasts.changed()
            Sync.ifEnabled()
        }
    }

    internal fun toggle() {
        if (player.isPlaying) player.pause() else {
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            failed = false
            player.play()
        }
    }

    internal fun speed(value: Float) {
        player.setPlaybackSpeed(value)
        val feed = item?.feed ?: return
        Podcasts.scope.launch {
            if (feed.preferences.feedPlaybackSpeed != FeedPreferences.SPEED_USE_GLOBAL) {
                feed.preferences.feedPlaybackSpeed = value
                Podcasts.await(DBWriter.setFeedPreferences(feed.preferences))
            } else {
                UserPreferences.setPlaybackSpeed(value)
            }
        }
        publish()
    }

    /** Minuti al timer; 0 lo spegne, -1 ferma alla fine dell'episodio. */
    internal fun sleep(minutes: Int) {
        sleepAtEnd = minutes < 0
        sleepAt = if (minutes > 0) System.currentTimeMillis() + minutes * 60_000L else 0
        publish()
    }

    /** L'episodio finisce: segnato ascoltato, tolto dalla coda, e parte il successivo. */
    internal fun finish(markPlayed: Boolean) {
        val done = item ?: return
        if (!markPlayed) savePosition()
        item = null
        val stopHere = markPlayed && sleepAtEnd
        sleepAtEnd = false
        player.pause()
        main.launch {
            val next = withContext(Dispatchers.IO) {
                val queue = DBReader.getQueue()
                val index = queue.indexOfFirst { it.id == done.id }
                val following = queue.getOrNull(index + 1) ?: queue.firstOrNull { it.id != done.id }
                if (markPlayed) complete(done)
                Podcasts.changed()
                following
            }
            if (next != null && !stopHere) start(next.id) else close()
            Podcasts.scope.launch { Sync.ifEnabled() }
        }
    }

    private fun complete(done: FeedItem) {
        val media = done.media ?: return
        DBWriter.markItemsPlayed(FeedItem.PLAYED, true, listOf(done)).get()
        DBWriter.addItemToPlaybackHistory(media).get()
        DBWriter.removeQueueItem(this, false, done).get()
        val action = done.feed.preferences.autoDeleteAction
        val delete = action == FeedPreferences.AutoDeleteAction.ALWAYS ||
            action == FeedPreferences.AutoDeleteAction.GLOBAL && UserPreferences.isAutoDelete()
        if (delete && media.isDownloaded && !done.isTagged(FeedItem.TAG_FAVORITE)) {
            DBWriter.deleteFeedMediaOfItem(this, media).get()
        }
    }

    internal fun close() {
        savePosition()
        ticker?.cancel()
        item = null
        PodcastPlayer.state.value = null
        player.stop()
        player.clearMediaItems()
        stopSelf()
    }

    override fun onDestroy() {
        savePosition()
        PodcastPlayer.service = null
        PodcastPlayer.state.value = null
        main.cancel()
        session.release()
        player.release()
        super.onDestroy()
    }

    companion object {
        const val EPISODE = "episode"
        const val OPEN = "open_podcast"
    }
}
