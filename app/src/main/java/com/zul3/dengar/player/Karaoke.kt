package com.zul3.dengar.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Karaoke (minus one) switch, shared by the player and the screen. */
object Karaoke {
    private val _on = MutableStateFlow(false)
    val on: StateFlow<Boolean> = _on

    @Volatile
    var enabled = false
        private set

    /** True while the player is on an AI-made minus-one file, so the live vocal cut stays off. */
    @Volatile
    var playingInstrumental = false

    /** Live vocal cut is used only for songs that don't have an AI karaoke version yet. */
    val liveCut: Boolean get() = enabled && !playingInstrumental

    fun set(value: Boolean) {
        enabled = value
        _on.value = value
    }
}

/**
 * Quick live vocal remover, used until a song has its AI karaoke version. Lead vocals are usually mixed equally into left and right,
 * so subtracting one channel from the other cancels them, while instruments
 * panned to the sides stay. Bass and kick drum also sit in the centre, so the
 * low end of the original is kept with a low-pass filter. Switching fades over
 * about 50 ms so there is no click. Works on any downloaded song, offline,
 * with no extra storage.
 */
@OptIn(UnstableApi::class)
class KaraokeProcessor : BaseAudioProcessor() {
    private var mix = 0f
    private var fadeStep = 0f

    // Biquad low-pass on the centre (mid) signal.
    private var b0 = 0f; private var b1 = 0f; private var b2 = 0f; private var a1 = 0f; private var a2 = 0f
    private var x1 = 0f; private var x2 = 0f; private var y1 = 0f; private var y2 = 0f

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.channelCount != 2) {
            return AudioFormat.NOT_SET
        }
        val fs = inputAudioFormat.sampleRate.toFloat()
        val f0 = 180f
        val q = (1 / sqrt(2.0)).toFloat()
        val w0 = (2 * PI * f0 / fs).toFloat()
        val alpha = sin(w0) / (2 * q)
        val cosW = cos(w0)
        val a0 = 1 + alpha
        b0 = ((1 - cosW) / 2) / a0
        b1 = (1 - cosW) / a0
        b2 = ((1 - cosW) / 2) / a0
        a1 = (-2 * cosW) / a0
        a2 = (1 - alpha) / a0
        fadeStep = 1f / (fs * 0.05f)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val out = replaceOutputBuffer(size)
        val target = if (Karaoke.liveCut) 1f else 0f
        while (inputBuffer.remaining() >= 4) {
            val l = inputBuffer.short.toFloat()
            val r = inputBuffer.short.toFloat()

            val mid = (l + r) * 0.5f
            val side = (l - r) * 0.5f
            val bass = b0 * mid + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1; x1 = mid; y2 = y1; y1 = bass

            if (mix < target) mix = minOf(target, mix + fadeStep)
            else if (mix > target) mix = maxOf(target, mix - fadeStep)

            val outL: Float
            val outR: Float
            if (mix == 0f) {
                outL = l; outR = r
            } else {
                val kl = side * 1.3f + bass
                val kr = -side * 1.3f + bass
                outL = l + (kl - l) * mix
                outR = r + (kr - r) * mix
            }
            out.putShort(outL.coerceIn(-32768f, 32767f).toInt().toShort())
            out.putShort(outR.coerceIn(-32768f, 32767f).toInt().toShort())
        }
        out.flip()
    }

    override fun onFlush() {
        x1 = 0f; x2 = 0f; y1 = 0f; y2 = 0f
        mix = if (Karaoke.liveCut) 1f else 0f
    }
}
