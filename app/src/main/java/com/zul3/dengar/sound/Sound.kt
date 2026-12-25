package com.zul3.dengar.sound

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Reverb rooms. size and damping follow the Freeverb model; preDelay in ms. */
enum class ReverbType(val label: String, val size: Float, val damping: Float, val preDelayMs: Float, val width: Float) {
    SMALL_ROOM("Small room", 0.45f, 0.55f, 4f, 0.8f),
    ROOM("Room", 0.6f, 0.5f, 8f, 1f),
    STUDIO("Studio", 0.55f, 0.7f, 6f, 0.9f),
    CHAMBER("Chamber", 0.72f, 0.45f, 12f, 1f),
    STAGE("Stage", 0.78f, 0.4f, 18f, 1f),
    HALL("Hall", 0.84f, 0.35f, 25f, 1f),
    LARGE_HALL("Large hall", 0.9f, 0.3f, 35f, 1f),
    PLATE("Plate", 0.82f, 0.1f, 2f, 1f),
    SPRING("Spring", 0.68f, 0.05f, 1f, 0.6f),
    CHURCH("Church", 0.94f, 0.25f, 45f, 1f),
    CATHEDRAL("Cathedral", 0.97f, 0.2f, 60f, 1f),
}

/**
 * Every sound control. Gains are in dB. All changes are heard live: the player reads the
 * newest settings on every block of audio.
 */
data class SoundState(
    val enabled: Boolean = true,
    val preset: String = "Flat",
    val preampDb: Float = 0f,
    /** 10-band graphic equalizer, at [Sound.EQ_FREQS]. */
    val eq: List<Float> = List(10) { 0f },
    /** Channel strip, like a mixer: low cut at 80 Hz, LOW shelf at 100 Hz, sweepable MID, HIGH shelf at 10 kHz. */
    val lowCut: Boolean = false,
    val lowDb: Float = 0f,
    val midDb: Float = 0f,
    val midFreq: Float = 2500f,
    val highDb: Float = 0f,
    /** One-knob compressor, 0 to 1. */
    val comp: Float = 0f,
    /** Reverb is off until turned on, since it is the heaviest effect. */
    val reverbOn: Boolean = false,
    val reverb: ReverbType = ReverbType.HALL,
    /** How much reverb is mixed in, 0 to 1. */
    val reverbMix: Float = 0.2f,
    /** Room size scale, 0.5 (smaller) to 1.5 (bigger). */
    val reverbSize: Float = 1f,
    /** Stereo width: 0 mono, 1 normal, 2 extra wide. */
    val width: Float = 1f,
    /** -1 left, 0 centre, 1 right. */
    val balance: Float = 0f,
)

object Sound {
    val EQ_FREQS = floatArrayOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
    val EQ_LABELS = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")

    private lateinit var prefs: SharedPreferences
    private val _state = MutableStateFlow(SoundState())
    val state: StateFlow<SoundState> = _state

    /** Read by the audio thread on every block, so changes are heard straight away. */
    @Volatile var current: SoundState = SoundState()
        private set

    fun init(ctx: Context) {
        prefs = ctx.getSharedPreferences("sound", Context.MODE_PRIVATE)
        val loaded = runCatching { fromJson(JSONObject(prefs.getString("state", null)!!)) }.getOrNull()
        set(loaded ?: SoundState(), save = false)
    }

    private fun set(s: SoundState, save: Boolean = true) {
        current = s
        _state.value = s
        if (save && ::prefs.isInitialized) prefs.edit().putString("state", toJson(s).toString()).apply()
    }

    /** Any manual change turns the preset name to Custom. */
    fun update(change: (SoundState) -> SoundState) {
        val next = change(_state.value)
        set(if (next.preset == _state.value.preset && next != _state.value) next.copy(preset = "Custom") else next)
    }

    fun setEnabled(on: Boolean) = set(_state.value.copy(enabled = on))

    /** Presets keep the reverb switch as it is: a preset only picks the room and the amount. */
    fun applyPreset(p: Preset) = set(p.state.copy(enabled = true, preset = p.name, reverbOn = _state.value.reverbOn))

    fun reset() = set(SoundState())

    data class Preset(val name: String, val note: String, val state: SoundState)

    private fun eq(vararg g: Float) = g.toList()

