package com.zul3.dengar.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zul3.dengar.sound.ReverbType
import com.zul3.dengar.sound.Sound
import kotlin.math.ln
import kotlin.math.exp
import kotlin.math.roundToInt

/** Sound settings. Every change is heard live on the song that is playing. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SoundScreen(onBack: () -> Unit, bottomBar: @Composable () -> Unit) {
    val s by Sound.state.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                title = {
                    Column {
                        Text("Sound settings")
                        Text(
                            if (s.enabled) "Preset: ${s.preset}. Changes play live." else "Off. Songs play as they are.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = { Switch(checked = s.enabled, onCheckedChange = { Sound.setEnabled(it) }, modifier = Modifier.padding(end = 12.dp)) },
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
                Section("Presets") {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Sound.presets.forEach { p ->
                            FilterChip(selected = s.preset == p.name, onClick = { Sound.applyPreset(p) }, label = { Text(p.name) })
                        }
                    }
                    Sound.presets.firstOrNull { it.name == s.preset }?.note?.takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item {
                Section("Mixer channel") {
                    SwitchRow("Low cut 80 Hz", s.lowCut) { v -> Sound.update { it.copy(lowCut = v) } }
                    DbSlider("LOW 100 Hz", s.lowDb, 15f) { v -> Sound.update { it.copy(lowDb = v) } }
                    DbSlider("MID", s.midDb, 15f) { v -> Sound.update { it.copy(midDb = v) } }
                    // MID frequency on a log scale, 250 Hz to 5 kHz like the MG16 knob.
                    val lo = ln(250f); val hi = ln(5000f)
                    LabeledSlider("MID frequency", freqLabel(s.midFreq), (ln(s.midFreq) - lo) / (hi - lo), 0f..1f) { t ->
                        Sound.update { it.copy(midFreq = exp(lo + t * (hi - lo))) }
                    }
                    DbSlider("HIGH 10 kHz", s.highDb, 15f) { v -> Sound.update { it.copy(highDb = v) } }
                    LabeledSlider("COMP", "${(s.comp * 10).roundToInt()}", s.comp, 0f..1f) { v -> Sound.update { it.copy(comp = v) } }
                }
            }
            item {
                Section("Equalizer") {
                    Sound.EQ_LABELS.forEachIndexed { i, label ->
                        DbSlider("$label Hz", s.eq[i], 12f) { v ->
                            Sound.update { st -> st.copy(eq = st.eq.toMutableList().also { it[i] = v }) }
                        }
                    }
                    TextButton(onClick = { Sound.update { it.copy(eq = List(10) { 0f }) } }) { Text("Flatten equalizer") }
                }
            }
            item {
                Section("Reverb") {
                    SwitchRow("Reverb", s.reverbOn) { v -> Sound.update { it.copy(reverbOn = v) } }
                    Text(
                        if (s.reverbOn) "On. It uses a bit more battery." else "Off. Turn it on to try it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ReverbType.entries.forEach { t ->
                            FilterChip(
                                selected = s.reverb == t,
                                onClick = { Sound.update { it.copy(reverb = t) } },
                                label = { Text(t.label) },
                            )
                        }
                    }
                    LabeledSlider("Amount", "${(s.reverbMix * 100).roundToInt()}%", s.reverbMix, 0f..1f) { v ->
                        Sound.update { it.copy(reverbMix = v) }
                    }
                    LabeledSlider("Room size", "${(s.reverbSize * 100).roundToInt()}%", s.reverbSize, 0.5f..1.5f) { v ->
                        Sound.update { it.copy(reverbSize = v) }
                    }
                }
            }
            item {
                Section("Stereo and level") {
                    LabeledSlider("Stereo width", "${(s.width * 100).roundToInt()}%", s.width, 0f..2f) { v -> Sound.update { it.copy(width = v) } }
                    LabeledSlider("Balance", balanceLabel(s.balance), s.balance, -1f..1f) { v -> Sound.update { it.copy(balance = v) } }
                    DbSlider("Preamp", s.preampDb, 12f) { v -> Sound.update { it.copy(preampDb = v) } }
                }
            }
            item {
                TextButton(onClick = { Sound.reset() }, modifier = Modifier.fillMaxWidth()) { Text("Reset everything to flat") }
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun LabeledSlider(label: String, value: String, v: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth()) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(value, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Slider(value = v.coerceIn(range.start, range.endInclusive), onValueChange = onChange, valueRange = range)
    }
}

/** A gain slider that snaps to 0.5 dB and back to 0 near the middle. */
@Composable
private fun DbSlider(label: String, db: Float, max: Float, onChange: (Float) -> Unit) {
    LabeledSlider(label, (if (db > 0) "+" else "") + "%.1f dB".format(db), db, -max..max) { raw ->
        val snapped = (raw * 2).roundToInt() / 2f
        onChange(if (abs(snapped) < 0.5f) 0f else snapped)
    }
}

private fun abs(x: Float) = if (x < 0) -x else x

private fun freqLabel(f: Float) = if (f >= 1000) "%.1f kHz".format(f / 1000) else "${f.roundToInt()} Hz"

private fun balanceLabel(b: Float) = when {
    abs(b) < 0.02f -> "Centre"
    b < 0 -> "Left ${(-b * 100).roundToInt()}%"
    else -> "Right ${(b * 100).roundToInt()}%"
}

