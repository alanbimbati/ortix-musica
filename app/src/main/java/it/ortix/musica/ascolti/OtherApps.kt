// Da Ortix Scrobbler 1.2.1 (fork di Pano Scrobbler di kawaiiDango), GPL-3.0-or-later: media/NLService.kt e media/SessListener.kt,
// commit 12b95826. Modificato: spento finché non lo si accende, nessuna notifica letta o mostrata, nessuna rete, scelta delle app più semplice.
package it.ortix.musica.ascolti

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Le scelte sugli ascolti delle altre app. In partenza è tutto spento e nessuna app è scelta. */
class OtherAppsSettings(private val context: Context) {
    private val prefs = Ascolti.get(context).prefs
    private val component = ComponentName(context, OtherApps::class.java)

    val enabled: Boolean get() = prefs.getBoolean("altre", false)

    /** Vero: tutte tranne [excluded]. Falso: solo [chosen]. */
    val everything: Boolean get() = prefs.getBoolean("altre_tutte", false)
    val chosen: Set<String> get() = prefs.getStringSet("altre_scelte", null).orEmpty().toSet()
    val excluded: Set<String> get() = prefs.getStringSet("altre_escluse", null).orEmpty().toSet()

    /** App sentite suonare, per poterle scegliere anche se non dichiarano di essere lettori. Solo i nomi dei pacchetti. */
    val seen: Set<String> get() = prefs.getStringSet("altre_viste", null).orEmpty().toSet()

    /** Android ha dato l'accesso. */
    val allowed: Boolean get() = context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

    fun wants(app: String): Boolean = enabled && app != context.packageName && if (everything) app !in excluded else app in chosen

    /** Da spento il servizio per Android non esiste: non compare nemmeno fra le app con accesso alle notifiche. */
    fun enable(on: Boolean) {
        prefs.edit(commit = true) { putBoolean("altre", on) }
        context.packageManager.setComponentEnabledSetting(
            component,
            if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
            PackageManager.DONT_KILL_APP,
        )
        OtherApps.refresh()
    }

    fun all(on: Boolean) = change { putBoolean("altre_tutte", on) }

    fun include(app: String, on: Boolean) = change {
        if (everything) putStringSet("altre_escluse", if (on) excluded - app else excluded + app)
        else putStringSet("altre_scelte", if (on) chosen + app else chosen - app)
    }

    internal fun saw(app: String) {
        if (app != context.packageName && app !in seen) prefs.edit { putStringSet("altre_viste", seen + app) }
    }

    private fun change(edit: android.content.SharedPreferences.Editor.() -> Unit) {
        prefs.edit { edit() }
        OtherApps.refresh()
    }

    /** I lettori installati, quelli già sentiti e quelli già scelti: delle altre app del telefono non si guarda niente. */
    fun apps(): List<App> {
        val pm = context.packageManager
        @Suppress("DEPRECATION")
        val players = pm.queryIntentServices(Intent("android.media.browse.MediaBrowserService"), 0).map { it.serviceInfo.packageName }
        return (players + seen + chosen + excluded).distinct().filter { it != context.packageName && it !in HIDDEN }
            .map { App(it, label(context, it)) }.sortedBy { it.name.lowercase() }
    }

    class App(val id: String, val name: String)

    companion object {
        const val SCROBBLER = "dev.ortix.scrobbler"

        /** Servizi di sistema che hanno una sessione ma non suonano niente di loro. */
        private val HIDDEN = setOf("com.android.bluetooth", "com.google.android.bluetooth", "com.android.server.telecom")

        fun label(context: Context, app: String): String =
            runCatching { context.packageManager.run { getApplicationLabel(getApplicationInfo(app, 0)).toString() } }.getOrDefault(app)

        /** Lo Scrobbler è installato e ascolta ancora: i due conterebbero le stesse cose. */
        fun scrobblerActive(context: Context): Boolean =
            SCROBBLER in NotificationManagerCompat.getEnabledListenerPackages(context) &&
                    runCatching { context.packageManager.getApplicationInfo(SCROBBLER, 0).enabled }.getOrDefault(false)

        fun scrobblerInstalled(context: Context): Boolean =
            runCatching { context.packageManager.getApplicationInfo(SCROBBLER, 0) }.isSuccess

        /** La schermata di Android dove si dà o si toglie l'accesso. */
        fun access(context: Context, own: Boolean): Intent =
            if (own && Build.VERSION.SDK_INT >= 30) Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(context, OtherApps::class.java).flattenToString())
            else Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
    }
}

/**
 * Sente che cosa suonano le altre app dalle loro sessioni multimediali. Android dà le sessioni solo a chi ha l'accesso alle notifiche,
 * ma qui non c'è nessun metodo che riceva una notifica, e da Android 12 il manifesto chiede di non consegnarne.
 */
