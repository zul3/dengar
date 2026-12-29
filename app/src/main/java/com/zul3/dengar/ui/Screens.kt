@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.zul3.dengar.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.window.Dialog
import com.zul3.dengar.data.Backup
import kotlinx.coroutines.launch
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.zul3.dengar.R
import com.zul3.dengar.data.Library
import com.zul3.dengar.data.LibraryState
import com.zul3.dengar.data.Playlist
import com.zul3.dengar.data.Song
import com.zul3.dengar.karaoke.Separator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.media3.common.Player
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.zul3.dengar.data.Settings
import com.zul3.dengar.download.DlItem
import com.zul3.dengar.download.DlStatus
import com.zul3.dengar.download.Downloads
import com.zul3.dengar.player.Karaoke
import com.zul3.dengar.player.PlayerConnection

private sealed interface Screen {
    data object Home : Screen
    data class PlaylistView(val id: String) : Screen
    data object NowPlaying : Screen
    data class Updates(val check: Boolean = false) : Screen
    data object Search : Screen
    data object Sound : Screen
    data object Mic : Screen
}

@Composable
fun DengarRoot(player: PlayerConnection, sharedLink: MutableState<String?>) {
    val lib by Library.state.collectAsStateWithLifecycle()
    var stack by remember { mutableStateOf(listOf<Screen>(Screen.Home)) }
    val screen = stack.last()
    fun open(s: Screen) { stack = stack + s }
    fun back() { if (stack.size > 1) stack = stack.dropLast(1) }
    BackHandler(enabled = stack.size > 1) { back() }

    val current = player.currentId?.let { lib.song(it) }

    // Keep the screen on while Mic mode is live, since the mic stops when the app leaves the screen.
    val micLive by com.zul3.dengar.sound.Voice.running.collectAsStateWithLifecycle()
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(micLive) {
        view.keepScreenOn = micLive
        onDispose { view.keepScreenOn = false }
    }

    when (screen) {
        Screen.Home -> HomeScreen(lib, player, current, sharedLink,
            onOpenPlaylist = { open(Screen.PlaylistView(it)) },
            onOpenPlayer = { open(Screen.NowPlaying) },
            onOpenLog = { check -> open(Screen.Updates(check)) },
            onOpenSearch = { open(Screen.Search) },
            onOpenSound = { open(Screen.Sound) },
            onOpenMic = { open(Screen.Mic) })
        Screen.Mic -> MicScreen(
            player = player,
            onBack = ::back,
            bottomBar = { if (current != null) MiniPlayer(current, player) { open(Screen.NowPlaying) } },
        )
        Screen.Sound -> SoundScreen(
            onBack = ::back,
            bottomBar = { if (current != null) MiniPlayer(current, player) { open(Screen.NowPlaying) } },
        )
        is Screen.Updates -> UpdateLogScreen(checkNow = screen.check, onBack = ::back)
        Screen.Search -> SearchScreen(lib, player, current, onBack = ::back)
        is Screen.PlaylistView -> {
            val pl = lib.playlists.firstOrNull { it.id == screen.id }
            if (pl == null) {
                LaunchedEffect(Unit) { back() }
            } else {
                PlaylistScreen(pl, lib, player, current, onBack = ::back, onOpenPlayer = { open(Screen.NowPlaying) })
            }
        }
        Screen.NowPlaying -> {
            if (current == null) LaunchedEffect(Unit) { back() }
            else NowPlayingScreen(current, player, onBack = ::back, onOpenSound = { open(Screen.Sound) })
        }
    }
}

// ---------- Home ----------

