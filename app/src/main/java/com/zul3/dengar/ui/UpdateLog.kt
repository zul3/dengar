package com.zul3.dengar.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** One app update. Add new ones at the top of [UpdateLog.all]. */
data class AppUpdate(val date: String, val title: String, val changes: List<String>)

object UpdateLog {
    const val SHOWN = 5

    val all = listOf(
        AppUpdate(
            "18 Dec 2026", "Search, download icon, keep playlists",
            listOf(
                "New search button at the top. It finds your own songs as you type, and songs or videos on YouTube to download.",
                "The download list is now a small icon next to the link box. It spins while songs download. Tap it to see the list.",
                "Open a playlist, tap ⋮ > Keep after uninstall. Its songs are copied to a folder you pick, like Music/Dengar.",
                "After a reinstall, tap ⋮ > Restore saved playlists and pick that folder to get them back.",
            ),
        ),
        AppUpdate(
            "18 Dec 2026", "Standalone playlist, YouTube Music playlists",
            listOf(
                "Songs you add from a single link now go into a Standalone playlist.",
                "Songs you added before that aren't in any playlist are moved into it too.",
                "YouTube Music curated playlists (links with list=RDCLAK...) now download.",
                "An endless YouTube Mix link with no song in it now says so, instead of a confusing error.",
            ),
        ),
        AppUpdate(
            "17 Dec 2026", "Karaoke made online",
            listOf(
                "The on-phone AI karaoke is gone, and its 35 MB model is deleted from your phone.",
                "Karaoke versions are now made online by Demucs on your own free Hugging Face Space.",
                "Set it up once in ⋮ > Karaoke server. Then tap ⋮ on a song > Make karaoke version.",
                "The app is much smaller to download.",
            ),
        ),
        AppUpdate(
            "16 Dec 2026", "Shuffle and loop",
            listOf(
                "New Shuffle, Loop song and Loop all buttons in the Songs tab, each playlist and Now Playing.",
                "Loop all repeats the list you're playing: all songs, or the playlist you opened.",
                "Your choice stays on after you close the app.",
            ),
        ),
        AppUpdate(
            "16 Dec 2026", "Lyrics timing, download fixes, karaoke by choice",
            listOf(
                "Lyrics are matched to a recording of the same length, so they follow the song better.",
                "Earlier and Later buttons fix the timing. Long-press the line being sung to line them all up.",
                "Downloads that YouTube refuses are tried again with fresh links, then from YouTube Music.",
                "Retry failed button, and tap a failed song to see why.",
                "Karaoke is only made when you ask: tap ⋮ on a song to make or delete it.",
            ),
        ),
        AppUpdate(
            "16 Dec 2026", "Update log",
            listOf(
                "New Update log in the menu, showing the 5 latest updates.",
                "Dengar now has a permanent signing key. Reinstall once, then every update installs over it.",
            ),
        ),
        AppUpdate(
            "16 Dec 2026", "High quality karaoke",
            listOf(
                "Songs saved with High quality get a high quality karaoke copy too (Opus 160 kbps).",
                "Adding a small song again with High quality ticked replaces it.",
            ),
        ),
        AppUpdate(
            "16 Dec 2026", "AI karaoke and High quality",
            listOf(
                "Make AI karaoke removes the voice with the open-source Spleeter model, on your phone.",
                "Select songs and tap the mic to make several at once, or turn it on for every download.",
                "New High quality box on the link input. Off by default to keep files small.",
            ),
        ),
        AppUpdate(
            "16 Dec 2026", "Player fix",
            listOf("The mini player no longer sits under the phone's navigation bar."),
        ),
        AppUpdate(
            "16 Dec 2026", "First version",
            listOf(
                "Paste a YouTube song or playlist link to save it as a small audio file.",
                "Lyrics that follow the music, or scroll them yourself.",
                "Karaoke mode, playlists, and select to delete.",
            ),
        ),
    )

    val latest get() = all.take(SHOWN)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateLogScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val version = remember {
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: ""
    }
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                title = {
                    Column {
                        Text("Update log")
                        if (version.isNotBlank()) {
                            Text(
                                "You have version $version",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(UpdateLog.latest) { u ->
                val isNewest = u === UpdateLog.all.first()
                Card(
                    Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isNewest) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant,
                    ),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(u.title, style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (isNewest) "Newest" else u.date,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        u.changes.forEach { c ->
                            Text("• $c", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }
            }
        }
    }
}
