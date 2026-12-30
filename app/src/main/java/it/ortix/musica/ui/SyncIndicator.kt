// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica.ui

import android.content.Context
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mardous.booming.R
import it.ortix.musica.sync.HeadKind
import it.ortix.musica.sync.Headline
import it.ortix.musica.sync.SyncMonitor

/** La prima riga: che cosa succede. */
fun Headline.title(c: Context): String = when {
    kind == HeadKind.UPDATED && names.isNotEmpty() -> c.getString(R.string.hd_updated_on, names.joinToString(", "))
    kind == HeadKind.SYNCING && songs == 0 && items == 0 -> c.getString(R.string.hd_sending)
    else -> c.getString(kind.title)
}

/** La seconda riga: quanto manca, oppure che cosa si può fare. Null se non c'è altro da dire. */
fun Headline.detail(c: Context): String? {
    val parts = ArrayList<String>()
    if (kind != HeadKind.OFF && kind != HeadKind.KEY) {
        if (songs > 0) parts += c.resources.getQuantityString(R.plurals.hd_songs_left, songs, songs, Formatter.formatShortFileSize(c, bytes))
        else if (items > 0) parts += c.resources.getQuantityString(R.plurals.hd_items_left, items, items)
        if (errors > 0) parts += c.resources.getQuantityString(R.plurals.hd_errors, errors, errors)
        if (conflicts > 0) parts += c.resources.getQuantityString(R.plurals.hd_conflicts, conflicts, conflicts)
    }
    when (kind) {
        HeadKind.UNVERIFIED -> if (noKey) parts += c.getString(R.string.hd_tap_to_link)
        HeadKind.KEY -> parts += c.getString(R.string.hd_tap_to_fix)
        HeadKind.OFF -> parts += good?.let { c.getString(R.string.hd_last_answer, whenText(c, it)) } ?: c.getString(R.string.hd_music_works)
        HeadKind.HERE -> parts += c.getString(R.string.hd_here_detail)
        else -> Unit
    }
    if (outside > 0 && folders > 0 && kind != HeadKind.CHECKING) parts += c.resources.getQuantityString(R.plurals.hd_outside, outside, outside)
    return parts.joinToString(" · ").ifEmpty { null }
}

/** La riga sempre visibile in cima alla schermata principale. Un tocco apre la schermata di Syncthing. */
@Composable
fun SyncIndicator(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val overview by org.koin.compose.koinInject<SyncMonitor>().overview.collectAsStateWithLifecycle()
    val head = remember(overview) { Headline.of(overview) }
    // Senza chiave parla Ortix, se ha assegnato una cartella a questa app.
    val ortix = rememberOrtix()?.takeIf { head.noKey && it.state.assegnata }
    val (icon, color, title) = ortix?.look() ?: Triple(head.kind.icon, head.kind.color, 0)
    val headline = if (ortix != null) stringResource(title) else head.title(context)
    val detail = if (ortix != null) ortix.state.spiegazione else head.detail(context)
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).semantics(mergeDescendants = true) { role = Role.Button },
    ) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(painterResource(icon), null, tint = colorResource(color), modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.hd_prefix, headline), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis)
                detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis) }
            }
        }
    }
}