@Composable
private fun HomeScreen(
    lib: LibraryState,
    player: PlayerConnection,
    current: Song?,
    sharedLink: MutableState<String?>,
    onOpenPlaylist: (String) -> Unit,
    onOpenPlayer: () -> Unit,
    onOpenLog: (Boolean) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSound: () -> Unit,
    onOpenMic: () -> Unit,
) {
    val ctx = LocalContext.current
    // Swipe left and right between Songs and Playlists, or tap a tab.
    val pager = androidx.compose.foundation.pager.rememberPagerState(pageCount = { 4 })
    val tab = pager.currentPage
    val tabScope = rememberCoroutineScope()
    var selected by remember { mutableStateOf(setOf<String>()) }
    var confirm by remember { mutableStateOf(false) }
    val songs = remember(lib.songs, lib.playlists) { lib.songsTabSongs().sortedByDescending { it.addedAt } }
    val hiddenCount = lib.songs.size - songs.size

    LaunchedEffect(tab) { selected = emptySet() }
    BackHandler(enabled = selected.isNotEmpty()) { selected = emptySet() }

    Scaffold(
        topBar = {
            if (selected.isNotEmpty()) {
                SelectionBar(
                    count = selected.size,
                    onKaraoke = if (tab == 0) ({ Separator.request(ctx, selected); selected = emptySet() }) else null,
                    onClose = { selected = emptySet() },
                    onSelectAll = {
                        selected = if (tab == 0) songs.map { it.id }.toSet() else lib.playlists.map { it.id }.toSet()
                    },
                    onDelete = { confirm = true },
                )
            } else {
                BrandBar(lib, onOpenLog, onOpenSearch, onOpenSound, onOpenMic)
            }
        },
        bottomBar = { if (current != null) MiniPlayer(current, player, onOpenPlayer) },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            // A link shared from the YouTube app downloads straight away, and the Download tab opens.
            LaunchedEffect(sharedLink.value) {
                sharedLink.value?.let {
                    Downloads.start(ctx, it, Settings.highQuality.value)
                    sharedLink.value = null
                    pager.animateScrollToPage(3)
                }
            }
            TabRow(selectedTabIndex = tab, containerColor = MaterialTheme.colorScheme.background) {
                Tab(tab == 0, onClick = { tabScope.launch { pager.animateScrollToPage(0) } },
                    icon = { Icon(Icons.Default.MusicNote, "Songs, ${songs.size}") })
                Tab(tab == 1, onClick = { tabScope.launch { pager.animateScrollToPage(1) } },
                    icon = { Icon(Icons.AutoMirrored.Filled.QueueMusic, "Playlists, ${lib.playlists.size}") })
                // Suggestion tab: greyed out and not tappable while offline.
                val online by com.zul3.dengar.data.Net.online.collectAsStateWithLifecycle()
                Tab(
                    tab == 2,
                    onClick = { tabScope.launch { pager.animateScrollToPage(2) } },
                    enabled = online,
                    icon = { Icon(Icons.Default.AutoAwesome, "Suggestion") },
                )
                Tab(tab == 3, onClick = { tabScope.launch { pager.animateScrollToPage(3) } },
                    icon = { Icon(Icons.Default.Download, "Download") })
            }
            androidx.compose.foundation.pager.HorizontalPager(
                state = pager,
                modifier = Modifier.weight(1f),
                userScrollEnabled = selected.isEmpty(),
                key = { it },
            ) { page ->
                if (page == 3) {
                    Column(Modifier.fillMaxSize()) { LinkInput() }
                } else if (page == 2) {
                    SuggestionsPage(player)
                } else Column(Modifier.fillMaxSize()) {
                    if (page == 0) {
                        if (hiddenCount > 0) {
                            Text(
                                "$hiddenCount songs hidden. Choose which playlists show here in the Playlists tab.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            )
                        }
                        if (songs.isNotEmpty()) PlayModeRow(player)
                        if (songs.isEmpty() && lib.songs.isNotEmpty()) {
                            EmptyHint("No playlists shown", "Switch on Songs tab for a playlist in the Playlists tab.")
                        } else if (songs.isEmpty()) {
                            EmptyHint("No songs yet", "Paste a YouTube link above, or share a video to Dengar from the YouTube app.")
                        } else {
                            LazyColumn(Modifier.weight(1f)) {
                                items(songs, key = { it.id }) { song ->
                                    SongRow(
                                        song = song,
                                        selecting = selected.isNotEmpty(),
                                        selected = song.id in selected,
                                        playing = song.id == current?.id,
                                        onClick = {
                                            if (selected.isNotEmpty()) selected = selected.toggle(song.id)
                                            else player.play(songs, songs.indexOf(song))
                                        },
                                        onLongClick = { selected = selected.toggle(song.id) },
                                        onDeleteKaraoke = { deleteKaraoke(player, song.id, current?.id) },
                                    )
                                }
                            }
                        }
                    } else {
                        if (lib.playlists.isEmpty()) {
                            EmptyHint("No playlists yet", "Paste a YouTube playlist link and every song in it downloads.")
                        } else {
                            Text(
                                "The switch on each playlist picks whether its songs show in the Songs tab.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            )
                            LazyColumn(Modifier.weight(1f)) {
                                items(lib.playlists, key = { it.id }) { pl ->
                                    PlaylistRow(
                                        pl = pl,
                                        lib = lib,
                                        selecting = selected.isNotEmpty(),
                                        selected = pl.id in selected,
                                        onClick = {
                                            if (selected.isNotEmpty()) selected = selected.toggle(pl.id) else onOpenPlaylist(pl.id)
                                        },
                                        onLongClick = { selected = selected.toggle(pl.id) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirm) {
        if (tab == 0) {
            ConfirmDelete(
                title = "Delete ${selected.size} song${if (selected.size == 1) "" else "s"}?",
                body = "They will be removed from your phone and from every playlist.",
                onDismiss = { confirm = false },
                onConfirm = {
                    player.forget(selected)
                    Library.deleteSongs(selected)
                    selected = emptySet(); confirm = false
                },
            )
        } else {
            DeletePlaylistsDialog(
                count = selected.size,
                onDismiss = { confirm = false },
                onConfirm = { alsoSongs ->
                    if (alsoSongs) {
                        val ids = lib.playlists.filter { it.id in selected }.flatMap { it.songIds }.toSet()
                        player.forget(ids)
                    }
                    Library.deletePlaylists(selected, alsoSongs)
                    selected = emptySet(); confirm = false
                },
            )
        }
    }
}

private fun Set<String>.toggle(id: String) = if (id in this) this - id else this + id

@Composable
private fun BrandBar(lib: LibraryState, onOpenLog: (Boolean) -> Unit, onOpenSearch: () -> Unit, onOpenSound: () -> Unit, onOpenMic: () -> Unit) {
    TopAppBar(
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Logo(40.dp)
                Column(Modifier.padding(start = 12.dp)) {
                    Text("Dengar", style = MaterialTheme.typography.titleLarge)
                    val shrinking by com.zul3.dengar.shrink.Shrink.progress.collectAsStateWithLifecycle()
                    Text(
                        "${lib.songs.size} songs · ${formatSize(lib.totalBytes)} on this phone" +
                            (shrinking?.let { " · making smaller ${it.done}/${it.total}" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        actions = {
            var menu by remember { mutableStateOf(false) }
            var server by remember { mutableStateOf(false) }
            var restore by remember { mutableStateOf(false) }
            // Download progress shows here on every tab.
            DownloadStatusButton()
            IconButton(onClick = onOpenSearch) { Icon(Icons.Default.Search, "Search music") }
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Settings") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text("Karaoke server") },
                    onClick = { menu = false; server = true },
                )
                DropdownMenuItem(
                    text = { Text("Restore saved playlists") },
                    onClick = { menu = false; restore = true },
                )
                DropdownMenuItem(
                    text = { Text("Sound settings") },
                    onClick = { menu = false; onOpenSound() },
                )
                DropdownMenuItem(
                    text = { Text("Mic mode") },
                    onClick = { menu = false; onOpenMic() },
                )
                val skipSilence by Settings.skipSilence.collectAsStateWithLifecycle()
                DropdownMenuItem(
                    text = { Text("Skip silence") },
                    leadingIcon = { Checkbox(checked = skipSilence, onCheckedChange = null) },
                    onClick = { Settings.setSkipSilence(!skipSilence) },
                )
                DropdownMenuItem(
                    text = { Text("Check for update") },
                    onClick = { menu = false; onOpenLog(true) },
                )
                DropdownMenuItem(
                    text = { Text("Update log") },
                    onClick = { menu = false; onOpenLog(false) },
                )
                DropdownMenuItem(
                    text = { Text("Tip: tap ⋮ on a song to make or delete its karaoke version. Long-press to select several.") },
                    onClick = { menu = false },
                )
            }
            if (server) KaraokeServerDialog(onDismiss = { server = false })
            if (restore) RestoreDialog(onDismiss = { restore = false })
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
    )
}

/** Where karaoke versions are made: the user's own free Hugging Face Space. */
@Composable
private fun KaraokeServerDialog(onDismiss: () -> Unit) {
    var space by remember { mutableStateOf(Settings.hfSpace.value) }
    var token by remember { mutableStateOf(Settings.hfToken.value) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Karaoke server") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Karaoke versions are made online by Demucs on your own free Hugging Face Space. " +
                        "Nothing extra is downloaded to your phone. It can take a few minutes per song.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "1. Make a free account at huggingface.co.\n" +
                        "2. Create a new Space. Pick Gradio and ZeroGPU hardware.\n" +
                        "3. Upload app.py, requirements.txt and packages.txt from the karaoke-space folder of the Dengar repo.\n" +
                        "4. Make a Read token at huggingface.co/settings/tokens.\n" +
                        "5. Fill in both boxes below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                OutlinedTextField(
                    value = space, onValueChange = { space = it }, singleLine = true,
                    label = { Text("Space name") }, placeholder = { Text("yourname/dengar-karaoke") },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = token, onValueChange = { token = it }, singleLine = true,
                    label = { Text("Access token") }, placeholder = { Text("hf_…") },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { Settings.saveKaraokeServer(space, token); onDismiss() }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun Logo(size: Dp) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.28f)),
        contentAlignment = Alignment.Center,
    ) {
        Image(painterResource(R.drawable.ic_launcher_background), null, Modifier.requiredSize(size * 1.5f))
        Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.requiredSize(size * 1.5f))
    }
}

@Composable
private fun SelectionBar(
    count: Int,
    onClose: () -> Unit,
    onSelectAll: () -> Unit,
    onDelete: () -> Unit,
    onKaraoke: (() -> Unit)? = null,
) {
    TopAppBar(
        navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Default.Close, "Cancel") } },
        title = { Text("$count selected") },
        actions = {
            if (onKaraoke != null) IconButton(onClick = onKaraoke) { Icon(Icons.Default.Mic, "Make karaoke versions") }
            IconButton(onClick = onSelectAll) { Icon(Icons.Default.SelectAll, "Select all") }
            IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, "Delete", tint = MaterialTheme.colorScheme.error) }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    )
}

@Composable
private fun LinkInput() {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var text by remember { mutableStateOf("") }
    var highQuality by remember { mutableStateOf(Settings.highQuality.value) }
    LaunchedEffect(highQuality) { Settings.highQuality.value = highQuality }

    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    label = { Text("YouTube video or playlist link") },
                    trailingIcon = {
                        IconButton(onClick = { clipboard.getText()?.text?.let { text = it.trim() } }) {
                            Icon(Icons.Default.ContentPaste, "Paste")
                        }
                    },
                )
            }
            Row(
                Modifier.fillMaxWidth().clickable { highQuality = !highQuality },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = highQuality, onCheckedChange = { highQuality = it })
                Column {
                    Text("High quality", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        if (highQuality) "Best audio and karaoke, about 4 to 5 MB a song" else "Small files, about 1.5 to 2 MB a song",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Button(
                onClick = { Downloads.start(ctx, text, highQuality); text = "" },
                enabled = text.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Default.Download, null)
                Spacer(Modifier.width(8.dp))
                Text("Download")
            }
        }
    }
}

/**
 * A small icon beside the link box: it spins while songs download, and shows a check or a
 * warning when they're done. Tapping it opens the download list as a pop-up.
 */
@Composable
private fun DownloadStatusButton() {
    val items by Downloads.items.collectAsStateWithLifecycle()
    val message by Downloads.message.collectAsStateWithLifecycle()
    val pending by Downloads.pending.collectAsStateWithLifecycle()
    val queue by Downloads.queue.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    if (items.isEmpty() && message == null && pending == 0) return
    val failed = items.count { it.status == DlStatus.Failed }
    val left = items.count { it.status == DlStatus.Queued || it.status == DlStatus.Working }
    val busy = left > 0 || pending > 0 || queue.isNotEmpty()
    Box(
        Modifier.padding(start = 8.dp).size(48.dp).clip(CircleShape)
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .clickable { open = true },
        contentAlignment = Alignment.Center,
    ) {
        when {
            busy -> {
                CircularProgressIndicator(
                    Modifier.size(40.dp), strokeWidth = 3.dp, color = MaterialTheme.colorScheme.secondary,
                )
                Text(
                    if (left > 0) "$left" else "",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            failed > 0 -> Icon(Icons.Default.ErrorOutline, "Downloads, $failed failed", tint = MaterialTheme.colorScheme.error)
            else -> Icon(Icons.Default.CheckCircle, "Downloads done", tint = MaterialTheme.colorScheme.onSecondaryContainer)
        }
    }
    if (open) {
        Dialog(onDismissRequest = { open = false }) {
            DownloadPanel(onClose = { open = false })
        }
    }
}

@Composable
private fun DownloadPanel(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val items by Downloads.items.collectAsStateWithLifecycle()
    val message by Downloads.message.collectAsStateWithLifecycle()
    val queue by Downloads.queue.collectAsStateWithLifecycle()
    var detail by remember { mutableStateOf<DlItem?>(null) }
    LaunchedEffect(items.isEmpty() && message == null) { if (items.isEmpty() && message == null) onClose() }
    val saved = items.count { it.status == DlStatus.Done || it.status == DlStatus.Skipped }
    val failed = items.count { it.status == DlStatus.Failed }
    val left = items.count { it.status == DlStatus.Queued || it.status == DlStatus.Working }
    // Failed songs first, so they are easy to see.
    val shown = remember(items) { items.sortedBy { if (it.status == DlStatus.Failed) 0 else 1 } }

    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when {
                        items.isEmpty() -> "Downloads"
                        left > 0 -> "Saved $saved of ${items.size}, $left left"
                        else -> "Saved $saved of ${items.size}"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                if (left == 0) TextButton(onClick = { Downloads.clearFinished() }) { Text("Clear") }
                IconButton(onClick = onClose) { Icon(Icons.Default.Close, "Close") }
            }
            message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            val waiting = queue.size - 1
            if (waiting > 0) {
                Text(
                    if (waiting == 1) "1 more link waiting. It starts when this one finishes."
                    else "$waiting more links waiting. Each starts when the one before finishes.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            if (failed > 0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "$failed failed. Tap one to see why.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f),
                    )
                    if (left == 0) TextButton(onClick = { Downloads.retryFailed(ctx) }) { Text("Retry failed") }
                }
            }
            if (items.isNotEmpty()) {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(shown, key = { it.key }) { item ->
                        DownloadRow(item, onClick = { if (item.status == DlStatus.Failed) detail = item })
                    }
                }
            }
        }
    }
    detail?.let { d ->
        AlertDialog(
            onDismissRequest = { detail = null },
            title = { Text(d.title) },
            text = { Text(d.error ?: d.note ?: "") },
            confirmButton = { TextButton(onClick = { detail = null }) { Text("OK") } },
        )
    }
}

