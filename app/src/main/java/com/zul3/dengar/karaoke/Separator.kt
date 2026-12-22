package com.zul3.dengar.karaoke

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.zul3.dengar.data.Library
import com.zul3.dengar.data.Settings
import com.zul3.dengar.download.DownloadService
import com.zul3.dengar.download.Http
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Karaoke maker that works in the cloud, so nothing heavy runs or downloads on the phone.
 *
 * Dengar sends the song to the user's own free Hugging Face Space (see karaoke-space/ in
 * the repo), which removes the singer with Demucs (MIT licence) and sends back the
 * instrumental as Opus: 64 kbps, or 160 kbps for songs saved with High quality.
 */
object Separator {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    /** songId -> progress 0..1; -1 means waiting in line. */
    private val _jobs = MutableStateFlow<Map<String, Float>>(emptyMap())
    val jobs: StateFlow<Map<String, Float>> = _jobs

    /** songId -> what is happening now, in plain words. */
    private val _stage = MutableStateFlow<Map<String, String>>(emptyMap())
    val stage: StateFlow<Map<String, String>> = _stage

    private val _pending = MutableStateFlow(0)
    val pending: StateFlow<Int> = _pending

    private val _errors = MutableStateFlow<Map<String, String>>(emptyMap())
    val errors: StateFlow<Map<String, String>> = _errors

    /** Free hardware can be slow, and a sleeping Space takes a while to wake up. */
    private val longClient = Http.client.newBuilder()
        .readTimeout(10, TimeUnit.MINUTES)
        .writeTimeout(5, TimeUnit.MINUTES)
        .build()

    fun init(ctx: Context) {
        // The old on-phone AI model is no longer used. Free its space (about 35 MB).
        File(ctx.filesDir, "models").deleteRecursively()
        File(ctx.cacheDir, "karaoke").deleteRecursively()
    }

    fun request(ctx: Context, songIds: Collection<String>) {
        if (songIds.isEmpty()) return
        if (!Settings.karaokeReady()) {
            _errors.update { m -> m + songIds.associateWith { NOT_SET_UP } }
            Toast.makeText(ctx, NOT_SET_UP, Toast.LENGTH_LONG).show()
            return
        }
        ContextCompat.startForegroundService(
            ctx,
            Intent(ctx, DownloadService::class.java)
                .putExtra(DownloadService.EXTRA_KARAOKE_IDS, songIds.toTypedArray()),
        )
    }

