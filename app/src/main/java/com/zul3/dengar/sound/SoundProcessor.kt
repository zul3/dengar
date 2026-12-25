package com.zul3.dengar.sound

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/** One RBJ biquad filter for one channel. */
internal class Biquad {
    var b0 = 1f; var b1 = 0f; var b2 = 0f; var a1 = 0f; var a2 = 0f
    private var x1 = 0f; private var x2 = 0f; private var y1 = 0f; private var y2 = 0f

    fun process(x: Float): Float {
        val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        x2 = x1; x1 = x; y2 = y1; y1 = y
        return y
    }

    fun reset() { x1 = 0f; x2 = 0f; y1 = 0f; y2 = 0f }

    private fun norm(c0: Double, c1: Double, c2: Double, d0: Double, d1: Double, d2: Double) {
        b0 = (c0 / d0).toFloat(); b1 = (c1 / d0).toFloat(); b2 = (c2 / d0).toFloat()
        a1 = (d1 / d0).toFloat(); a2 = (d2 / d0).toFloat()
    }

    fun peaking(fs: Double, f: Double, q: Double, db: Double) {
        val a = 10.0.pow(db / 40); val w = 2 * PI * f / fs; val al = sin(w) / (2 * q); val c = cos(w)
        norm(1 + al * a, -2 * c, 1 - al * a, 1 + al / a, -2 * c, 1 - al / a)
    }

    fun lowShelf(fs: Double, f: Double, db: Double) {
        val a = 10.0.pow(db / 40); val w = 2 * PI * f / fs; val c = cos(w); val al = sin(w) / 2 * sqrt(2.0)
        val sa = 2 * sqrt(a) * al
        norm(a * ((a + 1) - (a - 1) * c + sa), 2 * a * ((a - 1) - (a + 1) * c), a * ((a + 1) - (a - 1) * c - sa),
            (a + 1) + (a - 1) * c + sa, -2 * ((a - 1) + (a + 1) * c), (a + 1) + (a - 1) * c - sa)
    }

    fun highShelf(fs: Double, f: Double, db: Double) {
        val a = 10.0.pow(db / 40); val w = 2 * PI * f / fs; val c = cos(w); val al = sin(w) / 2 * sqrt(2.0)
        val sa = 2 * sqrt(a) * al
        norm(a * ((a + 1) + (a - 1) * c + sa), -2 * a * ((a - 1) + (a + 1) * c), a * ((a + 1) + (a - 1) * c - sa),
            (a + 1) - (a - 1) * c + sa, 2 * ((a - 1) - (a + 1) * c), (a + 1) - (a - 1) * c - sa)
    }

    fun highPass(fs: Double, f: Double) {
        val w = 2 * PI * f / fs; val c = cos(w); val al = sin(w) / (2 * 0.707)
        norm((1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + al, -2 * c, 1 - al)
    }
}

/** Freeverb (public domain, Jezar at Dreampoint), stereo. */
internal class Freeverb(fs: Int) {
    private class Comb(n: Int) {
        val buf = FloatArray(n); var i = 0; var store = 0f
        fun process(x: Float, fb: Float, d1: Float, d2: Float): Float {
            val out = buf[i]
            store = out * d2 + store * d1
            buf[i] = x + store * fb
            if (++i >= buf.size) i = 0
            return out
        }
        fun clear() { buf.fill(0f); store = 0f }
    }

    private class AllPass(n: Int) {
        val buf = FloatArray(n); var i = 0
        fun process(x: Float): Float {
            val b = buf[i]
            buf[i] = x + b * 0.5f
            if (++i >= buf.size) i = 0
            return b - x
        }
        fun clear() = buf.fill(0f)
    }

