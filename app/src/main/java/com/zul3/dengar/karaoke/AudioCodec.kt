package com.zul3.dengar.karaoke

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class PcmInfo(val sampleRate: Int, val frames: Long)

/** Decodes any audio file Android can read into raw 16-bit stereo PCM (little-endian, interleaved). */
fun decodeToPcm(src: File, out: File, onProgress: (Float) -> Unit = {}): PcmInfo {
    val ex = MediaExtractor()
    ex.setDataSource(src.path)
    val track = (0 until ex.trackCount).firstOrNull {
        ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
    } ?: throw IOException("No audio track")
    ex.selectTrack(track)
    val fmt = ex.getTrackFormat(track)
    val durationUs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 0L
    val codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
    codec.configure(fmt, null, null, 0)
    codec.start()
    var sampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
    var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
    var frames = 0L
    val info = MediaCodec.BufferInfo()
    var inputDone = false
    try {
        BufferedOutputStream(FileOutputStream(out), 1 shl 16).use { os ->
            val tmp = ByteArray(4)
            while (true) {
                if (!inputDone) {
                    val ii = codec.dequeueInputBuffer(10_000)
                    if (ii >= 0) {
                        val buf = codec.getInputBuffer(ii)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) {
                            codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(ii, 0, n, ex.sampleTime, 0)
                            if (durationUs > 0) onProgress((ex.sampleTime.toFloat() / durationUs).coerceIn(0f, 1f))
                            ex.advance()
                        }
                    }
                }
                val oi = codec.dequeueOutputBuffer(info, 10_000)
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val of = codec.outputFormat
                    sampleRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                } else if (oi >= 0) {
                    val buf = codec.getOutputBuffer(oi)!!
                    buf.position(info.offset)
                    buf.limit(info.offset + info.size)
                    val sb = buf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                    val count = sb.remaining() / channels
                    for (f in 0 until count) {
                        val l = sb.get(f * channels)
                        val r = if (channels > 1) sb.get(f * channels + 1) else l
                        tmp[0] = (l.toInt() and 0xff).toByte(); tmp[1] = (l.toInt() shr 8).toByte()
                        tmp[2] = (r.toInt() and 0xff).toByte(); tmp[3] = (r.toInt() shr 8).toByte()
                        os.write(tmp)
                    }
                    frames += count
                    codec.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        }
    } finally {
        runCatching { codec.stop() }
        codec.release()
        ex.release()
    }
    return PcmInfo(sampleRate, frames)
}

/**
 * Encodes 16-bit stereo PCM: Opus in Ogg on Android 10+, otherwise AAC in m4a.
 * Small: Opus 64 kbps or AAC 96 kbps. High quality: Opus 160 kbps or AAC 256 kbps.
 */
class PcmEncoder(out: File, private val sampleRate: Int, val opus: Boolean, highQuality: Boolean = false) {
    private val codec: MediaCodec
    private val muxer: MediaMuxer
    private var track = -1
    private var started = false
    private var framesIn = 0L
    private val info = MediaCodec.BufferInfo()

    init {
        val mime = if (opus) MediaFormat.MIMETYPE_AUDIO_OPUS else MediaFormat.MIMETYPE_AUDIO_AAC
        val fmt = MediaFormat.createAudioFormat(mime, sampleRate, 2).apply {
            val rate = when {
                opus && highQuality -> 160_000
                opus -> 64_000
                highQuality -> 256_000
                else -> 96_000
            }
            setInteger(MediaFormat.KEY_BIT_RATE, rate)
            if (!opus) setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
        }
        codec = MediaCodec.createEncoderByType(mime)
        codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val container = if (opus && Build.VERSION.SDK_INT >= 29) MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG
        else MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
        muxer = MediaMuxer(out.path, container)
    }

    /** [count] is the number of shorts (two per stereo frame). */
    fun write(samples: ShortArray, count: Int) {
        var off = 0
        while (off < count) {
            val ii = codec.dequeueInputBuffer(10_000)
            if (ii >= 0) {
                val buf = codec.getInputBuffer(ii)!!
                buf.clear()
                buf.order(ByteOrder.LITTLE_ENDIAN)
                val n = minOf((count - off), (buf.capacity() / 2) and 1.inv())
                buf.asShortBuffer().put(samples, off, n)
                val pts = framesIn * 1_000_000L / sampleRate
                codec.queueInputBuffer(ii, 0, n * 2, pts, 0)
                framesIn += n / 2
                off += n
            }
            drain(false)
        }
    }

    fun finish() {
        while (true) {
            val ii = codec.dequeueInputBuffer(10_000)
            if (ii >= 0) {
                val pts = framesIn * 1_000_000L / sampleRate
                codec.queueInputBuffer(ii, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                break
            }
            drain(false)
        }
        drain(true)
        release()
    }

    fun release() {
        runCatching { codec.stop() }
        runCatching { codec.release() }
        runCatching { if (started) muxer.stop() }
        runCatching { muxer.release() }
    }

    private fun drain(endOfStream: Boolean) {
        while (true) {
            val oi = codec.dequeueOutputBuffer(info, if (endOfStream) 10_000 else 0)
            when {
                oi == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!endOfStream) return
                oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    track = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                    started = true
                }
                oi >= 0 -> {
                    val buf: ByteBuffer = codec.getOutputBuffer(oi)!!
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                    if (info.size > 0 && started) {
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        muxer.writeSampleData(track, buf, info)
                    }
                    codec.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }

    companion object {
        fun canUseOpus(sampleRate: Int): Boolean {
            if (Build.VERSION.SDK_INT < 29) return false
            if (sampleRate !in setOf(48_000, 24_000, 16_000, 12_000, 8_000)) return false
            val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, sampleRate, 2)
            fmt.setInteger(MediaFormat.KEY_BIT_RATE, 64_000)
            return MediaCodecList(MediaCodecList.REGULAR_CODECS).findEncoderForFormat(fmt) != null
        }
    }
}
