package com.zul3.dengar.karaoke

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.zul3.dengar.data.Library
import com.zul3.dengar.download.DownloadService
import com.zul3.dengar.download.Http
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.channels.FileChannel
import java.security.MessageDigest
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * AI vocal remover for karaoke.
 *
 * Model: Deezer Spleeter "2stems" (MIT licence, github.com/deezer/spleeter), as the ONNX
 * export made by the sherpa-onnx project (Apache 2.0, github.com/k2-fsa/sherpa-onnx), fp16.
 * The model files (about 35 MB) download once, the first time you make a karaoke version.
 * Each song is processed once. The instrumental is saved as Opus: 64 kbps for small songs,
 * 160 kbps for songs downloaded with High quality.
 */
object Separator {
    private const val MODEL_URL =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/source-separation-models/sherpa-onnx-spleeter-2stems-fp16.tar.bz2"
    private const val MODEL_SHA256 = "d54561979bd2e08a51e7dbd99ac36bb47564e089eefd403636dbca93e811bba2"
    private const val VOCALS = "vocals.fp16.onnx"
    private const val ACCOMP = "accompaniment.fp16.onnx"

    private const val NFFT = 4096
    private const val HOP = 1024
    private const val BINS = NFFT / 2 + 1
    private const val FB = 1024          // frequency bins the model sees (up to ~11 kHz)
    private const val T = 512            // frames per model run (~11 s)
    private const val PAD = NFFT
    private const val OLA_NORM = 1.5f    // sum of squared periodic Hann windows at 75% overlap

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()
    private lateinit var modelDir: File
    private lateinit var workDir: File

    /** songId -> progress 0..1; -1 means waiting in line. */
    private val _jobs = MutableStateFlow<Map<String, Float>>(emptyMap())
    val jobs: StateFlow<Map<String, Float>> = _jobs

    private val _pending = MutableStateFlow(0)
    val pending: StateFlow<Int> = _pending

    /** Set while the AI model downloads (0..1). */
    private val _modelProgress = MutableStateFlow<Float?>(null)
    val modelProgress: StateFlow<Float?> = _modelProgress

    private val _errors = MutableStateFlow<Map<String, String>>(emptyMap())
    val errors: StateFlow<Map<String, String>> = _errors

    fun init(ctx: Context) {
        modelDir = File(ctx.filesDir, "models/spleeter2").apply { mkdirs() }
        workDir = File(ctx.cacheDir, "karaoke").apply { mkdirs() }
    }

    fun modelReady() = File(modelDir, VOCALS).exists() && File(modelDir, ACCOMP).exists()

    fun request(ctx: Context, songIds: Collection<String>) {
        if (songIds.isEmpty()) return
        ContextCompat.startForegroundService(
            ctx,
            Intent(ctx, DownloadService::class.java)
                .putExtra(DownloadService.EXTRA_KARAOKE_IDS, songIds.toTypedArray()),
        )
    }

    /** Call only from inside the running work service (or code it started). */
    internal fun enqueue(songIds: Collection<String>) {
        val fresh = songIds.filter { it !in _jobs.value && Library.song(it)?.instrumentalFile == null }
        if (fresh.isEmpty()) return
        _jobs.update { m -> m + fresh.associateWith { -1f } }
        _errors.update { it - fresh.toSet() }
        _pending.update { it + fresh.size }
        fresh.forEach { id ->
            scope.launch {
                try {
                    mutex.withLock { runCatching { process(id) }.onFailure { e ->
                        _errors.update { it + (id to (e.message ?: e.javaClass.simpleName)) }
                    } }
                } finally {
                    _jobs.update { it - id }
                    _pending.update { it - 1 }
                    if (_pending.value == 0) closeSessions()
                }
            }
        }
    }

    // ---------- model ----------

    private var env: OrtEnvironment? = null
    private var vocals: OrtSession? = null
    private var accomp: OrtSession? = null