    const val NOT_SET_UP = "Set up the karaoke server first: tap ⋮ at the top, then Karaoke server."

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
                    mutex.withLock {
                        runCatching { process(id) }.onFailure { e ->
                            _errors.update { it + (id to (e.message ?: e.javaClass.simpleName)) }
                        }
                    }
                } finally {
                    _jobs.update { it - id }
                    _stage.update { it - id }
                    _pending.update { it - 1 }
                }
            }
        }
    }

    private fun step(id: String, progress: Float, text: String) {
        _jobs.update { it + (id to progress) }
        _stage.update { it + (id to text) }
    }

    private suspend fun process(id: String) {
        val song = Library.song(id) ?: return
        val src = Library.fileOf(song)
        if (!src.exists()) throw IOException("Song file missing")
        val space = Settings.hfSpace.value.trim()
        val token = Settings.hfToken.value.trim()
        if (space.isEmpty()) throw IOException(NOT_SET_UP)

        step(id, 0.05f, "Finding your karaoke server…")
        val host = hostOf(space, token)
        val api = apiBase(host, token)

        step(id, 0.1f, "Sending the song (the server may take a few minutes to wake up)…")
        val remotePath = upload(api, src, token)

        step(id, 0.35f, "Removing the singer online. This can take a few minutes…")
        val fileData = JSONObject().put("path", remotePath).put("meta", JSONObject().put("_type", "gradio.FileData"))
        val body = JSONObject().put("data", JSONArray().put(fileData).put(if (song.highQuality) "160" else "64"))
        val eventId = post(api, "call/karaoke", body, token).let { JSONObject(it).getString("event_id") }
        val result = waitForResult("$api/call/karaoke/$eventId", token)

        step(id, 0.9f, "Saving the karaoke version…")
        val url = result.optString("url").ifBlank { "$api/file=${result.getString("path")}" }
        val outName = "$id.karaoke.ogg"
        val part = File(Library.musicDir, "$outName.part")
        download(url, token, part)
        val final = File(Library.musicDir, outName)
        final.delete()
        if (!part.renameTo(final)) throw IOException("Could not save karaoke file")
        Library.setInstrumental(id, outName)
        com.zul3.dengar.shrink.Shrink.request()
    }

    // ---------- talking to the Space ----------

    private fun Request.Builder.auth(token: String) = apply {
        header("User-Agent", "Dengar")
        if (token.isNotEmpty()) header("Authorization", "Bearer $token")
    }

    /** "name/space" -> "https://name-space.hf.space" */
    private fun hostOf(space: String, token: String): String {
        val id = space.removePrefix("https://huggingface.co/spaces/").trim('/')
        if (id.startsWith("https://")) return id.trimEnd('/')
        runCatching {
            val req = Request.Builder().url("https://huggingface.co/api/spaces/$id/host").auth(token).build()
            Http.client.newCall(req).execute().use { r ->
                if (r.isSuccessful) JSONObject(r.body!!.string()).optString("host").takeIf { it.startsWith("https://") }
                    ?.let { return it.trimEnd('/') }
            }
        }
        val sub = id.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
        return "https://$sub.hf.space"
    }

    /** Gradio 5 and newer serve the API under /gradio_api; older versions at the root. */
    private suspend fun apiBase(host: String, token: String): String {
        val deadline = System.currentTimeMillis() + 10 * 60_000L
        var lastCode = 0
        while (System.currentTimeMillis() < deadline) {
            for (base in listOf("$host/gradio_api", host)) {
                val req = Request.Builder().url("$base/info").auth(token).build()
                val code = runCatching { Http.client.newCall(req).execute().use { it.code } }.getOrDefault(0)
                if (code == 200) return base
                if (code == 401 || code == 403) throw IOException("The karaoke server refused the key. Check the token in Karaoke server.")
                lastCode = code
            }
            delay(15_000) // Space is asleep or still building
        }
        throw IOException(
            if (lastCode == 404) "Karaoke server not found. Check the Space name in Karaoke server."
            else "The karaoke server didn't wake up in 10 minutes. Open the Space page to see if it has an error."
        )
    }

    private fun upload(api: String, file: File, token: String): String {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("files", file.name, file.asRequestBody("application/octet-stream".toMediaType()))
            .build()
        val req = Request.Builder().url("$api/upload").post(body).auth(token).build()
        longClient.newCall(req).execute().use { r ->
            val text = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw IOException("Upload to the karaoke server failed (HTTP ${r.code})")
            return JSONArray(text).getString(0)
        }
    }

    private fun post(api: String, path: String, json: JSONObject, token: String): String {
        val req = Request.Builder().url("$api/$path")
            .post(json.toString().toRequestBody("application/json".toMediaType()))
            .auth(token).build()
        longClient.newCall(req).execute().use { r ->
            val text = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw IOException("The karaoke server said no (HTTP ${r.code})")
            return text
        }
    }

    /** Reads the server's event stream until the karaoke file is ready. */
    private fun waitForResult(url: String, token: String): JSONObject {
        val req = Request.Builder().url(url).header("Accept", "text/event-stream").auth(token).build()
        longClient.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("The karaoke server stopped answering (HTTP ${r.code})")
            val source = r.body!!.source()
            var event = ""
            while (true) {
                val line = source.readUtf8Line() ?: break
                when {
                    line.startsWith("event:") -> event = line.substringAfter(":").trim()
                    line.startsWith("data:") -> {
                        val data = line.substringAfter(":").trim()
                        when (event) {
                            "complete" -> {
                                val arr = JSONArray(data)
                                return arr.optJSONObject(0) ?: throw IOException("The karaoke server sent back nothing")
                            }
                            "error" -> throw IOException(friendlyError(data))
                        }
                    }
                }
            }
        }
        throw IOException("The karaoke server closed the connection early. Try again.")
    }

    private fun friendlyError(data: String): String {
        val msg = runCatching { JSONObject(data).optString("error") }.getOrNull()
            ?: data.trim('"').takeIf { it.isNotBlank() && it != "null" }
            ?: "unknown error"
        return when {
            msg.contains("quota", ignoreCase = true) ->
                "Today's free GPU time on Hugging Face is used up. Try again tomorrow."
            else -> "The karaoke server hit an error: $msg"
        }
    }

    private fun download(url: String, token: String, dest: File) {
        val req = Request.Builder().url(url).auth(token).build()
        longClient.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Couldn't get the karaoke file (HTTP ${r.code})")
            r.body!!.byteStream().use { input -> dest.outputStream().use { input.copyTo(it) } }
        }
        if (dest.length() < 1024) {
            dest.delete()
            throw IOException("The karaoke file came back empty")
        }
    }
}
