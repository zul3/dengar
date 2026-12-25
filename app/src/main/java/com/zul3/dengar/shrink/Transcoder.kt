package com.zul3.dengar.shrink

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import java.io.File
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * Re-encodes an audio file on the phone as Opus at [BITRATE] in an Ogg file, using the
 * phone's own decoder and Opus encoder (Android 10 and up). Nothing goes online.
 */
object Transcoder {
    const val BITRATE = 32_000
    private const val OUT_RATE = 48_000
    private const val STALL_MS = 20_000L
    /** Gives up on one song after this long, so one bad file can't hold up the rest. */
    private const val MAX_MS = 5 * 60_000L

    val supported: Boolean by lazy {
        Build.VERSION.SDK_INT >= 29 && runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
                info.isEncoder && info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_AUDIO_OPUS, true) }
            }
        }.getOrDefault(false)
    }

    /** Writes [dst] from [src]. Returns false, with [dst] deleted, if anything goes wrong. */
    fun transcode(src: File, dst: File): Boolean {
        if (!supported) return false
        dst.delete()
        val ok = runCatching { encode(src, dst) }.getOrDefault(false) && valid(src, dst)
        if (!ok) dst.delete()
        return ok
    }

    private fun durationUs(f: File): Long {
        val ex = MediaExtractor()
        return try {
            ex.setDataSource(f.path)
            (0 until ex.trackCount).map { ex.getTrackFormat(it) }
                .firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                ?.takeIf { it.containsKey(MediaFormat.KEY_DURATION) }
                ?.getLong(MediaFormat.KEY_DURATION) ?: -1L
        } catch (e: Exception) {
            -2L
        } finally {
            ex.release()
        }
    }

    /** The new file must open as audio and last as long as the old one, within 2 seconds. */
    private fun valid(src: File, dst: File): Boolean {
        if (!dst.exists() || dst.length() < 1024) return false
        val d = durationUs(dst)
        if (d <= 0) return false
        val s = durationUs(src)
        return s <= 0 || abs(s - d) <= 2_000_000L
    }

    private fun encode(src: File, dst: File): Boolean {
        val ex = MediaExtractor()
        var dec: MediaCodec? = null
        var enc: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxStarted = false
        try {
            ex.setDataSource(src.path)
            val track = (0 until ex.trackCount).firstOrNull {
                ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return false
            ex.selectTrack(track)
            val inFmt = ex.getTrackFormat(track)
            val d = MediaCodec.createDecoderByType(inFmt.getString(MediaFormat.KEY_MIME)!!)
            dec = d
            d.configure(inFmt, null, null, 0)
            d.start()

            val info = MediaCodec.BufferInfo()
            val pcm = PcmQueue()
            var resampler: Resampler? = null
            var channels = 0
            var framesFed = 0L
            var extractorDone = false
            var decoderDone = false
            var encoderInputDone = false
            var encoderDone = false
            var muxTrack = -1
            var lastProgress = System.currentTimeMillis()

            fun startEncoder(outFmt: MediaFormat): Boolean {
                if (outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                    outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING) != AudioFormat.ENCODING_PCM_16BIT
                ) return false
                channels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                if (channels !in 1..2) return false
                val rate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                resampler = Resampler(rate, OUT_RATE, channels)
                val f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, OUT_RATE, channels)
                f.setInteger(MediaFormat.KEY_BIT_RATE, BITRATE)
                val e = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
                e.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                e.start()
                enc = e
                return true
            }

            // Every stage is drained as far as it will go on each pass, without waiting.
            // Only when nothing moved does the loop pause briefly. This keeps the codecs busy,
            // so a song converts many times faster than it plays.
            val deadline = System.currentTimeMillis() + MAX_MS
            while (!encoderDone) {
                var progressed = false

                // 1. File -> decoder
                while (!extractorDone) {
                    val i = d.dequeueInputBuffer(0)
                    if (i < 0) break
                    val buf = d.getInputBuffer(i)!!
                    val n = ex.readSampleData(buf, 0)
                    if (n < 0) {
                        d.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        extractorDone = true
                    } else {
                        d.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                        ex.advance()
                    }
                    progressed = true
                }

                // 2. Decoder -> PCM queue
                while (!decoderDone) {
                    val o = d.dequeueOutputBuffer(info, 0)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (enc == null && !startEncoder(d.outputFormat)) return false
                        progressed = true
                        continue
                    }
                    if (o < 0) break
                    if (enc == null && !startEncoder(d.outputFormat)) return false
                    if (info.size > 0) {
                        val buf = d.getOutputBuffer(o)!!
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        val shorts = buf.order(ByteOrder.nativeOrder()).asShortBuffer()
                        val arr = ShortArray(shorts.remaining())
                        shorts.get(arr)
                        resampler!!.process(arr, arr.size / channels, pcm)
                    }
                    d.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) decoderDone = true
                    progressed = true
                }

                val e = enc
                if (e == null) {
                    if (decoderDone) return false // the decoder never gave any audio
                } else {
                    // 3. PCM queue -> encoder
                    while (!encoderInputDone && (pcm.size > 0 || decoderDone)) {
                        val i = e.dequeueInputBuffer(0)
                        if (i < 0) break
                        val buf = e.getInputBuffer(i)!!
                        buf.clear()
                        val pts = framesFed * 1_000_000L / OUT_RATE
                        if (pcm.size == 0) {
                            e.queueInputBuffer(i, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            encoderInputDone = true
                            progressed = true
                            break
                        }
                        val maxShorts = (buf.capacity() / 2 / channels) * channels
                        val n = minOf(maxShorts, pcm.size)
                        val sb = buf.order(ByteOrder.nativeOrder()).asShortBuffer()
                        pcm.take(n) { arr, off, len -> sb.put(arr, off, len) }
                        e.queueInputBuffer(i, 0, n * 2, pts, 0)
                        framesFed += n / channels
                        progressed = true
                    }

                    // 4. Encoder -> Ogg file
                    while (true) {
                        val o = e.dequeueOutputBuffer(info, 0)
                        if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            if (!muxStarted) {
                                val m = MediaMuxer(dst.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG)
                                muxTrack = m.addTrack(e.outputFormat)
                                m.start()
                                muxer = m
                                muxStarted = true
                            }
                            progressed = true
                            continue
                        }
                        if (o < 0) break
                        val isConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        if (!isConfig && info.size > 0 && muxStarted) {
                            val buf = e.getOutputBuffer(o)!!
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            muxer!!.writeSampleData(muxTrack, buf, info)
                        }
                        e.releaseOutputBuffer(o, false)
                        progressed = true
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            encoderDone = true
                            break
                        }
                    }
                }

                val now = System.currentTimeMillis()
                if (now > deadline) return false
                if (progressed) {
                    lastProgress = now
                } else {
                    if (now - lastProgress > STALL_MS) return false
                    Thread.sleep(2)
                }
            }
            return muxStarted
        } finally {
            runCatching { dec?.stop() }; runCatching { dec?.release() }
            runCatching { enc?.stop() }; runCatching { enc?.release() }
            runCatching { if (muxStarted) muxer?.stop() }; runCatching { muxer?.release() }
            ex.release()
        }
    }

    /** Growable queue of 16-bit samples. */
    private class PcmQueue {
        private var data = ShortArray(1 shl 16)
        private var start = 0
        private var end = 0
        val size get() = end - start

        fun add(v: Short) {
            if (end == data.size) {
                if (start > 0) {
                    System.arraycopy(data, start, data, 0, end - start)
                    end -= start; start = 0
                }
                if (end == data.size) data = data.copyOf(data.size * 2)
            }
            data[end++] = v
        }

        fun take(n: Int, sink: (ShortArray, Int, Int) -> Unit) {
            sink(data, start, n)
            start += n
            if (start == end) { start = 0; end = 0 }
        }
    }

    /** Linear resampler for interleaved 16-bit audio, kept across chunks. */
    private class Resampler(inRate: Int, outRate: Int, private val ch: Int) {
        private val same = inRate == outRate
        private val step = inRate.toDouble() / outRate
        private var pos = 0.0
        private val prev = ShortArray(ch)
        private var hasPrev = false

        fun process(input: ShortArray, frames: Int, out: PcmQueue) {
            if (same) {
                for (k in 0 until frames * ch) out.add(input[k])
                return
            }
            val offset = if (hasPrev) 1 else 0
            val total = frames + offset
            fun s(i: Int, c: Int): Int = if (hasPrev && i == 0) prev[c].toInt() else input[(i - offset) * ch + c].toInt()
            while (pos + 1 < total) {
                val i = pos.toInt()
                val f = pos - i
                for (c in 0 until ch) {
                    out.add((s(i, c) * (1 - f) + s(i + 1, c) * f).toInt().coerceIn(-32768, 32767).toShort())
                }
                pos += step
            }
            if (total > 0) {
                val last = ShortArray(ch) { c -> s(total - 1, c).toShort() }
                last.copyInto(prev)
                pos -= (total - 1)
                hasPrev = true
            }
        }
    }
}