@Composable
private fun DownloadRow(item: DlItem, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            when (item.status) {
                DlStatus.Done, DlStatus.Skipped -> Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                DlStatus.Failed -> Icon(Icons.Default.ErrorOutline, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                else -> Icon(Icons.Default.Download, null, modifier = Modifier.size(18.dp))
            }
            Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp).weight(1f))
            item.note?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 8.dp).width(140.dp))
            }
        }
        if (item.status == DlStatus.Working) {
            LinearProgressIndicator(progress = { item.progress }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
        }
    }
}

@Composable
private fun EmptyHint(title: String, body: String) {
    Column(
        Modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Default.MusicNote, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.outline)
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp))
    }
}

// ---------- Rows ----------

@Composable
fun Cover(song: Song?, size: Dp) {
    val file = song?.let { Library.thumbOf(it) }
    Box(
        Modifier.size(size).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        if (file != null) {
            AsyncImage(model = file, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(Icons.Default.MusicNote, null, tint = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun SongRow(
    song: Song,
    selecting: Boolean,
    selected: Boolean,
    playing: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDeleteKaraoke: () -> Unit,
) {
    val ctx = LocalContext.current
    val jobs by Separator.jobs.collectAsStateWithLifecycle()
    val making = jobs[song.id]
    var menu by remember { mutableStateOf(false) }
    var askDelete by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.background)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selecting) Checkbox(checked = selected, onCheckedChange = { onClick() })
        Cover(song, 56.dp)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                song.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium,
                color = if (playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                "${song.artist} · ${formatTime(song.durationSec * 1000)} · ${formatSize(song.sizeBytes)}",
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (song.instrumentalFile != null) {
            Icon(Icons.Default.Mic, "Has karaoke version", tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(20.dp))
        } else if (making != null) {
            Text("Karaoke ${(making * 100).toInt()}%", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.secondary)
        }
        if (!selecting) {
            val libState by Library.state.collectAsStateWithLifecycle()
            val fav = libState.isFavourite(song.id)
            IconButton(onClick = { Library.toggleFavourite(song.id) }) {
                Icon(
                    if (fav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    if (fav) "Remove from Favourites" else "Add to Favourites",
                    tint = if (fav) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Song options") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    when {
                        song.instrumentalFile != null -> DropdownMenuItem(
                            text = { Text("Delete karaoke version") },
                            leadingIcon = { Icon(Icons.Default.Delete, null) },
                            onClick = { menu = false; askDelete = true },
                        )
                        making != null -> DropdownMenuItem(
                            text = { Text("Making karaoke version…") },
                            leadingIcon = { Icon(Icons.Default.Mic, null) },
                            onClick = { menu = false },
                        )
                        else -> DropdownMenuItem(
                            text = { Text("Make karaoke version") },
                            leadingIcon = { Icon(Icons.Default.Mic, null) },
                            onClick = { menu = false; Separator.request(ctx, listOf(song.id)) },
                        )
                    }
                }
            }
        }
    }
    if (askDelete) {
        AlertDialog(
            onDismissRequest = { askDelete = false },
            title = { Text("Delete karaoke version?") },
            text = { Text("The song stays. You can make the karaoke version again later.") },
            confirmButton = { TextButton(onClick = { askDelete = false; onDeleteKaraoke() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { askDelete = false }) { Text("Cancel") } },
        )
    }
}

private fun deleteKaraoke(player: PlayerConnection, songId: String, currentId: String?) {
    Library.removeInstrumental(songId)
    // If that song is playing as karaoke, switch it to the live vocal cut.
    if (songId == currentId && Karaoke.enabled) player.setKaraoke(true)
}

@Composable
private fun PlaylistRow(
    pl: Playlist,
    lib: LibraryState,
    selecting: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val first = pl.songIds.firstNotNullOfOrNull { lib.song(it) }
    val count = pl.songIds.count { lib.song(it) != null }
    Row(
        Modifier.fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.background)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selecting) Checkbox(checked = selected, onCheckedChange = { onClick() })
        Cover(first, 64.dp)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(pl.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                if (pl.saved) "$count songs · kept after uninstall" else "$count songs",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!selecting) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                androidx.compose.material3.Switch(
                    checked = pl.inSongs,
                    onCheckedChange = { Library.setInSongs(pl.id, it) },
                )
                Text(
                    "Songs tab",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// ---------- Playlist ----------

@Composable
private fun PlaylistScreen(
    pl: Playlist,
    lib: LibraryState,
    player: PlayerConnection,
    current: Song?,
    onBack: () -> Unit,
    onOpenPlayer: () -> Unit,
) {
    val songs = pl.songIds.mapNotNull { lib.song(it) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var confirm by remember { mutableStateOf(false) }
    var askKeep by remember { mutableStateOf(false) }
    BackHandler(enabled = selected.isNotEmpty()) { selected = emptySet() }

    Scaffold(
        topBar = {
            if (selected.isNotEmpty()) {
                SelectionBar(selected.size, { selected = emptySet() }, { selected = songs.map { it.id }.toSet() }, { confirm = true })
            } else {
                TopAppBar(
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                    title = { Text(pl.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    actions = {
                        var menu by remember { mutableStateOf(false) }
                        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Playlist options") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text("Keep after uninstall") },
                                leadingIcon = { Checkbox(checked = pl.saved, onCheckedChange = null) },
                                onClick = {
                                    menu = false
                                    if (pl.saved) Library.setSaved(pl.id, false) else askKeep = true
                                },
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                )
            }
        },
        bottomBar = { if (current != null) MiniPlayer(current, player, onOpenPlayer) },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Button(
                onClick = { if (songs.isNotEmpty()) player.play(songs, if (player.shuffle) com.zul3.dengar.player.BalancedShuffle.pickStart(songs.map { it.id }) else 0) },
                enabled = songs.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Icon(if (player.shuffle) Icons.Default.Shuffle else Icons.Default.PlayArrow, null)
                Spacer(Modifier.width(8.dp))
                Text(if (player.shuffle) "Shuffle all ${songs.size}" else "Play all ${songs.size}")
            }
            PlayModeRow(player)
            LazyColumn(Modifier.weight(1f)) {
                items(songs, key = { it.id }) { song ->
                    SongRow(
                        song = song,
                        selecting = selected.isNotEmpty(),
                        selected = song.id in selected,
                        playing = song.id == current?.id,
                        onClick = {
                            if (selected.isNotEmpty()) selected = selected.toggle(song.id)
                            else player.play(songs, songs.indexOf(song))
                        },
                        onLongClick = { selected = selected.toggle(song.id) },
                        onDeleteKaraoke = { deleteKaraoke(player, song.id, current?.id) },
                    )
                }
            }
        }
    }

    if (askKeep) KeepDialog(pl, onDismiss = { askKeep = false })

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("${selected.size} song${if (selected.size == 1) "" else "s"} selected") },
            text = { Text("Remove them from this playlist only, or delete them from your phone?") },
            confirmButton = {
                TextButton(onClick = {
                    player.forget(selected)
                    Library.deleteSongs(selected)
                    selected = emptySet(); confirm = false
                }) { Text("Delete from phone", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = {
                    Library.removeFromPlaylist(pl.id, selected)
                    selected = emptySet(); confirm = false
                }) { Text("Remove from playlist") }
            },
        )
    }
}

// ---------- Dialogs ----------

/** Turns on "Keep after uninstall" for a playlist, asking for a folder the first time. */
@Composable
private fun KeepDialog(pl: Playlist, onDismiss: () -> Unit) {
    val folderName = remember { Backup.folderName() }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            Backup.setFolder(uri)
            Library.setSaved(pl.id, true)
        }
        onDismiss()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Keep \"${pl.name}\" after uninstall?") },
        text = {
            Text(
                if (folderName != null) {
                    "Its songs are copied to your \"$folderName\" folder, and new songs in it are copied too. " +
                        "If you reinstall Dengar, tap ⋮ > Restore saved playlists and pick that folder."
                } else {
                    "Pick a folder outside the app, like Music. Make a new folder called Dengar there if you like. " +
                        "Its songs are copied there, and new songs in it are copied too. " +
                        "If you reinstall Dengar, tap ⋮ > Restore saved playlists and pick the same folder."
                }
            )
        },
        confirmButton = {
            TextButton(onClick = {
                if (folderName != null) { Library.setSaved(pl.id, true); onDismiss() } else pick.launch(null)
            }) { Text(if (folderName != null) "Keep it" else "Pick folder") }
        },
        dismissButton = {
            Row {
                if (folderName != null) TextButton(onClick = { pick.launch(null) }) { Text("Other folder") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

/** Reads saved playlists back from the folder they were kept in. */
@Composable
private fun RestoreDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) { onDismiss(); return@rememberLauncherForActivityResult }
        working = true
        scope.launch {
            val msg = runCatching { Backup.restore(uri) }.getOrElse { "Couldn't restore: ${it.message ?: it.javaClass.simpleName}" }
            Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
            working = false
            onDismiss()
        }
    }
    AlertDialog(
        onDismissRequest = { if (!working) onDismiss() },
        title = { Text("Restore saved playlists") },
        text = {
            if (working) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    Text("Copying songs back…", Modifier.padding(start = 12.dp))
                }
            } else {
                Text("Pick the folder where you kept playlists, like Music/Dengar. Its playlists and songs come back into Dengar.")
            }
        },
        confirmButton = {
            if (!working) TextButton(onClick = { pick.launch(null) }) { Text("Pick folder") }
        },
        dismissButton = { if (!working) TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ConfirmDelete(title: String, body: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun DeletePlaylistsDialog(count: Int, onDismiss: () -> Unit, onConfirm: (Boolean) -> Unit) {
    var alsoSongs by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete $count playlist${if (count == 1) "" else "s"}?") },
        text = {
            Row(Modifier.clickable { alsoSongs = !alsoSongs }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = alsoSongs, onCheckedChange = { alsoSongs = it })
                Text("Also delete their songs from my phone (songs used by other playlists are kept)")
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(alsoSongs) }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ---------- Mini player ----------

/** Shuffle, loop song and loop playlist, shared by the song lists and Now Playing. */
@Composable
fun PlayModeRow(player: PlayerConnection, modifier: Modifier = Modifier, inNowPlaying: Boolean = false) {
    val loopSong = player.repeatMode == Player.REPEAT_MODE_ONE
    val loopList = player.repeatMode == Player.REPEAT_MODE_ALL
    val colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer)
    Row(
        modifier.fillMaxWidth().padding(horizontal = if (inNowPlaying) 0.dp else 16.dp, vertical = 4.dp),
        horizontalArrangement = if (inNowPlaying) Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally) else Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilterChip(
            selected = player.shuffle,
            onClick = { player.toggleShuffle() },
            label = { Text("Shuffle") },
            leadingIcon = { Icon(Icons.Default.Shuffle, null, Modifier.size(18.dp)) },
            colors = colors,
        )
        FilterChip(
            selected = loopSong,
            onClick = { player.setLoop(Player.REPEAT_MODE_ONE) },
            label = { Text("Loop song") },
            leadingIcon = { Icon(Icons.Default.RepeatOne, null, Modifier.size(18.dp)) },
            colors = colors,
        )
        FilterChip(
            selected = loopList,
            onClick = { player.setLoop(Player.REPEAT_MODE_ALL) },
            label = { Text("Loop all") },
            leadingIcon = { Icon(Icons.Default.Repeat, null, Modifier.size(18.dp)) },
            colors = colors,
        )
    }
}

@Composable
private fun MiniPlayer(song: Song, player: PlayerConnection, onOpen: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, tonalElevation = 3.dp) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onOpen)
                .padding(PaddingValues(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp))
                .navigationBarsPadding(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Cover(song, 48.dp)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                Text(song.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = { player.toggle() }) {
                Icon(if (player.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    if (player.isPlaying) "Pause" else "Play", Modifier.size(32.dp))
            }
            IconButton(onClick = { player.next() }, enabled = player.hasNext) {
                Icon(Icons.Default.SkipNext, "Next")
            }
        }
    }
}

// ---------- Formatting ----------

fun formatTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

fun formatSize(bytes: Long): String =
    if (bytes >= 1_073_741_824) "%.1f GB".format(bytes / 1_073_741_824.0)
    else "%.1f MB".format(bytes / 1_048_576.0)