    private val scale = fs / 44100.0
    private fun n(len: Int) = maxOf(1, (len * scale).toInt())
    private val combTune = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617)
    private val apTune = intArrayOf(556, 441, 341, 225)
    private val combL = combTune.map { Comb(n(it)) }
    private val combR = combTune.map { Comb(n(it + 23)) }
    private val apL = apTune.map { AllPass(n(it)) }
    private val apR = apTune.map { AllPass(n(it + 23)) }
    private val pre = FloatArray(maxOf(1, (fs * 0.08).toInt()))
    private var preI = 0

    var feedback = 0.84f; var d1 = 0.2f; var d2 = 0.8f; var preDelay = 0; var width = 1f

    fun set(type: ReverbType, sizeScale: Float, fsHz: Int) {
        val room = (type.size * sizeScale).coerceIn(0f, 0.98f)
        feedback = room * 0.28f + 0.7f
        d1 = type.damping * 0.4f; d2 = 1 - d1
        preDelay = (type.preDelayMs / 1000f * fsHz).toInt().coerceIn(0, pre.size - 1)
        width = type.width
    }

    /** Returns wet left and right in [out]. */
    fun process(inL: Float, inR: Float, out: FloatArray) {
        var x = (inL + inR) * 0.015f
        if (preDelay > 0) {
            val read = (preI - preDelay + pre.size) % pre.size
            pre[preI] = x
            x = pre[read]
            if (++preI >= pre.size) preI = 0
        }
        var l = 0f; var r = 0f
        for (c in combL) l += c.process(x, feedback, d1, d2)
        for (c in combR) r += c.process(x, feedback, d1, d2)
        for (a in apL) l = a.process(l)
        for (a in apR) r = a.process(r)
        val w1 = width / 2 + 0.5f; val w2 = (1 - width) / 2
        out[0] = l * w1 + r * w2
        out[1] = r * w1 + l * w2
    }

    fun clear() {
        combL.forEach { it.clear() }; combR.forEach { it.clear() }
        apL.forEach { it.clear() }; apR.forEach { it.clear() }
        pre.fill(0f)
    }
}

/**
 * The live sound engine for music: low cut, mixer LOW/MID/HIGH, 10-band equalizer, one-knob
 * compressor, stereo width, balance and a soft limiter. Reverb is only on the Mic voice. It reads [Sound.current]
 * on every block of audio, so every change is heard within a fraction of a second.
 */
