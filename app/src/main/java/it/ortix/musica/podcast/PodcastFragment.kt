// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica.podcast

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.navigation.fragment.findNavController
import com.mardous.booming.core.model.LibraryMargin
import it.ortix.musica.ui.OrtixFragment

class PodcastFragment : OrtixFragment() {
    @Composable
    override fun Screen(margin: Int) {
        // La scheda sta sopra la barra in basso: serve anche la sua altezza, che [margin] non conta.
        val bars by library.getFabMargin().observeAsState(LibraryMargin(0))
        PodcastScreen(bars.margin, ::back)
    }
}

/** Le stesse impostazioni della scheda Podcast, aperte dalle Impostazioni dell'app. */
class PodcastSettingsFragment : OrtixFragment() {
    @Composable
    override fun Screen(margin: Int) = PodcastSettings(margin) { findNavController().popBackStack() }
}
