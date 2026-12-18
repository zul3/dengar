@file:OptIn(ExperimentalMaterial3Api::class)

package com.zul3.dengar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.zul3.dengar.data.LibraryState
import com.zul3.dengar.data.Settings
import com.zul3.dengar.data.Song
import com.zul3.dengar.download.DlStatus
import com.zul3.dengar.download.Downloads
import com.zul3.dengar.download.YouTube
import com.zul3.dengar.player.PlayerConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Search your own songs as you type, and YouTube Music (or YouTube videos) to download more. */
@Composable
fun SearchScreen(lib: LibraryState, player: PlayerConnection, current: Song?, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    val hq by Settings.highQuality.collectAsStateWithLifecycle()
    val downloads by Downloads.items.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var videos by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var hits by remember { mutableStateOf<List<YouTube.SearchHit>>(emptyList()) }
    var searched by remember { mutableStateOf("") }
    var started by remember { mutableStateOf(setOf<String>()) }

    LaunchedEffect(Unit) { focus.requestFocus() }
    // Once a tapped song shows up in the download list, that list says how it's going.
    LaunchedEffect(downloads) {
        started = started.filterTo(HashSet()) { id -> downloads.none { it.url.endsWith(id) } }
    }

    val q = query.trim()
    val mine = remember(lib.songs, q) {
        if (q.isBlank()) emptyList()
        else lib.songs.filter { it.title.contains(q, true) || it.artist.contains(q, true) }
            .sortedByDescending { it.addedAt }
    }

    fun runSearch() {
        if (q.isBlank()) return
        keyboard?.hide()
        loading = true; error = null; searched = q
        scope.launch {
            val result = runCatching { withContext(Dispatchers.IO) { YouTube.search(q, videos) } }
            loading = false
            result.onSuccess { hits = it }.onFailure {
                hits = emptyList()
                error = (it as? Exception)?.let(Downloads::friendly) ?: "Search failed"
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                title = {
                    TextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Search songs") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                        trailingIcon = {
                            if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, "Clear") }
                        },
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                        ),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    )
                },
                actions = { IconButton(onClick = { runSearch() }) { Icon(Icons.Default.Search, "Search YouTube") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize()) {
            if (mine.isNotEmpty()) {
                item { Header("On your phone (${mine.size})") }
                items(mine, key = { "mine-" + it.id }) { song ->
                    Row(
                        Modifier.fillMaxWidth().clickable { player.play(mine, mine.indexOf(song)) }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Cover(song, 48.dp)
                        TwoLines(
                            song.title, "${song.artist} · ${formatTime(song.durationSec * 1000)}",
                            highlight = song.id == current?.id, modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            item {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("On YouTube", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    FilterChip(selected = !videos, onClick = { videos = false; if (searched.isNotBlank()) runSearch() },
                        label = { Text("Songs") })
                    FilterChip(selected = videos, onClick = { videos = true; if (searched.isNotBlank()) runSearch() },
                        label = { Text("Videos") })
                }
            }
            when {
                loading -> item {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
                error != null -> item { Hint(error!!) }
                searched.isBlank() -> item { Hint("Type a song or artist, then tap search to find it on YouTube Music.") }
                hits.isEmpty() -> item { Hint("Nothing found for \"$searched\".") }
                else -> items(hits, key = { "yt-" + it.id }) { hit ->
                    val have = lib.song(hit.id) != null
                    val dl = downloads.lastOrNull { it.url == hit.url }
                    val queued = (hit.id in started && dl == null) ||
                        dl?.status == DlStatus.Queued || dl?.status == DlStatus.Working
                    Row(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (hit.thumb != null) {
                                AsyncImage(hit.thumb, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            } else {
                                Icon(Icons.Default.MusicNote, null, tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                        TwoLines(
                            hit.title,
                            listOf(hit.artist, if (hit.durationSec > 0) formatTime(hit.durationSec * 1000) else "")
                                .filter { it.isNotBlank() }.joinToString(" · "),
                            modifier = Modifier.weight(1f),
                        )
                        when {
                            have -> Icon(Icons.Default.CheckCircle, "On your phone",
                                tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(12.dp))
                            queued -> CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp), strokeWidth = 2.dp)
                            else -> IconButton(onClick = {
                                Downloads.start(ctx, hit.url, hq)
                                started = started + hit.id
                            }) { Icon(Icons.Default.Download, "Download") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
}

@Composable
private fun Hint(text: String) {
    Text(
        text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
    )
}

@Composable
private fun TwoLines(title: String, sub: String, modifier: Modifier = Modifier, highlight: Boolean = false) {
    Column(modifier.padding(start = 12.dp)) {
        Text(
            title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium,
            color = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
        if (sub.isNotBlank()) {
            Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
