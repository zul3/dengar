@file:OptIn(ExperimentalFoundationApi::class)

package com.zul3.dengar.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zul3.dengar.data.Settings
import com.zul3.dengar.data.Song
import com.zul3.dengar.karaoke.Separator
import com.zul3.dengar.lyrics.LyricLine
import com.zul3.dengar.lyrics.Lyrics
import com.zul3.dengar.lyrics.LyricsRepo
import com.zul3.dengar.player.Karaoke
import com.zul3.dengar.player.PlayerConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs

@Composable
fun NowPlayingScreen(song: Song, player: PlayerConnection, onBack: () -> Unit, onOpenSound: () -> Unit = {}) {
    var position by remember { mutableLongStateOf(0L) }
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    var follow by rememberSaveable { mutableStateOf(true) }
    val karaoke by Karaoke.on.collectAsStateWithLifecycle()

    LaunchedEffect(player.controller) {
        while (true) {
            position = player.position()
            delay(120)
        }
    }

    val duration = player.durationMs.takeIf { it > 0 } ?: (song.durationSec * 1000)

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.Default.KeyboardArrowDown, "Close", Modifier.size(32.dp)) }
                Text("Now playing", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                var askDelete by remember { mutableStateOf(false) }
                IconButton(onClick = { askDelete = true }) {
                    Icon(Icons.Default.Delete, "Delete song", tint = MaterialTheme.colorScheme.error)
                }
                if (askDelete) {
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { askDelete = false },
                        title = { Text("Delete \"${song.title}\"?") },
                        text = { Text("It will be removed from your phone and from every playlist.") },
                        confirmButton = {
                            TextButton(onClick = {
                                askDelete = false
                                player.forget(setOf(song.id))
                                com.zul3.dengar.data.Library.deleteSongs(setOf(song.id))
                                onBack()
                            }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                        },
                        dismissButton = { TextButton(onClick = { askDelete = false }) { Text("Cancel") } },
                    )
                }
                IconButton(onClick = onOpenSound) { Icon(Icons.Default.Tune, "Sound settings") }
                Logo(28.dp)
            }
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(song, 72.dp)
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(song.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(song.artist, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val libState by com.zul3.dengar.data.Library.state.collectAsStateWithLifecycle()
                val fav = libState.isFavourite(song.id)
                IconButton(onClick = { com.zul3.dengar.data.Library.toggleFavourite(song.id) }) {
                    Icon(
                        if (fav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        if (fav) "Remove from Favourites" else "Add to Favourites",
                        tint = if (fav) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }

            Slider(
                value = if (dragging) dragValue else if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f,
                onValueChange = { dragging = true; dragValue = it },
                onValueChangeFinished = {
                    player.seekTo((dragValue * duration).toLong())
                    dragging = false
                },
                modifier = Modifier.padding(top = 12.dp),
            )
            Row {
                Text(formatTime(if (dragging) (dragValue * duration).toLong() else position), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.weight(1f))
                Text(formatTime(duration), style = MaterialTheme.typography.bodySmall)
            }

            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { player.previous() }, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Default.SkipPrevious, "Previous", Modifier.size(36.dp))
                }
                Spacer(Modifier.width(16.dp))
                FilledIconButton(
                    onClick = { player.toggle() },
                    modifier = Modifier.size(72.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.secondary),
                ) {
                    Icon(if (player.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        if (player.isPlaying) "Pause" else "Play", Modifier.size(40.dp))
                }
                Spacer(Modifier.width(16.dp))
                IconButton(onClick = { player.next() }, enabled = player.hasNext, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Default.SkipNext, "Next", Modifier.size(36.dp))
                }
            }
            PlayModeRow(player, Modifier.padding(bottom = 4.dp), inNowPlaying = true)

            Row(verticalAlignment = Alignment.CenterVertically) {
                FilterChip(
                    selected = karaoke,
                    onClick = { player.setKaraoke(!karaoke) },
                    label = { Text(if (karaoke) "Karaoke on" else "Karaoke") },
                    leadingIcon = { Icon(Icons.Default.Mic, null, Modifier.size(18.dp)) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    ),
                )
                Spacer(Modifier.weight(1f))
                Text("Follow music", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.width(8.dp))
                Switch(checked = follow, onCheckedChange = { follow = it })
            }
            KaraokeStatus(song, karaoke, player)

            Box(Modifier.weight(1f).fillMaxWidth().padding(top = 8.dp)) {
                LyricsPanel(song, position, follow, onSeek = { player.seekTo(it) })
            }
        }
    }
}

