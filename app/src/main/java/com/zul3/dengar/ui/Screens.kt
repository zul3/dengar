@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.zul3.dengar.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.filled.Shuffle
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
    data object Updates : Screen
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

    when (screen) {
        Screen.Home -> HomeScreen(lib, player, current, sharedLink,
            onOpenPlaylist = { open(Screen.PlaylistView(it)) },
            onOpenPlayer = { open(Screen.NowPlaying) },
            onOpenLog = { open(Screen.Updates) })
        Screen.Updates -> UpdateLogScreen(onBack = ::back)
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
            else NowPlayingScreen(current, player, onBack = ::back)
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
    onOpenLog: () -> Unit,
) {
    val ctx = LocalContext.current
    var tab by remember { mutableStateOf(0) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var confirm by remember { mutableStateOf(false) }
    val songs = remember(lib.songs) { lib.songs.sortedByDescending { it.addedAt } }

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
                BrandBar(lib, onOpenLog)
            }
        },
        bottomBar = { if (current != null) MiniPlayer(current, player, onOpenPlayer) },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            LinkInput(sharedLink)
            DownloadPanel()
            TabRow(selectedTabIndex = tab, containerColor = MaterialTheme.colorScheme.background) {
                Tab(tab == 0, onClick = { tab = 0 }, text = { Text("Songs (${lib.songs.size})") })
                Tab(tab == 1, onClick = { tab = 1 }, text = { Text("Playlists (${lib.playlists.size})") })
            }
            if (tab == 0) {
                if (songs.isNotEmpty()) PlayModeRow(player)
                if (songs.isEmpty()) {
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
private fun BrandBar(lib: LibraryState, onOpenLog: () -> Unit) {
    TopAppBar(
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Logo(40.dp)
                Column(Modifier.padding(start = 12.dp)) {
                    Text("Dengar", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "${lib.songs.size} songs · ${formatSize(lib.totalBytes)} on this phone",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        actions = {
            var menu by remember { mutableStateOf(false) }
            var server by remember { mutableStateOf(false) }
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Settings") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text("Karaoke server") },
                    onClick = { menu = false; server = true },
                )
                DropdownMenuItem(
                    text = { Text("Update log") },
                    onClick = { menu = false; onOpenLog() },
                )
                DropdownMenuItem(
                    text = { Text("Tip: tap ⋮ on a song to make or delete its karaoke version. Long-press to select several.") },
                    onClick = { menu = false },
                )
            }
            if (server) KaraokeServerDialog(onDismiss = { server = false })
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
        Modifier.size(size).clip(RoundedCornerShape(size * 0.28f)).background(Brand.Teal),
        contentAlignment = Alignment.Center,
    ) {
        Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.size(size * 1.5f))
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
private fun LinkInput(sharedLink: MutableState<String?>) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var text by remember { mutableStateOf("") }
    var highQuality by remember { mutableStateOf(false) }

    LaunchedEffect(sharedLink.value) {
        sharedLink.value?.let {
            Downloads.start(ctx, it, highQuality)
            sharedLink.value = null
        }
    }

    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(12.dp)) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("YouTube video or playlist link") },
                trailingIcon = {
                    IconButton(onClick = { clipboard.getText()?.text?.let { text = it.trim() } }) {
                        Icon(Icons.Default.ContentPaste, "Paste")
                    }
                },
            )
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

@Composable
private fun DownloadPanel() {
    val ctx = LocalContext.current
    val items by Downloads.items.collectAsStateWithLifecycle()
    val message by Downloads.message.collectAsStateWithLifecycle()
    var detail by remember { mutableStateOf<DlItem?>(null) }
    if (items.isEmpty() && message == null) return
    val saved = items.count { it.status == DlStatus.Done || it.status == DlStatus.Skipped }
    val failed = items.count { it.status == DlStatus.Failed }
    val left = items.count { it.status == DlStatus.Queued || it.status == DlStatus.Working }
    // Failed songs first, so they are easy to see.
    val shown = remember(items) { items.sortedBy { if (it.status == DlStatus.Failed) 0 else 1 } }

    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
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
            }
            message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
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
                LazyColumn(Modifier.heightIn(max = 220.dp)) {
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
            Text("$count songs", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Filled.PlaylistPlay, null, tint = MaterialTheme.colorScheme.primary)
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
    BackHandler(enabled = selected.isNotEmpty()) { selected = emptySet() }

    Scaffold(
        topBar = {
            if (selected.isNotEmpty()) {
                SelectionBar(selected.size, { selected = emptySet() }, { selected = songs.map { it.id }.toSet() }, { confirm = true })
            } else {
                TopAppBar(
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                    title = { Text(pl.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                )
            }
        },
        bottomBar = { if (current != null) MiniPlayer(current, player, onOpenPlayer) },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Button(
                onClick = { if (songs.isNotEmpty()) player.play(songs, if (player.shuffle) songs.indices.random() else 0) },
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