class OtherApps : NotificationListenerService(), MediaSessionManager.OnActiveSessionsChangedListener {
    private val settings by lazy { OtherAppsSettings(this) }
    private val manager by lazy { getSystemService(MediaSessionManager::class.java) }
    private val component by lazy { ComponentName(this, OtherApps::class.java) }
    private val main = Handler(Looper.getMainLooper())
    private val sessions = HashMap<MediaSession.Token, Watched>()
    private var listening = false

    override fun onListenerConnected() {
        if (!settings.enabled) { runCatching { requestUnbind() }; return }
        instance = this
        _connected.value = true
        try {
            if (!listening) manager.addOnActiveSessionsChangedListener(this, component, main)
            listening = true
            look()
        } catch (e: SecurityException) {
            // L'accesso è stato tolto proprio adesso.
            Log.w(TAG, "Sessioni non disponibili", e)
        }
    }

    override fun onListenerDisconnected() = stop()

    override fun onDestroy() {
        stop()
        super.onDestroy()
    }

    private fun stop() {
        if (listening) manager.removeOnActiveSessionsChangedListener(this)
        listening = false
        sessions.values.forEach { it.close(forget = !settings.wants(it.app)) }
        sessions.clear()
        if (instance === this) { instance = null; _connected.value = false }
    }

    private fun look() {
        if (!listening) return
        val active = try { manager.getActiveSessions(component) } catch (e: SecurityException) { return }
        onActiveSessionsChanged(active)
        sessions.entries.removeAll { (_, w) -> !settings.wants(w.app).also { if (!it) w.close(forget = true) } }
        if (!settings.enabled) runCatching { stop(); requestUnbind() }
    }

    override fun onActiveSessionsChanged(controllers: List<MediaController>?) {
        for (c in controllers.orEmpty()) {
            val app = c.packageName
            // Basta una sessione aperta: chi comincia a suonare dopo non fa cambiare l'elenco, e non lo si saprebbe più.
            settings.saw(app)
            if (settings.wants(app) && c.sessionToken !in sessions) sessions[c.sessionToken] = Watched(MediaController(this, c.sessionToken))
        }
        // Una sessione che esce dall'elenco può tornare: si toglie solo quando l'app la chiude.
    }

    private inner class Watched(private val controller: MediaController) : MediaController.Callback() {
        val app: String = controller.packageName
        private val session = Ascolti.get(this@OtherApps).session(app)
        private val tag = controller.name()

        init {
            controller.registerCallback(this, main)
            onMetadataChanged(controller.metadata)
            onPlaybackStateChanged(controller.playbackState)
        }

        override fun onMetadataChanged(metadata: MediaMetadata?) {
            val track = metadata?.let { m -> OtherAppsRules.track(app, tag, m::getString, m::getLong) }
            val position = controller.playbackState?.now()
            session.run { follow(track, position, it) }
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            val playing = state?.state == PlaybackState.STATE_PLAYING && !OtherAppsRules.remote(
                app, tag, state.actions, state.extras?.getBoolean("com.spotify.music.extra.ACTIVE_PLAYBACK_LOCAL", true) ?: true)
            if (playing) settings.saw(app)
            val position = state?.now()
            session.run { followPlaying(playing, position, it) }
        }

        override fun onSessionDestroyed() {
            close(forget = false)
            sessions.remove(controller.sessionToken)
        }

        fun close(forget: Boolean) {
            controller.unregisterCallback(this)
            session.close(forget)
        }
    }

    companion object {
        private const val TAG = "AltreApp"
        @SuppressLint("StaticFieldLeak") // vive quanto il servizio
        private var instance: OtherApps? = null
        private val _connected = MutableStateFlow(false)

        /** Android ha avviato il servizio e le sessioni si vedono. */
        val connected: StateFlow<Boolean> = _connected

        /** Sono cambiate le scelte, o si vuole l'elenco aggiornato. Da chiamare dal thread principale. */
        fun refresh() { instance?.look() }

        /** La posizione adesso: quella dichiarata, più il tempo passato da allora. Null se l'app non la dice. */
        private fun PlaybackState.now(): Long? {
            if (position < 0) return null
            val since = lastPositionUpdateTime
            if (state != PlaybackState.STATE_PLAYING || since <= 0) return position
            return position + ((SystemClock.elapsedRealtime() - since).coerceAtLeast(0) * playbackSpeed).toLong()
        }

        /** Il nome della sessione: pubblico da Android 11, nascosto ma leggibile fino ad Android 8.1. */
        @SuppressLint("NewApi")
        private fun MediaController.name(): String =
            if (Build.VERSION.SDK_INT >= 30 || Build.VERSION.SDK_INT <= 27) runCatching { tag }.getOrNull().orEmpty() else ""
    }
}
