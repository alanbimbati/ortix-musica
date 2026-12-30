// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import com.mardous.booming.R
import com.mardous.booming.core.model.LibraryMargin
import com.mardous.booming.extensions.materialSharedAxis
import com.mardous.booming.playback.library.MediaIDs
import com.mardous.booming.ui.screen.library.LibraryViewModel
import com.mardous.booming.ui.screen.player.PlayerViewModel
import com.mardous.booming.ui.theme.BoomingMusicTheme
import it.ortix.musica.radio.OrtixRadio
import org.koin.androidx.viewmodel.ext.android.activityViewModel

abstract class OrtixFragment : Fragment() {
    protected val library: LibraryViewModel by activityViewModel()

    @Composable
    protected abstract fun Screen(margin: Int)

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View =
        ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                BoomingMusicTheme {
                    val margin by library.getMiniPlayerMargin().observeAsState(LibraryMargin(0))
                    Screen(margin.totalMargin)
                }
            }
        }

    override fun onViewCreated(view: View, state: Bundle?) {
        super.onViewCreated(view, state)
        materialSharedAxis(view)
    }

    protected fun back() { requireActivity().onBackPressedDispatcher.onBackPressed() }
}

class RadioFragment : OrtixFragment() {
    private val player: PlayerViewModel by activityViewModel()

    @Composable
    override fun Screen(margin: Int) = RadioScreen(
        margin = margin,
        onBack = ::back,
        onStart = { player.playMediaId(MediaIDs.RADIO) },
        onStation = { player.playMediaId(MediaIDs.getPathId(MediaIDs.STATION, OrtixRadio.id(it))) },
        onSyncthing = { findNavController().navigate(R.id.nav_syncthing) },
    )
}

class HistoryFragment : OrtixFragment() {
    @Composable
    override fun Screen(margin: Int) = HistoryScreen(margin, ::back)
}

class SyncthingFragment : OrtixFragment() {
    @Composable
    override fun Screen(margin: Int) = SyncthingScreen(margin, ::back)
}
