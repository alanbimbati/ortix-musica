// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.reflect.Proxy

class OldDataTest {
    @Test
    fun `cancella token e interruttori di ListenBrainz e nient'altro`() {
        val old = setOf("listenbrainz_session", "listenbrainz_login", "listenbrainz_scrobbling_enabled", "listenbrainz_now_playing_enabled")
        val kept = setOf("network_features", "enable_history", "lrclib_enabled", "listening_on", "general_theme")
        assertEquals(old, OldData.leftovers(old + kept).toSet())
        assertEquals(emptyList<String>(), OldData.leftovers(kept))
    }

    /** Preferenze in memoria: bastano quelle vere/false. */
    private fun preferences(values: MutableMap<String, Any>): SharedPreferences {
        lateinit var editor: SharedPreferences.Editor
        val loader = javaClass.classLoader
        editor = Proxy.newProxyInstance(loader, arrayOf(SharedPreferences.Editor::class.java)) { _, m, a ->
            when (m.name) { "remove" -> values.remove(a[0]); "putBoolean" -> values[a[0] as String] = a[1] }
            if (m.name == "apply") null else if (m.name == "commit") true else editor
        } as SharedPreferences.Editor
        return Proxy.newProxyInstance(loader, arrayOf(SharedPreferences::class.java)) { _, m, a ->
            when (m.name) { "getBoolean" -> values[a[0]] ?: a[1]; "edit" -> editor; else -> error(m.name) }
        } as SharedPreferences
    }

    @Test
    fun `i colori Ortix arrivano una volta sola e non toccano il resto`() {
        val values = mutableMapOf<String, Any>("material_you" to true, "general_theme" to "dark", "black_theme" to true)
        OldData.useOrtixColors(preferences(values))
        assertEquals(mapOf<String, Any>("general_theme" to "dark", "black_theme" to true, "ortix_colors" to true), values)
        values["material_you"] = true
        OldData.useOrtixColors(preferences(values))
        assertEquals("una scelta fatta dopo resta", true, values["material_you"])
    }
}