    private fun sessions(): Pair<OrtSession, OrtSession> {
        if (!modelReady()) downloadModel()
        val e = env ?: OrtEnvironment.getEnvironment().also { env = it }
        if (vocals == null || accomp == null) {
            val opts = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(1, 4))
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            }
            vocals = e.createSession(File(modelDir, VOCALS).path, opts)
            accomp = e.createSession(File(modelDir, ACCOMP).path, opts)
        }
        return vocals!! to accomp!!
    }

    private fun closeSessions() {
        runCatching { vocals?.close() }
        runCatching { accomp?.close() }
        vocals = null
        accomp = null
    }

    private fun downloadModel() {
        _modelProgress.value = 0f
        try {
            val tar = File(workDir, "model.tar.bz2")
            val req = Request.Builder().url(MODEL_URL).header("User-Agent", Http.USER_AGENT).build()
            val digest = MessageDigest.getInstance("SHA-256")
            Http.client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) throw IOException("Model download failed (HTTP ${r.code})")
                val body = r.body ?: throw IOException("Empty model download")
                val total = body.contentLength()
                var done = 0L
                body.byteStream().use { input ->
                    tar.outputStream().use { out ->
                        val buf = ByteArray(1 shl 16)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            digest.update(buf, 0, n)
                            done += n
                            if (total > 0) _modelProgress.value = done.toFloat() / total
                        }
                    }
                }
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            if (hash != MODEL_SHA256) {
                tar.delete()
                throw IOException("Model file check failed, please try again")
            }
            TarArchiveInputStream(BZip2CompressorInputStream(tar.inputStream().buffered())).use { t ->
                while (true) {
                    val entry = t.nextEntry ?: break
                    val name = File(entry.name).name
                    if (!entry.isDirectory && (name == VOCALS || name == ACCOMP)) {
                        val part = File(modelDir, "$name.part")
                        part.outputStream().use { t.copyTo(it) }
                        part.renameTo(File(modelDir, name))
                    }
                }
            }
            tar.delete()
            if (!modelReady()) throw IOException("Model files missing after download")
        } finally {
            _modelProgress.value = null
        }
    }

    // ---------- processing ----------

    private fun setProgress(id: String, p: Float) = _jobs.update { it + (id to p.coerceIn(0f, 1f)) }

    private fun process(id: String) {
        val song = Library.song(id) ?: return
        val src = Library.fileOf(song)
        if (!src.exists()) throw IOException("Song file missing")
        setProgress(id, 0f)
        val (voc, acc) = sessions()

        val pcm = File(workDir, "$id.pcm")
        val info = decodeToPcm(src, pcm) { setProgress(id, it * 0.1f) }
        val opus = PcmEncoder.canUseOpus(info.sampleRate)
        val outName = "$id.karaoke.${if (opus) "ogg" else "m4a"}"
        val outFile = File(Library.musicDir, "$outName.part")
        val encoder = PcmEncoder(outFile, info.sampleRate, opus, song.highQuality)
        var ok = false
        try {
            RandomAccessFile(pcm, "r").use { raf ->
                val map = raf.channel.map(FileChannel.MapMode.READ_ONLY, 0, raf.length())
                val input = map.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                separate(input, info.frames, voc, acc, encoder) { setProgress(id, 0.1f + it * 0.9f) }
            }
            encoder.finish()
            ok = true
        } finally {
            if (!ok) encoder.release()
            pcm.delete()
        }
        val final = File(Library.musicDir, outName)
        final.delete()
        if (!outFile.renameTo(final)) throw IOException("Could not save karaoke file")
        Library.setInstrumental(id, outName)
    }

    private val window = FloatArray(NFFT) { (0.5 - 0.5 * cos(2 * PI * it / NFFT)).toFloat() }

    private fun separate(
        input: java.nio.ShortBuffer,
        frames: Long,
        voc: OrtSession,
        acc: OrtSession,
        encoder: PcmEncoder,
        onProgress: (Float) -> Unit,
    ) {
        val n = frames
        val totalFrames = ((n + PAD + HOP - 1) / HOP).toInt()
        val segments = (totalFrames + T - 1) / T
        val fft = Fft(NFFT)
        val e = env!!

        val specRe = Array(2) { FloatArray(T * BINS) }
        val specIm = Array(2) { FloatArray(T * BINS) }
        val mag = FloatArray(2 * T * FB)
        val re = FloatArray(NFFT)
        val im = FloatArray(NFFT)
        val accBuf = Array(2) { FloatArray(T * HOP + NFFT) }
        val outShorts = ShortArray(T * HOP * 2)
        val shape = longArrayOf(2, 1, T.toLong(), FB.toLong())

        fun sample(ch: Int, p: Long): Float {
            val i = p - PAD
            return if (i in 0 until n) input.get((i * 2 + ch).toInt()) / 32768f else 0f
        }

        for (s in 0 until segments) {
            val f0 = s * T
            val f1 = minOf(totalFrames, f0 + T)
            java.util.Arrays.fill(mag, 0f)

            // Forward STFT for this segment.
            for (ch in 0..1) {
                for (f in f0 until f1) {
                    val start = f.toLong() * HOP
                    for (k in 0 until NFFT) {
                        re[k] = sample(ch, start + k) * window[k]
                        im[k] = 0f
                    }
                    fft.transform(re, im, inverse = false)
                    val t = f - f0
                    System.arraycopy(re, 0, specRe[ch], t * BINS, BINS)
                    System.arraycopy(im, 0, specIm[ch], t * BINS, BINS)
                    val mBase = (ch * T + t) * FB
                    for (k in 0 until FB) mag[mBase + k] = sqrt(re[k] * re[k] + im[k] * im[k])
                }
            }

            // Run both Spleeter networks on the magnitude spectrogram.
            val (vOut, aOut) = OnnxTensor.createTensor(e, FloatBuffer.wrap(mag), shape).use { x ->
                val v = voc.run(mapOf("x" to x)).use { r -> (r.get(0) as OnnxTensor).floatBuffer.toArray() }
                val a = acc.run(mapOf("x" to x)).use { r -> (r.get(0) as OnnxTensor).floatBuffer.toArray() }
                v to a
            }

            // Soft mask (Wiener-style) for the accompaniment, then inverse STFT with overlap-add.
            for (ch in 0..1) {
                val ob = accBuf[ch]
                for (f in f0 until f1) {
                    val t = f - f0
                    val mBase = (ch * T + t) * FB
                    val sBase = t * BINS
                    var maskSum = 0f
                    for (k in 0 until FB) {
                        val v = vOut[mBase + k]
                        val a = aOut[mBase + k]
                        val m = (a * a + 5e-11f) / (v * v + a * a + 1e-10f)
                        maskSum += m
                        re[k] = specRe[ch][sBase + k] * m
                        im[k] = specIm[ch][sBase + k] * m
                    }
                    val highMask = maskSum / FB
                    for (k in FB until BINS) {
                        re[k] = specRe[ch][sBase + k] * highMask
                        im[k] = specIm[ch][sBase + k] * highMask
                    }
                    for (k in 1 until NFFT / 2) {
                        re[NFFT - k] = re[k]
                        im[NFFT - k] = -im[k]
                    }
                    im[0] = 0f; im[NFFT / 2] = 0f
                    fft.transform(re, im, inverse = true)
                    val o = t * HOP
                    for (k in 0 until NFFT) ob[o + k] += re[k] / NFFT * window[k]
                }
            }

            // Samples before the next segment's first frame are final: send them to the encoder.
            val base = f0.toLong() * HOP
            val from = maxOf(base, PAD.toLong())
            val to = minOf(base + T * HOP, n + PAD)
            var count = 0
            var p = from
            while (p < to) {
                val idx = (p - base).toInt()
                for (ch in 0..1) {
                    val v = (accBuf[ch][idx] / OLA_NORM * 32767f).coerceIn(-32768f, 32767f)
                    outShorts[count++] = v.toInt().toShort()
                }
                p++
            }
            if (count > 0) encoder.write(outShorts, count)
            for (ch in 0..1) {
                val ob = accBuf[ch]
                System.arraycopy(ob, T * HOP, ob, 0, NFFT)
                java.util.Arrays.fill(ob, NFFT, ob.size, 0f)
            }
            onProgress((s + 1).toFloat() / segments)
        }
    }

    private fun FloatBuffer.toArray(): FloatArray {
        rewind()
        return FloatArray(remaining()).also { get(it) }
    }
}
