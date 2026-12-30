// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica

import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * Cancella ciò che la 0.1.0 salvava per ListenBrainz, tolto dalla 0.1.1: token cifrato, nome utente e interruttori.
 * Una coda di ascolti da inviare non c'è mai stata. Si fa a ogni avvio perché un backup della 0.1.0 può riportarli.
 */
object OldData {
    private const val PREFIX = "listenbrainz_"

    private const val COLORS = "ortix_colors"

    /**
     * Fino alla 0.1.2 i colori presi dallo sfondo erano accesi in partenza e l'app salvava quel valore da sola: trovarlo non vuol dire
     * che qualcuno l'abbia scelto. Si passa una volta ai colori Ortix; tema chiaro, scuro o nero restano. Chi li vuole li riaccende.
     */
    fun useOrtixColors(preferences: SharedPreferences) {
        if (!preferences.getBoolean(COLORS, false)) preferences.edit { remove("material_you"); putBoolean(COLORS, true) }
    }

    fun leftovers(keys: Set<String>): List<String> = keys.filter { it.startsWith(PREFIX) }

    fun clean(preferences: SharedPreferences) {
        val old = leftovers(preferences.all.keys)
        if (old.isNotEmpty()) preferences.edit { old.forEach(::remove) }
    }
}
