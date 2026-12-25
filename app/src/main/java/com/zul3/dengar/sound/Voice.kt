package com.zul3.dengar.sound

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Process
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.tanh

/** Settings for the voice through Mic mode. Reverb lives here, on the voice only. */
data class VoiceState(
    /** 0 to 2. */
    val volume: Float = 1f,
    /** Cuts rumble and handling noise below 80 Hz. */
    val lowCut: Boolean = true,
    val reverbOn: Boolean = true,
    val reverb: ReverbType = ReverbType.HALL,
    val reverbMix: Float = 0.3f,
    val reverbSize: Float = 1f,
    /** Holds the music back by this much while the mic is live, to line up your voice. 0 to 500 ms. */
    val musicDelayMs: Int = 0,
)

/**
 * Mic mode: the phone's mic is played straight out to whatever is connected (a Bluetooth
 * speaker, say), with reverb on the voice. It uses Android's low-latency audio path, but
 * Bluetooth adds its own delay that the app can't remove.
 */
object Voice {
    private const val RATE = 48000
    private const val CHUNK = 240 // 5 ms

    private lateinit var prefs: SharedPreferences
    private val _state = MutableStateFlow(VoiceState())
    val state: StateFlow<VoiceState> = _state
    @Volatile var current = VoiceState()
        private set

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running
    private val _level = MutableStateFlow(0f)
    /** Loudness of the voice, 0 to 1, for the meter. */
    val level: StateFlow<Float> = _level
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    @Volatile private var thread: Thread? = null
    @Volatile private var stopFlag = false

    fun init(ctx: Context) {
        prefs = ctx.getSharedPreferences("voice", Context.MODE_PRIVATE)
        val o = runCatching { JSONObject(prefs.getString("state", null)!!) }.getOrNull()
        val s = if (o == null) VoiceState() else VoiceState(
            volume = o.optDouble("volume", 1.0).toFloat(),
            lowCut = o.optBoolean("lowCut", true),
            reverbOn = o.optBoolean("reverbOn", true),
            reverb = runCatching { ReverbType.valueOf(o.optString("reverb")) }.getOrDefault(ReverbType.HALL),
            reverbMix = o.optDouble("reverbMix", 0.3).toFloat(),
            reverbSize = o.optDouble("reverbSize", 1.0).toFloat(),
            musicDelayMs = o.optInt("musicDelayMs", 0),
        )
        current = s
        _state.value = s
    }

    fun update(change: (VoiceState) -> VoiceState) {
        val s = change(_state.value)
        current = s
        _state.value = s
        if (::prefs.isInitialized) {
            prefs.edit().putString(
                "state",
                JSONObject().put("volume", s.volume.toDouble()).put("lowCut", s.lowCut).put("reverbOn", s.reverbOn)
                    .put("reverb", s.reverb.name).put("reverbMix", s.reverbMix.toDouble())
                    .put("reverbSize", s.reverbSize.toDouble()).put("musicDelayMs", s.musicDelayMs).toString(),
            ).apply()
        }
    }

    fun reset() = update { VoiceState() }

    /** Starts the mic. The caller must already have the record permission. */
    @SuppressLint("MissingPermission")
    @Synchronized
    fun start() {
        if (thread != null) return
        _error.value = null
        stopFlag = false
        val t = Thread({ loop() }, "dengar-mic")
        thread = t
        _running.value = true
        t.start()
    }

    @Synchronized
    fun stop() {
        stopFlag = true
        thread?.join(500)
        thread = null
        _running.value = false
        _level.value = 0f
    }

    @SuppressLint("MissingPermission")
    private fun loop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        var rec: AudioRecord? = null
        var track: AudioTrack? = null
        try {
            val minIn = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            rec = AudioRecord(
                MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(minIn, CHUNK * 2 * 4),
            )
            if (rec.state != AudioRecord.STATE_INITIALIZED) throw IllegalStateException("The mic is busy or not allowed.")
            val minOut = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
            track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(RATE)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build()
                )
                .setBufferSizeInBytes(minOut)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .build()

            val hpf = Biquad().apply { highPass(RATE.toDouble(), 80.0) }
            val verb = Freeverb(RATE)
            val wet = FloatArray(2)
            val inBuf = ShortArray(CHUNK)
            val outBuf = ShortArray(CHUNK * 2)
            var applied: VoiceState? = null
            var lastMeter = 0L

            rec.startRecording()
            track.play()
            while (!stopFlag) {
                val n = rec.read(inBuf, 0, CHUNK)
                if (n <= 0) continue
                val s = current
                if (s !== applied) {
                    verb.set(s.reverb, s.reverbSize, RATE)
                    if (applied?.reverbOn == true && !s.reverbOn) verb.clear()
                    applied = s
                }
                var peak = 0f
                for (i in 0 until n) {
                    var x = inBuf[i] / 32768f
                    if (s.lowCut) x = hpf.process(x)
                    peak = maxOf(peak, abs(x))
                    x *= s.volume
                    var l = x; var r = x
                    if (s.reverbOn && s.reverbMix > 0f) {
                        verb.process(x, x, wet)
                        l += wet[0] * s.reverbMix * 3f
                        r += wet[1] * s.reverbMix * 3f
                    }
                    outBuf[2 * i] = limit(l)
                    outBuf[2 * i + 1] = limit(r)
                }
                track.write(outBuf, 0, n * 2)
                val now = System.currentTimeMillis()
                if (now - lastMeter > 60) {
                    lastMeter = now
                    _level.value = peak.coerceIn(0f, 1f)
                }
            }
        } catch (e: Exception) {
            _error.value = "Mic stopped: ${e.message ?: e.javaClass.simpleName}"
        } finally {
            runCatching { rec?.stop() }; runCatching { rec?.release() }
            runCatching { track?.stop() }; runCatching { track?.release() }
            thread = null
            _running.value = false
            _level.value = 0f
        }
    }

    private fun limit(x: Float): Short {
        val a = abs(x)
        val y = if (a <= 0.9f) x else (0.9f + 0.1f * tanh((a - 0.9f) / 0.1f)) * (if (x < 0) -1f else 1f)
        return (y * 32767f).toInt().coerceIn(-32768, 32767).toShort()
    }
}
