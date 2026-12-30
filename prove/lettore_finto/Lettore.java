// Ortix Musica, GPL-3.0-or-later. Un lettore finto per le prove: annuncia brani inventati con una sessione multimediale, senza suonare niente.
package PACCHETTO;

import android.app.Activity;
import android.content.Intent;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Bundle;

public class Lettore extends Activity {
    private static MediaSession session;

    @Override protected void onCreate(Bundle b) { super.onCreate(b); act(getIntent()); }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); act(i); }

    /** titolo, artista, durata (ms): il brano. stato: suona, pausa, chiudi. posizione in ms, -1 se ignota. */
    private void act(Intent i) {
        String title = i.getStringExtra("titolo"), state = i.getStringExtra("stato");
        if ("chiudi".equals(state)) { if (session != null) session.release(); session = null; moveTaskToBack(true); return; }
        if (title == null && state == null) return;
        if (session == null) { session = new MediaSession(getApplicationContext(), "finta"); session.setFlags(3); session.setActive(true); }
        if (title != null) {
            MediaMetadata.Builder m = new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, title.replace('_', ' '))
                .putLong(MediaMetadata.METADATA_KEY_DURATION, i.getIntExtra("durata", 60000));
            String artist = i.getStringExtra("artista");
            if (artist != null) m.putString(MediaMetadata.METADATA_KEY_ARTIST, artist.replace('_', ' '));
            session.setMetadata(m.build());
        }
        if (state != null) session.setPlaybackState(new PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY_PAUSE)
            .setState("suona".equals(state) ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, i.getIntExtra("posizione", 0), 1f).build());
        moveTaskToBack(true);
    }

    /** Dichiarato perché l'app risulti un lettore, come quelle vere. */
    public static class Servizio extends android.service.media.MediaBrowserService {
        @Override public BrowserRoot onGetRoot(String p, int u, Bundle b) { return null; }
        @Override public void onLoadChildren(String p, Result<java.util.List<android.media.browse.MediaBrowser.MediaItem>> r) { r.sendResult(null); }
    }
}
