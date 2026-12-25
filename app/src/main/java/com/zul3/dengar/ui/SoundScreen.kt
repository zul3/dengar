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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.height
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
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
    var askReset by remember { mutableStateOf(false) }
    if (askReset) {
        AlertDialog(
            onDismissRequest = { askReset = false },
            title = { Text("Reset to default?") },
            text = { Text("Every sound setting goes back to the start: preset Flat, equalizer flat, mixer and level at 0, reverb off.") },
            confirmButton = { TextButton(onClick = { Sound.reset(); askReset = false }) { Text("Reset") } },
            dismissButton = { TextButton(onClick = { askReset = false }) { Text("Cancel") } },
        )
    }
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
                actions = {
                    TextButton(onClick = { askReset = true }) { Text("Reset") }
                    Switch(checked = s.enabled, onCheckedChange = { Sound.setEnabled(it) }, modifier = Modifier.padding(end = 12.dp))
                },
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
                    EqGraph(s.eq) { i, v ->
                        Sound.update { st -> st.copy(eq = st.eq.toMutableList().also { it[i] = v }) }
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
                androidx.compose.material3.OutlinedButton(onClick = { askReset = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Reset to default")
                }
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


/**
 * The 10-band equalizer as a line graph. Drag a point up or down, or tap where you want it.
 * Each change is heard live.
 */
@Composable
private fun EqGraph(gains: List<Float>, onChange: (Int, Float) -> Unit) {
    val max = 12f
    val change by rememberUpdatedState(onChange)
    var active by remember { mutableIntStateOf(-1) }
    val line = MaterialTheme.colorScheme.primary
    val fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
    val grid = MaterialTheme.colorScheme.outlineVariant
    val zero = MaterialTheme.colorScheme.outline
    val dot = MaterialTheme.colorScheme.onPrimary

    Column {
        Text(
            if (active >= 0) "${Sound.EQ_LABELS[active]} Hz: ${dbText(gains[active])}" else "Drag a point up or down. Up is louder.",
            style = MaterialTheme.typography.bodySmall,
            color = if (active >= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.height(200.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Text("+12", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("0", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("-12", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Canvas(
                Modifier.weight(1f).height(200.dp).padding(start = 6.dp)
                    .pointerInput(Unit) {
                        val padX = 14.dp.toPx(); val padY = 10.dp.toPx()
                        fun band(x: Float) = (((x - padX) / ((size.width - 2 * padX) / 9f)).roundToInt()).coerceIn(0, 9)
                        fun db(y: Float): Float {
                            val t = ((y - padY) / (size.height - 2 * padY)).coerceIn(0f, 1f)
                            val v = (1 - 2 * t) * max
                            val snapped = (v * 2).roundToInt() / 2f
                            return if (abs(snapped) < 0.5f) 0f else snapped
                        }
                        detectDragGestures(
                            onDragStart = { o -> active = band(o.x); change(active, db(o.y)) },
                            onDragEnd = { active = -1 },
                            onDragCancel = { active = -1 },
                        ) { c, _ ->
                            c.consume()
                            if (active >= 0) change(active, db(c.position.y))
                        }
                    }
                    .pointerInput(Unit) {
                        val padX = 14.dp.toPx(); val padY = 10.dp.toPx()
                        detectTapGestures { o ->
                            val b = (((o.x - padX) / ((size.width - 2 * padX) / 9f)).roundToInt()).coerceIn(0, 9)
                            val t = ((o.y - padY) / (size.height - 2 * padY)).coerceIn(0f, 1f)
                            val snapped = (((1 - 2 * t) * max) * 2).roundToInt() / 2f
                            change(b, if (abs(snapped) < 0.5f) 0f else snapped)
                        }
                    },
            ) {
                val padX = 14.dp.toPx(); val padY = 10.dp.toPx()
                val w = size.width - 2 * padX; val h = size.height - 2 * padY
                fun x(i: Int) = padX + w * i / 9f
                fun y(db: Float) = padY + h * (1 - (db + max) / (2 * max))
                // Grid: +12, +6, 0, -6, -12 dB, and one line per band.
                listOf(12f, 6f, -6f, -12f).forEach { g ->
                    drawLine(grid, Offset(padX, y(g)), Offset(padX + w, y(g)), strokeWidth = 1.dp.toPx())
                }
                drawLine(zero, Offset(padX, y(0f)), Offset(padX + w, y(0f)), strokeWidth = 1.5f.dp.toPx())
                for (i in 0..9) drawLine(grid, Offset(x(i), padY), Offset(x(i), padY + h), strokeWidth = 0.5f.dp.toPx())
                // Smooth curve through the points.
                val pts = gains.mapIndexed { i, g -> Offset(x(i), y(g)) }
                fun Path.traceCurve() {
                    moveTo(pts[0].x, pts[0].y)
                    for (i in 1 until pts.size) {
                        val p0 = pts[i - 1]; val p1 = pts[i]
                        val mx = (p0.x + p1.x) / 2
                        cubicTo(mx, p0.y, mx, p1.y, p1.x, p1.y)
                    }
                }
                val curve = Path().apply { traceCurve() }
                val area = Path().apply {
                    traceCurve()
                    lineTo(pts.last().x, y(0f)); lineTo(pts.first().x, y(0f)); close()
                }
                drawPath(area, fill)
                drawPath(curve, line, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
                pts.forEachIndexed { i, p ->
                    val r = if (i == active) 10.dp.toPx() else 7.dp.toPx()
                    drawCircle(line, r, p)
                    drawCircle(dot, r * 0.45f, p)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 26.dp)) {
            Sound.EQ_LABELS.forEach { l ->
                Text(
                    l, Modifier.weight(1f), textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun dbText(db: Float) = (if (db > 0) "+" else "") + "%.1f dB".format(db)
