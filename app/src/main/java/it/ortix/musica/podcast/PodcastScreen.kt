// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica.podcast

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab as MaterialTab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.unit.dp
import androidx.core.text.HtmlCompat
import coil3.compose.AsyncImage
import com.mardous.booming.R
import com.mardous.booming.extensions.showToast
import com.mardous.booming.ui.component.compose.CollapsibleAppBarScaffold
import de.danoeh.antennapod.model.feed.Feed
import de.danoeh.antennapod.model.feed.FeedItem
import de.danoeh.antennapod.model.feed.FeedPreferences
import de.danoeh.antennapod.storage.database.DBReader
import de.danoeh.antennapod.storage.database.DBWriter
import de.danoeh.antennapod.storage.preferences.UserPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val PAGE = 200

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PodcastScreen(margin: Int, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val revision by Podcasts.revision.collectAsState()
    val progress by Downloads.progress.collectAsState()
    var tab by rememberSaveable { mutableStateOf(Tab.Queue) }
    var feedId by rememberSaveable { mutableStateOf<Long?>(null) }
    var limit by rememberSaveable { mutableStateOf(PAGE) }
    var open by remember { mutableStateOf<FeedItem?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Feed?>(null) }
    var askNetwork by remember { mutableStateOf<(() -> Unit)?>(null) }
    var refreshing by remember { mutableStateOf(false) }

    val listing by produceState<Listing?>(null, tab, feedId, limit, revision, progress.keys) {
        value = withContext(Dispatchers.IO) { Listing.load(tab, feedId, limit) }
    }

    fun io(block: suspend () -> Unit) {
        scope.launch(Dispatchers.IO) { block() }
    }

    /** La prima volta che serve la rete si chiede, dicendo a chi va la richiesta. */
    fun withNetwork(action: () -> Unit) {
        if (Podcasts.network) action() else askNetwork = action
    }

    fun refresh(only: Long?) = withNetwork {
        if (refreshing) return@withNetwork
        refreshing = true
        Podcasts.scope.launch {
            val result = Feeds.refresh(only)
            Sync.ifEnabled()
            withContext(Dispatchers.Main) {
                refreshing = false
                if (result.failed.isNotEmpty()) {
                    context.showToast(context.getString(R.string.pc_refresh_failed, result.failed.joinToString()))
                }
            }
        }
    }

    fun play(item: FeedItem) {
        if (!PodcastPlayer.play(context, item)) withNetwork { PodcastPlayer.play(context, item) }
    }

    if (settings) {
        PodcastSettings(margin) { settings = false }
        return
    }
    BackHandler(feedId != null) { feedId = null; limit = PAGE }

    val feed = if (feedId != null) listing?.feeds?.firstOrNull() else null
    CollapsibleAppBarScaffold(
        title = feed?.title ?: stringResource(R.string.pc_title),
        onBackClick = { if (feedId != null) { feedId = null; limit = PAGE } else onBack() },
        showNavigationButton = feedId != null,
        miniPlayerMargin = margin,
        actions = {
            IconButton({ refresh(feedId) }) { Icon(painterResource(R.drawable.ic_sync_24dp), stringResource(R.string.pc_refresh)) }
            if (feed == null) {
                IconButton({ adding = true }) { Icon(painterResource(R.drawable.ic_add_24dp), stringResource(R.string.pc_add)) }
                IconButton({ settings = true }) { Icon(painterResource(R.drawable.ic_settings_24dp), stringResource(R.string.pc_settings)) }
            } else {
                IconButton({ editing = feed }) { Icon(painterResource(R.drawable.ic_settings_24dp), stringResource(R.string.pc_feed_settings)) }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (refreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (feed == null) {
                PrimaryScrollableTabRow(selectedTabIndex = tab.ordinal, edgePadding = 8.dp) {
                    Tab.entries.forEach {
                        MaterialTab(tab == it, { tab = it; limit = PAGE }, text = { Text(stringResource(it.title)) })
                    }
                }
            }
            val data = listing
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 8.dp)) {
                if (data == null) return@LazyColumn
                if (feed == null && tab == Tab.Subscriptions) {
                    if (data.feeds.isEmpty()) item { Empty(R.string.pc_no_subscriptions) }
                    items(data.feeds, key = { it.id }) { f ->
                        FeedRow(f, data.unplayed[f.id] ?: 0) { feedId = f.id; limit = PAGE }
                    }
                } else {
                    if (feed != null) item { FeedHeader(feed) }
                    if (data.episodes.isEmpty()) item { Empty(if (tab == Tab.Queue && feed == null) R.string.pc_queue_empty else R.string.pc_nothing) }
                    if (tab == Tab.Inbox && feed == null && data.episodes.isNotEmpty()) item {
                        TextButton({ io { Actions.clearNew() } }, Modifier.padding(horizontal = 8.dp)) { Text(stringResource(R.string.pc_clear_inbox)) }
                    }
                    itemsIndexed(data.episodes, key = { _, e -> e.id }) { _, episode ->
                        EpisodeRow(episode, progress[episode.media?.id], episode.id in data.queue, episode.id in data.favorites,
                            onOpen = { open = episode }, onPlay = { play(episode) })
                    }
                    if (data.episodes.size >= limit) item {
                        TextButton({ limit += PAGE }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.pc_more)) }
                    }
                }
            }
            PlayerBar()
        }
    }

    open?.let { episode ->
        val data = listing
        EpisodeSheet(
            episode, data?.queue?.contains(episode.id) == true, data?.favorites?.contains(episode.id) == true,
            inQueueTab = tab == Tab.Queue && feedId == null,
            onDismiss = { open = null },
            onPlay = { play(episode); open = null },
            onDownload = { withNetwork { Actions.download(episode) }; open = null },
            io = { block -> io { block() }; open = null },
        )
    }
    if (adding) AddDialog(onDismiss = { adding = false }) { url, user, password ->
        adding = false
        io {
            val address = State.feedKey(if ("://" in url) url else "https://$url")
            if (!Feeds.isWebAddress(address)) {
                withContext(Dispatchers.Main) { context.showToast(R.string.pc_bad_address) }
                return@io
            }
            Podcasts.lock.lockAndRun { Feeds.add(listOf(address to null)) }
            val added = Feeds.byKey()[address] ?: return@io
            if (user.isNotEmpty()) Feeds.setCredentials(added, user, password)
            withContext(Dispatchers.Main) { refresh(added.id) }
        }
    }
    editing?.let { f -> FeedSettings(f, onDismiss = { editing = null }, onRemoved = { editing = null; feedId = null }) }
    askNetwork?.let { action ->
        val hosts by produceState("") {
            value = withContext(Dispatchers.IO) {
                Feeds.subscribed().mapNotNull { android.net.Uri.parse(it.downloadUrl).host }.distinct().take(12).joinToString()
            }
        }
        AlertDialog(
            onDismissRequest = { askNetwork = null },
            title = { Text(stringResource(R.string.pc_network_title)) },
            text = { Text(stringResource(R.string.pc_network_text) + if (hosts.isEmpty()) "" else "\n\n$hosts") },
            confirmButton = { TextButton({ Podcasts.network = true; askNetwork = null; action() }) { Text(stringResource(R.string.pc_allow)) } },
            dismissButton = { TextButton({ askNetwork = null }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

private suspend fun <T> kotlinx.coroutines.sync.Mutex.lockAndRun(block: () -> T): T {
    lock()
    try {
        return block()
    } finally {
        unlock()
    }
}

@Composable
private fun Empty(text: Int) = Text(
    stringResource(text), Modifier.fillMaxWidth().padding(32.dp), color = MaterialTheme.colorScheme.onSurfaceVariant
)

/** La copertina si scarica solo con la rete accesa. */
@Composable
private fun Cover(url: String?, size: Int) {
    Box(
        Modifier.size(size.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.icon_podcast), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (Podcasts.network && url != null) AsyncImage(url, null, Modifier.fillMaxSize())
    }
}

@Composable
private fun FeedRow(feed: Feed, unplayed: Int, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(feed.imageUrl, 56)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(feed.title.orEmpty(), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            if (feed.hasLastUpdateFailed()) Text(stringResource(R.string.pc_feed_failed), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        if (unplayed > 0) Badge(containerColor = MaterialTheme.colorScheme.primary) { Text(unplayed.toString()) }
    }
}

@Composable
private fun FeedHeader(feed: Feed) {
    Row(Modifier.fillMaxWidth().padding(16.dp)) {
        Cover(feed.imageUrl, 88)
        Spacer(Modifier.width(12.dp))
        Column {
            feed.author?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
            Text(plain(feed.description), maxLines = 4, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun plain(html: String?) =
    HtmlCompat.fromHtml(html.orEmpty(), HtmlCompat.FROM_HTML_MODE_COMPACT).toString().replace("\uFFFC", "").trim()

private fun time(millis: Long) = DateUtils.formatElapsedTime(millis / 1000)

@Composable
private fun EpisodeRow(
    item: FeedItem, downloading: Int?, queued: Boolean, favorite: Boolean, onOpen: () -> Unit, onPlay: () -> Unit,
) {
    val media = item.media
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(item.imageLocation, 48)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            val details = listOfNotNull(
                item.pubDate?.let { DateUtils.formatDateTime(LocalContext.current, it.time, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH) },
                media?.duration?.takeIf { it > 0 }?.let { time(it.toLong()) },
                if (item.isPlayed) stringResource(R.string.pc_played) else null,
                if (queued) stringResource(R.string.pc_in_queue) else null,
                if (favorite) "★" else null,
                if (downloading != null && downloading < 0) stringResource(if (Podcasts.downloadMetered) R.string.pc_waiting else R.string.pc_waiting_wifi)
                else if (downloading != null) stringResource(R.string.pc_downloading, downloading)
                else if (media?.isDownloaded == true) stringResource(R.string.pc_downloaded) else null,
            ).joinToString(" · ")
            Text(item.feed?.title.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                item.title.orEmpty(), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge,
                color = if (item.isPlayed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (media != null && media.position > 0 && media.duration > 0 && !item.isPlayed) {
                LinearProgressIndicator({ media.position.toFloat() / media.duration }, Modifier.fillMaxWidth().padding(top = 4.dp))
            }
        }
        if (media != null) IconButton(onPlay) { Icon(painterResource(R.drawable.ic_play_24dp), stringResource(R.string.pc_play)) }
    }
    HorizontalDivider()
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun EpisodeSheet(
    item: FeedItem, queued: Boolean, favorite: Boolean, inQueueTab: Boolean,
    onDismiss: () -> Unit, onPlay: () -> Unit, onDownload: () -> Unit, io: (() -> Unit) -> Unit,
) {
    val description by produceState("", item.id) {
        value = withContext(Dispatchers.IO) { DBReader.loadDescriptionOfFeedItem(item); plain(item.description) }
    }
    val media = item.media
    ModalBottomSheet(sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(item.title.orEmpty(), style = MaterialTheme.typography.titleLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (media != null) Button(onPlay) { Text(stringResource(R.string.pc_play)) }
                if (media != null) OutlinedButton({ io { if (queued) Actions.removeFromQueue(item) else Actions.addToQueue(item) } }) {
                    Text(stringResource(if (queued) R.string.pc_remove_queue else R.string.pc_add_queue))
                }
                if (media != null) {
                    if (media.isDownloaded) OutlinedButton({ io { Actions.delete(item) } }) { Text(stringResource(R.string.pc_delete_download)) }
                    else OutlinedButton(onDownload) { Text(stringResource(R.string.pc_download)) }
                }
                OutlinedButton({ io { Actions.favorite(item, !favorite) } }) {
                    Text(stringResource(if (favorite) R.string.pc_unfavorite else R.string.pc_favorite))
                }
                OutlinedButton({ io { Actions.played(item, !item.isPlayed) } }) {
                    Text(stringResource(if (item.isPlayed) R.string.pc_mark_unplayed else R.string.pc_mark_played))
                }
                if (inQueueTab) {
                    TextButton({ io { Actions.move(item) { _, _ -> 0 } } }) { Text(stringResource(R.string.pc_move_top)) }
                    TextButton({ io { Actions.move(item) { i, _ -> i - 1 } } }) { Text(stringResource(R.string.pc_move_up)) }
                    TextButton({ io { Actions.move(item) { i, _ -> i + 1 } } }) { Text(stringResource(R.string.pc_move_down)) }
                    TextButton({ io { Actions.move(item) { _, last -> last } } }) { Text(stringResource(R.string.pc_move_bottom)) }
                }
            }
            Text(description, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun PlayerBar() {
    val state by PodcastPlayer.state.collectAsState()
    val playing = state ?: return
    var expanded by rememberSaveable { mutableStateOf(false) }
    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Column {
            LinearProgressIndicator({ if (playing.duration > 0) (playing.position.toFloat() / playing.duration).coerceIn(0f, 1f) else 0f }, Modifier.fillMaxWidth())
            Row(Modifier.clickable { expanded = true }.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(playing.image, 40)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(playing.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (playing.failed) stringResource(R.string.pc_play_failed) else "${time(playing.position)} / ${time(playing.duration)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (playing.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                PlayButton(playing.playing)
            }
        }
    }
    if (!expanded) return
    var dragging by remember { mutableStateOf<Float?>(null) }
    ModalBottomSheet(sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), onDismissRequest = { expanded = false }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Cover(playing.image, 160)
            Text(playing.podcast, style = MaterialTheme.typography.labelLarge)
            Text(playing.title, style = MaterialTheme.typography.titleLarge)
            Slider(
                value = dragging ?: playing.position.toFloat(),
                valueRange = 0f..playing.duration.coerceAtLeast(1).toFloat(),
                onValueChange = { dragging = it },
                onValueChangeFinished = { dragging?.let { PodcastPlayer.seekTo(it.toLong()) }; dragging = null },
            )
            Text("${time(dragging?.toLong() ?: playing.position)} / ${time(playing.duration)}")
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton({ PodcastPlayer.back() }) {
                    Icon(painterResource(R.drawable.ic_fast_forward_24dp), stringResource(R.string.pc_rewind), Modifier.scale(-1f, 1f))
                }
                PlayButton(playing.playing)
                IconButton({ PodcastPlayer.forward() }) { Icon(painterResource(R.drawable.ic_fast_forward_24dp), stringResource(R.string.pc_forward)) }
            }
            Text(stringResource(R.string.pc_speed), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { speed ->
                    FilterChip(playing.speed == speed, { PodcastPlayer.speed(speed) }, { Text("$speed×") })
                }
            }
            Text(
                stringResource(R.string.pc_sleep) + when {
                    playing.sleep < 0 -> ": " + stringResource(R.string.pc_sleep_end)
                    playing.sleep > 0 -> ": " + time(playing.sleep)
                    else -> ""
                }, style = MaterialTheme.typography.titleSmall,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(playing.sleep == 0L, { PodcastPlayer.sleep(0) }, { Text(stringResource(R.string.pc_off)) })
                listOf(5, 15, 30, 60).forEach { m -> FilterChip(false, { PodcastPlayer.sleep(m) }, { Text("$m min") }) }
                FilterChip(playing.sleep < 0, { PodcastPlayer.sleep(-1) }, { Text(stringResource(R.string.pc_sleep_end)) })
            }
            Row {
                TextButton({ PodcastPlayer.next() }) { Text(stringResource(R.string.pc_next)) }
                TextButton({ PodcastPlayer.stop(); expanded = false }) { Text(stringResource(R.string.pc_stop)) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun PlayButton(playing: Boolean) = IconButton({ PodcastPlayer.toggle() }) {
    Icon(
        painterResource(if (playing) R.drawable.ic_pause_24dp else R.drawable.ic_play_24dp),
        stringResource(if (playing) R.string.pc_pause else R.string.pc_play),
    )
}

@Composable
private fun AddDialog(onDismiss: () -> Unit, onAdd: (String, String, String) -> Unit) {
    var url by rememberSaveable { mutableStateOf("") }
    var user by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pc_add)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(url, { url = it }, label = { Text(stringResource(R.string.pc_address)) }, singleLine = true)
                OutlinedTextField(user, { user = it }, label = { Text(stringResource(R.string.pc_user)) }, singleLine = true)
                OutlinedTextField(password, { password = it }, label = { Text(stringResource(R.string.pc_password)) }, singleLine = true, visualTransformation = PasswordVisualTransformation())
            }
        },
        confirmButton = { TextButton({ onAdd(url.trim(), user.trim(), password) }, enabled = url.isNotBlank()) { Text(stringResource(R.string.pc_subscribe)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FeedSettings(feed: Feed, onDismiss: () -> Unit, onRemoved: () -> Unit) {
    val p = feed.preferences
    var title by rememberSaveable { mutableStateOf(feed.customTitle.orEmpty()) }
    var speed by remember { mutableStateOf(p.feedPlaybackSpeed) }
    var intro by rememberSaveable { mutableStateOf(p.feedSkipIntro.toString()) }
    var ending by rememberSaveable { mutableStateOf(p.feedSkipEnding.toString()) }
    var autoDelete by remember { mutableStateOf(p.autoDeleteAction) }
    var keep by remember { mutableStateOf(p.keepUpdated) }
    var user by rememberSaveable { mutableStateOf(p.username.orEmpty()) }
    var password by remember { mutableStateOf(p.password.orEmpty()) }
    var removing by remember { mutableStateOf(false) }

    if (removing) {
        AlertDialog(
            onDismissRequest = { removing = false },
            title = { Text(stringResource(R.string.pc_unsubscribe)) },
            text = { Text(stringResource(if (Podcasts.sync) R.string.pc_unsubscribe_synced else R.string.pc_unsubscribe_text, feed.title.orEmpty())) },
            confirmButton = { TextButton({ onRemoved(); Podcasts.scope.launch { Actions.unsubscribe(feed); Sync.ifEnabled() } }) { Text(stringResource(R.string.pc_unsubscribe)) } },
            dismissButton = { TextButton({ removing = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        // Con la tastiera aperta la finestra si accorcia: «OK» resta raggiungibile senza chiuderla.
        modifier = Modifier.systemBarsPadding().imePadding(),
        properties = DialogProperties(decorFitsSystemWindows = false),
        title = { Text(stringResource(R.string.pc_feed_settings)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text(stringResource(R.string.pc_custom_title)) }, singleLine = true)
                Text(stringResource(R.string.pc_speed))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(FeedPreferences.SPEED_USE_GLOBAL, 1f, 1.25f, 1.5f, 2f).forEach { value ->
                        FilterChip(speed == value, { speed = value }, {
                            Text(if (value == FeedPreferences.SPEED_USE_GLOBAL) stringResource(R.string.pc_default) else "$value×")
                        })
                    }
                }
                OutlinedTextField(intro, { intro = it.filter(Char::isDigit) }, label = { Text(stringResource(R.string.pc_skip_intro)) }, singleLine = true)
                OutlinedTextField(ending, { ending = it.filter(Char::isDigit) }, label = { Text(stringResource(R.string.pc_skip_ending)) }, singleLine = true)
                Text(stringResource(R.string.pc_auto_delete))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        FeedPreferences.AutoDeleteAction.GLOBAL to R.string.pc_default,
                        FeedPreferences.AutoDeleteAction.ALWAYS to R.string.pc_always,
                        FeedPreferences.AutoDeleteAction.NEVER to R.string.pc_never,
                    ).forEach { (value, label) -> FilterChip(autoDelete == value, { autoDelete = value }, { Text(stringResource(label)) }) }
                }
                FilterChip(keep, { keep = !keep }, { Text(stringResource(R.string.pc_keep_updated)) })
                OutlinedTextField(user, { user = it }, label = { Text(stringResource(R.string.pc_user)) }, singleLine = true)
                OutlinedTextField(password, { password = it }, label = { Text(stringResource(R.string.pc_password)) }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                TextButton({ removing = true }) { Text(stringResource(R.string.pc_unsubscribe), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton({
                onDismiss()
                Podcasts.scope.launch {
                    feed.setCustomTitle(title.trim().ifEmpty { null })
                    Podcasts.await(DBWriter.setFeedCustomTitle(feed))
                    p.feedPlaybackSpeed = speed
                    p.feedSkipIntro = intro.toIntOrNull() ?: 0
                    p.feedSkipEnding = ending.toIntOrNull() ?: 0
                    p.autoDeleteAction = autoDelete
                    p.keepUpdated = keep
                    p.username = user.trim()
                    p.password = password
                    Podcasts.await(DBWriter.setFeedPreferences(p))
                    Sync.ifEnabled()
                }
            }) { Text(stringResource(android.R.string.ok)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}
