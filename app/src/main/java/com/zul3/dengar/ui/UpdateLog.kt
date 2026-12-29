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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zul3.dengar.update.Updater
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** One app update. Add new ones at the top of [UpdateLog.all]. */
data class AppUpdate(val date: String, val title: String, val changes: List<String>)

object UpdateLog {
    const val SHOWN = 5

    val all = listOf(
        AppUpdate(
            "29 Dec 2026", "Download tab, icon tabs, delete a song",
            listOf(
                "The link box, High quality and Download button now have their own Download tab, so the song list has more room.",
                "Tabs are icons now: Songs, Playlists, Suggestion and Download.",
                "Search songs in the Suggestion tab. Tap a result to listen online, or the arrow to download. Songs you have show a tick.",
                "Download progress shows at the top on every tab.",
                "Delete a song from its Now Playing page with the bin icon. It asks first.",
                "A link shared from the YouTube app still downloads straight away and opens the Download tab.",
            ),
        ),
        AppUpdate(
            "26 Dec 2026", "Listen before you download",
            listOf(
                "In the Suggestion tab, tap a song to hear it online first. Tap it again to pause.",
                "The arrow still downloads it. A preview isn't saved and doesn't count as downloaded.",
                "Previews use mobile data or Wi-Fi, about the same as watching the song's audio on YouTube.",
            ),
        ),
        AppUpdate(
            "25 Dec 2026", "Sing along in Mic mode",
            listOf(
                "Mic mode now has Sing along: a Karaoke switch that takes the singer out of the song, and a Sync slider.",
                "Sync holds the music back up to half a second while the mic is live, so your voice lines up with it.",
            ),
        ),
        AppUpdate(
            "25 Dec 2026", "Mic mode, equalizer graph, smarter suggestions",
            listOf(
                "New Mic mode in the menu: your phone becomes a mic. Your voice plays through the connected speaker, with reverb on your voice.",
                "Reverb is now only on your voice in Mic mode, not on music.",
                "Suggestion tab now goes by the genres of your playlists: top songs and latest songs of each, plus more from artists you like.",
                "Suggestions never show songs you already have, even another upload of the same song.",
                "The equalizer is now a line graph. Drag a point up or down, or tap where you want it. You hear it live.",
                "New Reset to default in Sound settings, at the top and the bottom. It puts every sound setting back to the start, after you confirm.",
            ),
        ),
        AppUpdate(
            "25 Dec 2026", "Faster shrinking, Favourites, Suggestion tab",
            listOf(
                "Heart button on every song and in Now Playing. It adds the song to a Favourites playlist.",
                "New Suggestion tab: songs from YouTube Music by the artists you like most. Tap the download arrow, or Download all. They go into a Suggestions playlist.",
                "The Suggestion tab is greyed out when you're offline.",
                "Making songs smaller was very slow, about as slow as playing each song, so it looked stuck at 0. It is now many times faster.",
                "One song can't hold up the rest: a song that takes over 5 minutes is skipped and tried again later.",
                "Swipe left and right to move between Songs and Playlists.",
            ),
        ),
        AppUpdate(
            "23 Dec 2026", "Pick playlists for the Songs tab",
            listOf(
                "Each playlist in the Playlists tab has a Songs tab switch.",
                "Switch one off and its songs leave the Songs tab, and Shuffle there. The playlist and its songs stay.",
                "A song still shows if another playlist that is switched on has it.",
            ),
        ),
        AppUpdate(
            "23 Dec 2026", "Sound settings",
            listOf(
                "New Sound settings in the menu, or the slider icon in Now Playing. Every change plays live.",
                "Mixer channel like the MG16: low cut 80 Hz, LOW, MID with its frequency, HIGH, and a COMP knob.",
                "10-band equalizer, stereo width, balance and preamp.",
                "Reverb with 11 rooms: small room to cathedral, plate and spring. It is off until you turn it on.",
                "Presets, including Yamaha MG16: 80 Hz cut, a little LOW and HIGH, MID at 2.5 kHz, COMP 3.5 and Hall reverb.",
            ),
        ),
        AppUpdate(
            "22 Dec 2026", "Smaller songs, on their own",
            listOf(
                "Songs are now made about half the size, right on your phone. No button: it just happens.",
                "All songs already on your phone shrink in the background after this update. The top bar shows how far it is.",
                "Every new song is made small after it downloads. Karaoke copies shrink too.",
                "A song is only replaced once its small copy plays and is really smaller. The song playing now waits its turn.",
                "Songs you save with High quality ticked stay full size.",
            ),
        ),
        AppUpdate(
            "22 Dec 2026", "Download queue, fair shuffle, skip silence",
            listOf(
                "Paste a new link while a playlist is downloading and it waits in line. The playlist finishes first, then the next link starts.",
                "The line is saved. If the app is closed or the phone stops it, opening Dengar carries on where it stopped.",
                "Songs already on your phone are skipped at once, so a resumed playlist is quick.",
                "Shuffle is now fair to every playlist. It goes round your playlists one song each, so a big playlist no longer takes over.",
                "Skip silence: quiet intros and silent endings are jumped over, so songs flow with no gap. Turn it off in ⋮ > Skip silence.",
                "New high-contrast neon logo.",
            ),
        ),
        AppUpdate(
            "22 Dec 2026", "New logo",
            listOf(
                "Bolder neon logo: glowing equalizer bars in yellow, pink and cyan on a deep purple-black background.",
                "A cyan to pink ring around the bars, for stronger contrast on any wallpaper.",
                "The notification and themed icons use the new bars too.",
            ),
        ),
        AppUpdate(
            "22 Dec 2026", "New signing key",
            listOf(
                "Dengar has a new signing key, kept private. The old one was public.",
                "This version can't install over the old one. Save playlists with ⋮ > Keep after uninstall, uninstall Dengar, then install this APK.",
                "After that, Check for update and Update work as before.",
            ),
        ),
        AppUpdate(
            "22 Dec 2026", "Check for update",
            listOf(
                "New Check for update in the menu, and at the top of this Update log.",
                "When a newer version is out, tap Update. Dengar downloads it and opens Android's installer.",
                "The first time, Android asks you to let Dengar install apps. Allow it, then come back.",
            ),
        ),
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
fun UpdateLogScreen(checkNow: Boolean = false, onBack: () -> Unit) {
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
            item { UpdateCard(checkNow) }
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

/** Check for update, then Update: downloads the newer APK and opens Android's installer. */
@Composable
private fun UpdateCard(checkNow: Boolean) {
    val ctx = LocalContext.current
    val state by Updater.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        if (checkNow && state !is Updater.State.Downloading) Updater.check(ctx)
    }
    // Coming back from the "install unknown apps" screen: carry on with the install.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (Updater.state.value is Updater.State.NeedsPermission && ctx.packageManager.canRequestPackageInstalls()) {
            Updater.install(ctx)
        }
    }
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("App updates", style = MaterialTheme.typography.titleMedium)
            val line = when (val s = state) {
                Updater.State.Idle -> "Tap Check for update to see if a newer version is out."
                Updater.State.Checking -> "Checking for updates..."
                is Updater.State.UpToDate -> "You're up to date (version ${s.versionName})."
                is Updater.State.Available -> "Version ${s.release.versionName} is ready to download."
                is Updater.State.Downloading -> "Downloading version ${s.release.versionName}... ${(s.progress * 100).toInt()}%"
                is Updater.State.Ready -> "Version ${s.release.versionName} is downloaded. Tap Install if the installer didn't open."
                is Updater.State.NeedsPermission -> "Android needs your OK first. Tap Allow installs, switch on Dengar, then come back."
                is Updater.State.Failed -> s.message
            }
            Text(
                line,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 6.dp),
                color = if (state is Updater.State.Failed) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSecondaryContainer,
            )
            (state as? Updater.State.Downloading)?.let {
                LinearProgressIndicator(
                    progress = { it.progress },
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                )
            }
            Row(Modifier.padding(top = 12.dp)) {
                when (val s = state) {
                    is Updater.State.Available -> {
                        Button(onClick = { Updater.download(ctx, s.release) }) { Text("Update") }
                    }
                    is Updater.State.Ready -> {
                        Button(onClick = { Updater.install(ctx) }) { Text("Install") }
                    }
                    is Updater.State.NeedsPermission -> {
                        Button(onClick = { Updater.openInstallPermission(ctx) }) { Text("Allow installs") }
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(onClick = { Updater.install(ctx) }) { Text("Install") }
                    }
                    is Updater.State.Failed -> {
                        val rel = s.release
                        if (rel != null) {
                            Button(onClick = { Updater.download(ctx, rel) }) { Text("Try again") }
                            Spacer(Modifier.width(8.dp))
                        }
                        OutlinedButton(onClick = { Updater.check(ctx) }) { Text("Check for update") }
                    }
                    Updater.State.Checking, is Updater.State.Downloading -> {
                        OutlinedButton(onClick = {}, enabled = false) { Text("Check for update") }
                    }
                    else -> {
                        OutlinedButton(onClick = { Updater.check(ctx) }) { Text("Check for update") }
                    }
                }
            }
        }
    }
}