    val presets = listOf(
        Preset("Flat", "No change", SoundState()),
        Preset(
            "Yamaha MG16", "Like a channel on your MG16: 80 Hz cut, a little LOW and HIGH, " +
                "a touch of MID at 2.5 kHz, COMP about a third. The SPX-style Hall is on your voice in Mic mode.",
            SoundState(
                lowCut = true, lowDb = 3f, midDb = 2f, midFreq = 2500f, highDb = 3f, comp = 0.35f,
                reverb = ReverbType.HALL, reverbMix = 0.18f, width = 1.1f,
            ),
        ),
        Preset("Bass boost", "", SoundState(eq = eq(6f, 5f, 4f, 2f, 0f, 0f, 0f, 0f, 0f, 0f))),
        Preset("Treble boost", "", SoundState(eq = eq(0f, 0f, 0f, 0f, 0f, 0f, 1f, 3f, 5f, 6f))),
        Preset("Vocal", "", SoundState(eq = eq(-3f, -2f, -1f, 0f, 2f, 3f, 4f, 3f, 1f, 0f), lowCut = true)),
        Preset("Pop", "", SoundState(eq = eq(-1f, 1f, 3f, 4f, 2f, 0f, -1f, 1f, 2f, 2f))),
        Preset("Rock", "", SoundState(eq = eq(5f, 4f, 2f, -1f, -2f, -1f, 2f, 4f, 5f, 5f))),
        Preset("Jazz", "", SoundState(eq = eq(3f, 2f, 1f, 2f, -1f, -1f, 0f, 1f, 2f, 3f), reverb = ReverbType.ROOM, reverbMix = 0.12f)),
        Preset("Classical", "", SoundState(eq = eq(4f, 3f, 2f, 1f, -1f, -1f, 0f, 2f, 3f, 4f), reverb = ReverbType.HALL, reverbMix = 0.2f)),
        Preset("Dance", "", SoundState(eq = eq(6f, 5f, 2f, 0f, -1f, 0f, 1f, 3f, 4f, 3f), comp = 0.3f)),
        Preset("Acoustic", "", SoundState(eq = eq(2f, 2f, 1f, 1f, 0f, 1f, 2f, 3f, 2f, 1f), reverb = ReverbType.STUDIO, reverbMix = 0.12f)),
        Preset("Loudness", "Fuller at low volume", SoundState(eq = eq(5f, 4f, 2f, 0f, -1f, 0f, 0f, 2f, 4f, 5f), comp = 0.4f)),
        Preset("Karaoke hall", "", SoundState(lowCut = true, midDb = 1f, highDb = 2f, comp = 0.3f, reverb = ReverbType.LARGE_HALL, reverbMix = 0.28f)),
        Preset("Small speaker", "", SoundState(lowCut = true, eq = eq(-6f, -3f, 2f, 3f, 2f, 0f, 1f, 2f, 1f, 0f), comp = 0.45f)),
    )

    private fun toJson(s: SoundState) = JSONObject()
        .put("enabled", s.enabled).put("preset", s.preset).put("preamp", s.preampDb.toDouble())
        .put("eq", JSONArray(s.eq.map { it.toDouble() }))
        .put("lowCut", s.lowCut).put("low", s.lowDb.toDouble()).put("mid", s.midDb.toDouble())
        .put("midFreq", s.midFreq.toDouble()).put("high", s.highDb.toDouble()).put("comp", s.comp.toDouble())
        .put("reverbOn", s.reverbOn).put("reverb", s.reverb.name).put("reverbMix", s.reverbMix.toDouble()).put("reverbSize", s.reverbSize.toDouble())
        .put("width", s.width.toDouble()).put("balance", s.balance.toDouble())

    private fun fromJson(o: JSONObject): SoundState {
        val d = SoundState()
        val eqArr = o.optJSONArray("eq")
        return SoundState(
            enabled = o.optBoolean("enabled", d.enabled),
            preset = o.optString("preset", d.preset),
            preampDb = o.optDouble("preamp", 0.0).toFloat(),
            eq = if (eqArr != null && eqArr.length() == 10) (0 until 10).map { eqArr.getDouble(it).toFloat() } else d.eq,
            lowCut = o.optBoolean("lowCut"),
            lowDb = o.optDouble("low", 0.0).toFloat(),
            midDb = o.optDouble("mid", 0.0).toFloat(),
            midFreq = o.optDouble("midFreq", 2500.0).toFloat(),
            highDb = o.optDouble("high", 0.0).toFloat(),
            comp = o.optDouble("comp", 0.0).toFloat(),
            reverbOn = o.optBoolean("reverbOn", false),
            reverb = runCatching { ReverbType.valueOf(o.optString("reverb")) }.getOrDefault(ReverbType.HALL),
            reverbMix = o.optDouble("reverbMix", 0.2).toFloat(),
            reverbSize = o.optDouble("reverbSize", 1.0).toFloat(),
            width = o.optDouble("width", 1.0).toFloat(),
            balance = o.optDouble("balance", 0.0).toFloat(),
        )
    }
}
