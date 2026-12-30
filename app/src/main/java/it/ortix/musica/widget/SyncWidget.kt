// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica.widget

import android.content.ComponentName
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.mardous.booming.R
import com.mardous.booming.core.appwidgets.BoomingWidget
import com.mardous.booming.core.appwidgets.WidgetColors
import com.mardous.booming.core.appwidgets.component.NextButton
import com.mardous.booming.core.appwidgets.component.PlayPauseButton
import com.mardous.booming.core.appwidgets.component.PreviousButton
import com.mardous.booming.core.appwidgets.component.TrackText
import com.mardous.booming.core.appwidgets.component.WidgetArtwork
import com.mardous.booming.core.appwidgets.component.WidgetShape
import com.mardous.booming.core.appwidgets.component.fillBackground
import com.mardous.booming.core.appwidgets.config.WidgetConfig
import com.mardous.booming.core.appwidgets.config.WidgetSetting
import com.mardous.booming.core.appwidgets.openApp
import com.mardous.booming.core.appwidgets.state.PlaybackState
import com.mardous.booming.MainActivity
import it.ortix.musica.sync.HeadKind
import it.ortix.musica.ui.SyncWatch
import it.ortix.musica.ui.title
import it.ortix.musica.ui.whenText

/** Riproduzione e, sotto, l'ultimo stato di Syncthing con la sua ora. Non lo controlla mai da solo: lo riceve quando l'app è aperta. */
class SyncWidget : BoomingWidget() {
    override val settings: List<WidgetSetting> = listOf(WidgetSetting.DynamicColors)
    override val sizeMode = SizeMode.Exact

    @Composable
    override fun Content(playbackState: PlaybackState, colors: WidgetColors, config: WidgetConfig) {
        Column(GlanceModifier.fillMaxSize().fillBackground(colors.surface, WidgetShape.Card).openApp().padding(12.dp)) {
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                WidgetArtwork(playbackState.songId, colors, GlanceModifier.size(56.dp))
                Column(GlanceModifier.defaultWeight().padding(start = 12.dp)) { TrackText(playbackState, colors, 15.sp, 13.sp) }
            }
            Spacer(GlanceModifier.defaultWeight())
            Row(GlanceModifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically, horizontalAlignment = Alignment.CenterHorizontally) {
                if (LocalSize.current.width >= 232.dp) { PreviousButton(GlanceModifier.size(48.dp), colors, WidgetShape.Scallop); Spacer(GlanceModifier.width(8.dp)) }
                PlayPauseButton(GlanceModifier.width(96.dp).fillMaxHeight(), playbackState, colors, WidgetShape.Stadium)
                if (LocalSize.current.width >= 232.dp) { Spacer(GlanceModifier.width(8.dp)); NextButton(GlanceModifier.size(48.dp), colors, WidgetShape.Scallop) }
            }
            Spacer(GlanceModifier.defaultWeight())
            Status(playbackState, colors)
        }
    }

    @Composable
    private fun Status(state: PlaybackState, colors: WidgetColors) {
        val context = LocalContext.current
        val sync = state.sync
        val intent = Intent(SyncWatch.ACTION_SHOW).setComponent(ComponentName(context, MainActivity::class.java)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        Row(GlanceModifier.fillMaxWidth().height(44.dp).clickable(actionStartActivity(intent)), verticalAlignment = Alignment.CenterVertically) {
            Image(ImageProvider((sync?.kind ?: HeadKind.UNVERIFIED).icon), null, GlanceModifier.size(20.dp), colorFilter = ColorFilter.tint(colors.artist))
            Column(GlanceModifier.defaultWeight().padding(start = 10.dp)) {
                Text(context.getString(R.string.hd_prefix, sync?.title(context) ?: context.getString(R.string.sync_widget_never)), style = TextStyle(color = colors.onSurface, fontSize = 13.sp), maxLines = 1)
                sync?.at?.let { Text(context.getString(R.string.sy_checked_at, whenText(context, it)), style = TextStyle(color = colors.artist, fontSize = 12.sp), maxLines = 1) }
            }
        }
    }
}
