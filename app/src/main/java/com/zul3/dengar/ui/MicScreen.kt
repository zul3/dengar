package com.zul3.dengar.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zul3.dengar.sound.ReverbType
import com.zul3.dengar.sound.Voice
import kotlin.math.roundToInt

/** Mic mode: your phone becomes a mic, with reverb on your voice. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MicScreen(player: com.zul3.dengar.player.PlayerConnection, onBack: () -> Unit, bottomBar: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val v by Voice.state.collectAsStateWithLifecycle()
    val running by Voice.running.collectAsStateWithLifecycle()
    val level by Voice.level.collectAsStateWithLifecycle()
    val error by Voice.error.collectAsStateWithLifecycle()
    var denied by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        denied = !ok
        if (ok) Voice.start()
    }
    fun toggle() {
        if (running) { Voice.stop(); return }
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            Voice.start()
        } else {
            ask.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                title = { Text("Mic mode") },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = bottomBar,
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Button(
                    onClick = { toggle() },
                    modifier = Modifier.fillMaxWidth().height(72.dp),
                    colors = if (running) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    else ButtonDefaults.buttonColors(),
                ) {
                    Icon(if (running) Icons.Default.MicOff else Icons.Default.Mic, null, Modifier.size(28.dp))
                    Text(if (running) "  Stop mic" else "  Start mic", style = MaterialTheme.typography.titleMedium)
                }
            }
            item {
              androidx.compose.foundation.layout.Column {
                LinearProgressIndicator(progress = { if (running) level else 0f }, modifier = Modifier.fillMaxWidth().height(8.dp))
                val note = when {
                    denied -> "Dengar needs the mic permission for this. You can allow it in the phone's app settings."
                    error != null -> error!!
                    running -> "Live. Your voice plays through the phone's speaker or the connected Bluetooth speaker."
                    else -> "Connect your Bluetooth speaker, then tap Start mic. Music keeps playing under your voice."
                }
                Text(
                    note, style = MaterialTheme.typography.bodySmall,
                    color = if (denied || error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
              }
            }
            item {
                Section("Good to know") {
                    Text(
                        "Bluetooth speakers add a short delay, about a fifth of a second, so you'll hear yourself a little late. " +
                            "The app can't remove that part. A wired speaker or earphones have almost none.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "If the speaker is close to the phone, it can squeal. Keep the phone away from the speaker or turn Volume down.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "The mic works while Dengar is open. The screen stays on while it's live.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            item {
                val karaoke by com.zul3.dengar.player.Karaoke.on.collectAsStateWithLifecycle()
                Section("Sing along") {
                    SwitchRow("Karaoke: take the singer out of the song", karaoke) { on -> player.setKaraoke(on) }
                    LabeledSlider("Sync: hold the music back", "${v.musicDelayMs} ms", v.musicDelayMs.toFloat(), 0f..500f) { x ->
                        Voice.update { it.copy(musicDelayMs = ((x / 10f).roundToInt() * 10)) }
                    }
                    Text(
                        "Play a song, start the mic and sing. If your voice sounds behind the music, slide Sync up until they line up. " +
                            "It works best when you sing from the lyrics in Now Playing. It only applies while the mic is live.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                Section("Voice") {
                    LabeledSlider("Volume", "${(v.volume * 100).roundToInt()}%", v.volume, 0f..2f) { x -> Voice.update { it.copy(volume = x) } }
                    SwitchRow("Low cut 80 Hz", v.lowCut) { x -> Voice.update { it.copy(lowCut = x) } }
                }
            }
            item {
                Section("Reverb on voice") {
                    SwitchRow("Reverb", v.reverbOn) { x -> Voice.update { it.copy(reverbOn = x) } }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ReverbType.entries.forEach { t ->
                            FilterChip(selected = v.reverb == t, onClick = { Voice.update { it.copy(reverb = t) } }, label = { Text(t.label) })
                        }
                    }
                    LabeledSlider("Amount", "${(v.reverbMix * 100).roundToInt()}%", v.reverbMix, 0f..1f) { x -> Voice.update { it.copy(reverbMix = x) } }
                    LabeledSlider("Room size", "${(v.reverbSize * 100).roundToInt()}%", v.reverbSize, 0.5f..1.5f) { x -> Voice.update { it.copy(reverbSize = x) } }
                }
            }
            item {
                TextButton(onClick = { Voice.reset() }, modifier = Modifier.fillMaxWidth()) { Text("Reset voice to default") }
            }
        }
    }
}
