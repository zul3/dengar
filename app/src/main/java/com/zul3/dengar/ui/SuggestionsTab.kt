package com.zul3.dengar.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.zul3.dengar.data.Library
import com.zul3.dengar.data.Net
import com.zul3.dengar.data.Settings
import com.zul3.dengar.download.Downloads
import com.zul3.dengar.download.Suggestions

/** Suggestion tab: songs from YouTube Music to download. Not active offline. */
@Composable
fun SuggestionsPage() {
    val ctx = LocalContext.current
    val online by Net.online.collectAsStateWithLifecycle()
    val st by Suggestions.state.collectAsStateWithLifecycle()
    val lib by Library.state.collectAsStateWithLifecycle()

    if (!online) {
        Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.CloudOff, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.outline)
            Text("You're offline", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
            Text(
                "Suggestions come back when you're online.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        return
    }
    LaunchedEffect(Unit) { Suggestions.load() }

    fun download(hit: com.zul3.dengar.download.YouTube.SearchHit) {
        Downloads.start(ctx, hit.url, Settings.highQuality.value, Library.SUGGESTIONS_ID, Library.SUGGESTIONS_NAME)
        Suggestions.remove(hit.id)
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (st.genres.isNotEmpty()) "From YouTube Music, by the genres of your playlists: ${st.genres.joinToString(", ")}"
                else "From YouTube Music",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { Suggestions.load(force = true) }, enabled = !st.loading) {
                Icon(Icons.Default.Refresh, "New suggestions")
            }
        }
        when {
            st.loading && st.items.isEmpty() -> Row(Modifier.fillMaxWidth().padding(32.dp), horizontalArrangement = Arrangement.Center) {
                CircularProgressIndicator()
            }
            st.error != null && st.items.isEmpty() -> Text(
                st.error ?: "", color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(16.dp),
            )
            else -> {
                // Songs downloaded since the list loaded drop off straight away.
                val sections = androidx.compose.runtime.remember(st.sections, lib.songs) {
                    val onPhone = Suggestions.onPhoneMatcher(lib)
                    st.sections.map { sec -> sec.copy(items = sec.items.filterNot(onPhone)) }.filter { it.items.isNotEmpty() }
                }
                val all = sections.flatMap { it.items }
                if (all.isNotEmpty()) {
                    TextButton(
                        onClick = { all.forEach { download(it) } },
                        modifier = Modifier.padding(horizontal = 8.dp),
                    ) { Text("Download all ${all.size} into Suggestions") }
                }
                LazyColumn(Modifier.weight(1f)) {
                    sections.forEach { sec ->
                        item(key = "h-" + sec.title) {
                            Text(
                                sec.title, style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 2.dp),
                            )
                        }
                        items(sec.items, key = { it.id }) { hit ->
                            SuggestionRow(hit) { download(hit) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SuggestionRow(hit: com.zul3.dengar.download.YouTube.SearchHit, onDownload: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = hit.thumb, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.size(56.dp).clip(RoundedCornerShape(10.dp)),
        )
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(hit.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                if (hit.durationSec > 0) "${hit.artist} · ${formatTime(hit.durationSec * 1000)}" else hit.artist,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onDownload) {
            Icon(Icons.Default.Download, "Download ${hit.title}", tint = MaterialTheme.colorScheme.primary)
        }
    }
}