@Composable
private fun KaraokeStatus(song: Song, karaoke: Boolean, player: PlayerConnection) {
    val ctx = LocalContext.current
    val jobs by Separator.jobs.collectAsStateWithLifecycle()
    val stages by Separator.stage.collectAsStateWithLifecycle()
    val errors by Separator.errors.collectAsStateWithLifecycle()
    val job = jobs[song.id]

    // When the karaoke version arrives while karaoke is on, switch to it.
    LaunchedEffect(song.instrumentalFile) {
        if (song.instrumentalFile != null && Karaoke.enabled) player.setKaraoke(true)
    }

    val small = MaterialTheme.typography.bodySmall
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth()) {
        when {
            song.instrumentalFile != null -> Text(
                if (karaoke) "Playing the minus-one version" else "Karaoke version ready. Turn on Karaoke to use it.",
                style = small, color = muted,
            )
            job != null -> {
                Text(if (job < 0f) "Waiting to make the karaoke version…" else stages[song.id] ?: "Making karaoke version…",
                    style = small, color = muted)
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
            }
            else -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (karaoke) "Quick vocal cut for now. Some voice may remain." else "Remove the singer online with Demucs.",
                    style = small, color = muted, modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { Separator.request(ctx, listOf(song.id)) }) { Text("Make karaoke") }
            }
        }
        errors[song.id]?.let {
            Text("Couldn't make the karaoke version. $it", style = small, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun LyricsPanel(song: Song, positionMs: Long, follow: Boolean, onSeek: (Long) -> Unit) {
    var lyrics by remember(song.id) { mutableStateOf<Lyrics?>(null) }
    var attempt by remember(song.id) { mutableIntStateOf(0) }

    LaunchedEffect(song.id, attempt) {
        lyrics = null
        lyrics = withContext(Dispatchers.IO) {
            runCatching { LyricsRepo.load(song, refresh = attempt > 0) }.getOrDefault(Lyrics.NotFound)
        }
    }

    when (val l = lyrics) {
        null -> Centered("Looking for lyrics…")
        Lyrics.NotFound -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {
            Text("No lyrics found for this song", style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = { attempt++ }) { Text("Search again") }
        }
        Lyrics.Instrumental -> Centered("Instrumental, no lyrics")
        is Lyrics.Plain -> Column(Modifier.fillMaxSize()) {
            Text("Only plain lyrics found, so they don't follow the music.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                l.text,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Normal),
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
            )
        }
        is Lyrics.Synced -> SyncedLyrics(song, l, positionMs, follow, onSeek)
    }
}

@Composable
private fun SyncedLyrics(song: Song, lyrics: Lyrics.Synced, positionMs: Long, follow: Boolean, onSeek: (Long) -> Unit) {
    val lines = lyrics.lines
    val state = rememberLazyListState()
    val offsets by Settings.lyricsOffsets.collectAsStateWithLifecycle()
    // Positive offset shows each line later. Set with the buttons or by long-pressing a line.
    val offset = offsets[song.id] ?: 0L
    // Slight lead so the highlight lands as the line is sung.
    val current = lines.indexOfLast { it.timeMs + offset <= positionMs + 250 }
    val lengthGap = if (lyrics.lyricsDurationSec > 0 && song.durationSec > 0) song.durationSec - lyrics.lyricsDurationSec else 0.0

    Column(Modifier.fillMaxSize()) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(
            if (offset == 0L) "Timing" else "Timing %+.1fs".format(offset / 1000.0),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { Settings.setLyricsOffset(song.id, offset - 500) }) { Text("Earlier") }
        TextButton(onClick = { Settings.setLyricsOffset(song.id, offset + 500) }) { Text("Later") }
        if (offset != 0L) TextButton(onClick = { Settings.setLyricsOffset(song.id, 0) }) { Text("Reset") }
    }
    if (abs(lengthGap) > 3 && offset == 0L) {
        Text(
            "These lyrics were timed to a version %d seconds %s. Long-press the line being sung to line them up."
                .format(abs(lengthGap).toInt(), if (lengthGap > 0) "shorter" else "longer"),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else if (offset == 0L) {
        Text(
            "Out of time? Long-press the line being sung.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    LaunchedEffect(current, follow) {
        if (follow && current >= 0) {
            val viewport = state.layoutInfo.viewportSize.height
            state.animateScrollToItem(current, scrollOffset = -(viewport / 3))
        }
    }

    LazyColumn(state = state, modifier = Modifier.weight(1f).fillMaxWidth()) {
        itemsIndexed(lines) { i, line ->
            val isCurrent = i == current
            Text(
                text = line.text.ifBlank { "♪" },
                style = if (isCurrent) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Normal),
                color = when {
                    isCurrent -> MaterialTheme.colorScheme.primary
                    i < current -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    else -> MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.fillMaxWidth()
                    .combinedClickable(
                        onClick = { onSeek((line.timeMs + offset).coerceAtLeast(0)) },
                        // "This line is being sung now": shift every line to match.
                        onLongClick = { Settings.setLyricsOffset(song.id, positionMs - line.timeMs) },
                    )
                    .padding(vertical = 8.dp),
            )
        }
        item { Spacer(Modifier.size(200.dp)) }
    }
    }
}

@Composable
private fun Centered(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    }
}