@OptIn(UnstableApi::class)
class SoundProcessor : BaseAudioProcessor() {
    private var fs = 48000
    private var applied: SoundState? = null
    private val lowCut = arrayOf(Biquad(), Biquad())
    private val low = arrayOf(Biquad(), Biquad())
    private val mid = arrayOf(Biquad(), Biquad())
    private val high = arrayOf(Biquad(), Biquad())
    private val eq = Array(10) { arrayOf(Biquad(), Biquad()) }
    private var eqActive = BooleanArray(10)
    private var preamp = 1f
    private var delayL = FloatArray(48000)
    private var delayR = FloatArray(48000)
    private var delayPos = 0
    private var delaySamples = 0
    private var env = 0f
    private var compAttack = 0f; private var compRelease = 0f
    private var compThresh = 1f; private var compRatio = 1f; private var compMakeup = 1f

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.channelCount != 2) {
            return AudioFormat.NOT_SET
        }
        fs = inputAudioFormat.sampleRate
        delayL = FloatArray(fs); delayR = FloatArray(fs); delayPos = 0; delaySamples = 0
        applied = null
        return inputAudioFormat
    }

    private fun applySettings(s: SoundState) {
        val f = fs.toDouble()
        lowCut.forEach { it.highPass(f, 80.0) }
        low.forEach { it.lowShelf(f, 100.0, s.lowDb.toDouble()) }
        mid.forEach { it.peaking(f, s.midFreq.toDouble().coerceIn(100.0, 8000.0), 0.9, s.midDb.toDouble()) }
        high.forEach { it.highShelf(f, minOf(10000.0, f * 0.4), s.highDb.toDouble()) }
        for (b in 0 until 10) {
            val fr = Sound.EQ_FREQS[b].toDouble()
            eqActive[b] = s.eq[b] != 0f && fr < f * 0.45
            if (eqActive[b]) eq[b].forEach { it.peaking(f, fr, 1.4, s.eq[b].toDouble()) }
        }
        preamp = 10f.pow(s.preampDb / 20f)
        // One knob: more turns mean a lower threshold, a higher ratio and some make-up gain.
        compThresh = 10f.pow((-6f - 24f * s.comp) / 20f)
        compRatio = 1f + 5f * s.comp
        compMakeup = 10f.pow((6f * s.comp) / 20f)
        compAttack = exp(-1f / (fs * 0.005f))
        compRelease = exp(-1f / (fs * 0.15f))
        applied = s
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val s = Sound.current
        val out = replaceOutputBuffer(size)
        // Sync for Mic mode: the music can be held back a little so the voice lines up.
        val delay = if (Voice.running.value) (Voice.current.musicDelayMs * fs / 1000).coerceIn(0, delayL.size - 1) else 0
        if (delay != delaySamples) {
            delaySamples = delay
            delayL.fill(0f); delayR.fill(0f)
        }
        if (!s.enabled && delay == 0) {
            out.put(inputBuffer)
            out.flip()
            return
        }
        if (s !== applied) applySettings(s)
        val fx = s.enabled
        val useLow = s.lowDb != 0f; val useMid = s.midDb != 0f; val useHigh = s.highDb != 0f
        val useComp = s.comp > 0f
        val width = s.width
        val balL = minOf(1f, 1f - s.balance); val balR = minOf(1f, 1f + s.balance)
        while (inputBuffer.remaining() >= 4) {
            var l = inputBuffer.short / 32768f
            var r = inputBuffer.short / 32768f
            if (fx) {
            l *= preamp; r *= preamp
            if (s.lowCut) { l = lowCut[0].process(l); r = lowCut[1].process(r) }
            if (useLow) { l = low[0].process(l); r = low[1].process(r) }
            if (useMid) { l = mid[0].process(l); r = mid[1].process(r) }
            if (useHigh) { l = high[0].process(l); r = high[1].process(r) }
            for (b in 0 until 10) if (eqActive[b]) { l = eq[b][0].process(l); r = eq[b][1].process(r) }
            if (useComp) {
                val peak = maxOf(abs(l), abs(r))
                env = if (peak > env) compAttack * env + (1 - compAttack) * peak else compRelease * env + (1 - compRelease) * peak
                var g = compMakeup
                if (env > compThresh) {
                    // gain = (thresh * (env/thresh)^(1/ratio)) / env
                    g *= exp(ln(env / compThresh) * (1f / compRatio - 1f))
                }
                l *= g; r *= g
            }
            if (width != 1f) {
                val m = (l + r) * 0.5f; val sd = (l - r) * 0.5f * width
                l = m + sd; r = m - sd
            }
            l *= balL; r *= balR
            }
            if (delaySamples > 0) {
                val n = delayL.size
                delayL[delayPos] = l; delayR[delayPos] = r
                val read = (delayPos - delaySamples + n) % n
                l = delayL[read]; r = delayR[read]
                delayPos = (delayPos + 1) % n
            }
            out.putShort(limit(l)); out.putShort(limit(r))
        }
        out.flip()
    }

    /** Soft limiter: clean below 0.9, rounds off above so loud settings don't crackle. */
    private fun limit(x: Float): Short {
        val a = abs(x)
        val y = if (a <= 0.9f) x else (0.9f + 0.1f * tanh((a - 0.9f) / 0.1f)) * (if (x < 0) -1f else 1f)
        return (y * 32767f).toInt().coerceIn(-32768, 32767).toShort()
    }

    override fun onFlush() {
        lowCut.forEach { it.reset() }; low.forEach { it.reset() }; mid.forEach { it.reset() }
        high.forEach { it.reset() }; eq.forEach { p -> p.forEach { it.reset() } }
        env = 0f
    }
}
