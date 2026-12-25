package com.zul3.dengar.download

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.zul3.dengar.data.Library
import com.zul3.dengar.data.Song
import com.zul3.dengar.karaoke.Separator
import com.zul3.dengar.lyrics.LyricsRepo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.Image
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class DlStatus { Queued, Working, Done, Skipped, Failed }

data class DlItem(
    val key: String,
    val url: String,
    val title: String,
    val playlistId: String?,
    val highQuality: Boolean = false,
    val status: DlStatus = DlStatus.Queued,
    val progress: Float = 0f,
    /** Short text shown on the row. */
    val note: String? = null,
    /** Full error text, shown when a failed row is tapped. */
    val error: String? = null,
    /** From the playlist listing, used to find another copy of the song when YouTube refuses this one. */
    val artist: String = "",
    val durationSec: Long = -1,
)

/** A link waiting its turn. Kept on disk so the line survives the app being closed. */
data class QueuedLink(
    val url: String,
    val highQuality: Boolean,
    /** For a single song: the playlist it goes into. Null means Standalone. */
    val playlistId: String? = null,
    val playlistName: String? = null,
)

object Downloads {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    private val _items = MutableStateFlow<List<DlItem>>(emptyList())
    val items: StateFlow<List<DlItem>> = _items

    /** Links still being worked on. The download service stays alive while this is above 0. */
    private val _pending = MutableStateFlow(0)
    val pending: StateFlow<Int> = _pending

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    /**
     * Links in line, oldest first. The first one is being downloaded. A new link joins the
     * end, so a playlist that is downloading always finishes before the next link starts.
     */
    private val _queue = MutableStateFlow<List<QueuedLink>>(emptyList())
    val queue: StateFlow<List<QueuedLink>> = _queue
    private var queueFile: File? = null
    private val lock = Any()
    private var running = false

    fun init(ctx: Context) {
        val f = File(ctx.filesDir, "download_queue.json")
        queueFile = f
        _queue.value = runCatching {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                QueuedLink(
                    o.getString("url"), o.optBoolean("hq", false),
                    o.optString("plId").ifBlank { null }, o.optString("plName").ifBlank { null },
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun saveQueue() {
        val f = queueFile ?: return
        runCatching {
            val arr = JSONArray()
            _queue.value.forEach {
                arr.put(
                    JSONObject().put("url", it.url).put("hq", it.highQuality)
                        .put("plId", it.playlistId ?: "").put("plName", it.playlistName ?: "")
                )
            }
            f.writeText(arr.toString())
        }
    }

    /** Carries on with links left in line when the app was closed or stopped by the phone. */
    fun resumeIfNeeded(ctx: Context) {
        if (_queue.value.isEmpty() || running) return
        runCatching {
            ContextCompat.startForegroundService(
                ctx, Intent(ctx, DownloadService::class.java).putExtra(DownloadService.EXTRA_RESUME, true)
            )
        }
    }

    fun start(ctx: Context, link: String, highQuality: Boolean = false, playlistId: String? = null, playlistName: String? = null) {
        val url = YouTube.extractUrl(link) ?: link.trim()
        ContextCompat.startForegroundService(
            ctx, Intent(ctx, DownloadService::class.java)
                .putExtra(DownloadService.EXTRA_URL, url)
                .putExtra(DownloadService.EXTRA_HQ, highQuality)
                .putExtra(DownloadService.EXTRA_PL_ID, playlistId)
                .putExtra(DownloadService.EXTRA_PL_NAME, playlistName)
        )
    }

    /** Tries every failed item again, with fresh links from YouTube. */
    fun retryFailed(ctx: Context) {
        ContextCompat.startForegroundService(
            ctx, Intent(ctx, DownloadService::class.java).putExtra(DownloadService.EXTRA_RETRY, true)
        )
    }

    internal fun enqueue(url: String, highQuality: Boolean = false, playlistId: String? = null, playlistName: String? = null) {
        // A new link starts a fresh list once everything before it has finished, so counts stay per batch.
        if (_pending.value == 0 && _queue.value.isEmpty()) clearFinished()
        synchronized(lock) {
            _queue.update { it + QueuedLink(url, highQuality, playlistId, playlistName) }
            saveQueue()
        }
        runQueue()
    }

    internal fun resumeQueue() = runQueue()

    /** One worker takes links from the front of the line, one at a time, until it is empty. */
    private fun runQueue() {
        synchronized(lock) {
            if (running || _queue.value.isEmpty()) return
            running = true
        }
        _pending.update { it + 1 }
        scope.launch {
            try {
                while (true) {
                    val next = synchronized(lock) {
                        _queue.value.firstOrNull().also { if (it == null) running = false }
                    } ?: break
                    try {
                        mutex.withLock { process(next.url, next.highQuality, next.playlistId, next.playlistName) }
                    } finally {
                        synchronized(lock) {
                            val q = _queue.value
                            val i = q.indexOf(next)
                            if (i >= 0) _queue.value = q.toMutableList().apply { removeAt(i) }
                            saveQueue()
                        }
                    }
                }
            } catch (t: Throwable) {
                synchronized(lock) { running = false }
                throw t
            } finally {
                _pending.update { it - 1 }
            }
        }
    }

    internal fun enqueueRetry() {
        val failed = _items.value.filter { it.status == DlStatus.Failed }
        if (failed.isEmpty()) return
        failed.forEach { f -> set(f.key) { it.copy(status = DlStatus.Queued, note = null, error = null, progress = 0f) } }
        _pending.update { it + 1 }
        scope.launch {
            try {
                mutex.withLock { failed.forEach { downloadOne(it) } }
            } finally {
                _pending.update { it - 1 }
            }
        }
    }

    fun clearFinished() {
        _items.update { list -> list.filter { it.status == DlStatus.Queued || it.status == DlStatus.Working } }
        _message.value = null
    }

    private fun set(key: String, change: (DlItem) -> DlItem) {
        _items.update { list -> list.map { if (it.key == key) change(it) else it } }
    }

    private fun process(url: String, hq: Boolean, playlistId: String? = null, playlistName: String? = null) {
        try {
            if (YouTube.isPlaylist(url)) {
                _message.value = "Reading playlist…"
                val pl = YouTube.playlist(url)
                Library.upsertPlaylist(pl.id, pl.name, url)
                val newItems = pl.items.map {
                    DlItem(
                        UUID.randomUUID().toString(), it.url, it.name ?: it.url, pl.id, hq,
                        artist = (it.uploaderName ?: "").removeSuffix(" - Topic"),
                        durationSec = it.duration,
                    )
                }
                _items.update { it + newItems }
                _message.value = "Playlist \"${pl.name}\": ${newItems.size} songs"
                newItems.forEach { downloadOne(it) }
            } else if (YouTube.isMixOnly(url)) {
                _message.value = "That link is an endless YouTube Mix, not a fixed playlist. " +
                    "Share a song, or a playlist you saved."
            } else {
                // Songs not from a playlist go into the Standalone playlist, or the one asked for.
                val target = if (playlistId != null) {
                    Library.upsertPlaylist(playlistId, playlistName ?: playlistId, null)
                    playlistId
                } else {
                    Library.ensureStandalone()
                    Library.STANDALONE_ID
                }
                val item = DlItem(UUID.randomUUID().toString(), url, "Reading link…", target, hq)
                _items.update { it + item }
                downloadOne(item)
            }
        } catch (e: Exception) {
            _message.value = "Couldn't read that link. ${e.message ?: ""}".trim()
        }
    }

    /**
     * Downloads one song. When YouTube refuses the download (HTTP 403), it asks again for
     * fresh links up to 3 times, switching between Opus and AAC. When YouTube won't play
     * the video at all (often official music videos), it looks for the same song on
     * YouTube Music, with a length within 10 seconds, and saves that instead.
     */
    private fun downloadOne(item: DlItem) {
        set(item.key) { it.copy(status = DlStatus.Working, progress = 0f, note = null, error = null) }
        // Songs already on the phone are skipped without asking YouTube, so a resumed playlist
        // gets back quickly to where it stopped.
        videoId(item.url)?.let { id ->
            val existing = Library.song(id)
            if (existing != null && Library.fileOf(existing).exists() && !(item.highQuality && !existing.highQuality)) {
                Library.addToPlaylist(item.playlistId, id)
                set(item.key) {
                    it.copy(title = existing.title, status = DlStatus.Skipped, progress = 1f, note = "Already on your phone")
                }
                return
            }
        }
        var lastError: Exception? = null
        var info: StreamInfo? = null
        for (attempt in 0 until 3) {
            try {
                info = StreamInfo.getInfo(item.url)
                if (saveFrom(item, info, preferAac = attempt == 1, note = null)) return
                return
            } catch (e: Exception) {
                lastError = e
                if (!isRetryable(e)) break
                set(item.key) { it.copy(note = "Retrying (${attempt + 1})…", progress = 0f) }
                Thread.sleep(1500L * (attempt + 1))
            }
        }
        // Second route: the same song on YouTube Music.
        val title = info?.name ?: item.title
        val artist = info?.uploaderName?.removeSuffix(" - Topic") ?: item.artist
        val duration = info?.duration ?: item.durationSec
        try {
            set(item.key) { it.copy(note = "Trying YouTube Music…", progress = 0f) }
            val alt = YouTube.findMusicCopy(title, artist, duration)
            if (alt != null) {
                val altInfo = StreamInfo.getInfo(alt)
                saveFrom(item, altInfo, preferAac = false, note = "YouTube Music copy")
                return
            }
        } catch (e: Exception) {
            if (lastError == null) lastError = e
        }
        val e = lastError ?: java.io.IOException("Unknown error")
        set(item.key) {
            it.copy(
                status = DlStatus.Failed,
                note = friendly(e),
                error = "${friendly(e)}\n\nTried 3 times with fresh links, then looked for a YouTube Music copy.\n\n" +
                    "Details: ${e.javaClass.simpleName}: ${e.message ?: ""}",
            )
        }
    }

    private val idRe = Regex("""(?:[?&]v=|youtu\.be/|/shorts/)([A-Za-z0-9_-]{11})""")
    private fun videoId(url: String): String? = idRe.find(url)?.groupValues?.get(1)

    private fun isRetryable(e: Exception): Boolean {
        val m = e.message ?: ""
        return e is java.io.IOException && !m.contains("No downloadable audio") ||
            m.contains("HTTP 403") || m.contains("HTTP 5")
    }

    /** Plain words for the errors YouTube gives. */
    fun friendly(e: Exception): String {
        val m = (e.message ?: "")
        val name = e.javaClass.simpleName
        return when {
            name.contains("GeographicRestriction") -> "Blocked in your country"
            name.contains("AgeRestricted") -> "Age-restricted video"
            name.contains("Private") -> "Private video"
            name.contains("Paid") || name.contains("Premium") -> "Needs YouTube Premium or payment"
            m.contains("UNPLAYABLE") || m.contains("not available", ignoreCase = true) -> "YouTube won't share this video"
            m.contains("LOGIN_REQUIRED") || m.contains("Sign in", ignoreCase = true) -> "YouTube wants a sign-in"
            m.contains("HTTP 403") -> "YouTube refused the download"
            name.contains("ReCaptcha") || m.contains("HTTP 429") -> "YouTube is limiting requests, try later"
            e is java.net.UnknownHostException || e is java.net.SocketTimeoutException -> "No internet connection"
            else -> m.ifBlank { name }
        }
    }

    /** Saves the song from [info]. Returns true when done. Throws on failure. */
    private fun saveFrom(item: DlItem, info: StreamInfo, preferAac: Boolean, note: String?): Boolean {
        val id = info.id
        val title = info.name ?: item.title
        set(item.key) { it.copy(title = title) }

        val existing = Library.song(id)
        // A small copy is replaced when the same song is added again with High quality ticked.
        val upgrade = existing != null && item.highQuality && !existing.highQuality
        if (existing != null && Library.fileOf(existing).exists() && !upgrade) {
            Library.addToPlaylist(item.playlistId, id)
            set(item.key) { it.copy(status = DlStatus.Skipped, progress = 1f, note = "Already on your phone") }
            return true
        }

        val stream = YouTube.pickAudio(info, item.highQuality, preferAac)
        val file = File(Library.musicDir, "$id.${YouTube.extensionFor(stream)}")
        var lastUpdate = 0L
        YouTube.download(stream.content, file) { done, total ->
            val now = System.currentTimeMillis()
            if (total > 0 && now - lastUpdate > 250) {
                lastUpdate = now
                set(item.key) { it.copy(progress = done.toFloat() / total) }
            }
        }

        val thumbName = pickThumb(info.thumbnails)?.let { thumbUrl ->
            runCatching {
                val f = File(Library.thumbDir, "$id.jpg")
                YouTube.downloadSmall(thumbUrl, f)
                if (f.exists() && f.length() > 0) f.name else null
            }.getOrNull()
        }

        val song = Song(
            id = id,
            title = title,
            artist = (info.uploaderName ?: "").removeSuffix(" - Topic"),
            durationSec = info.duration,
            fileName = file.name,
            thumbFile = thumbName,
            sourceUrl = info.url,
            sizeBytes = file.length(),
            addedAt = existing?.addedAt ?: System.currentTimeMillis(),
            highQuality = item.highQuality,
            // High quality ticked keeps the song at full size; every other song is made small.
            keepFull = item.highQuality,
        )
        if (existing != null) {
            // Drop the old small file and its small karaoke copy.
            if (existing.fileName != song.fileName) Library.fileOf(existing).delete()
            Library.instrumentalOf(existing)?.delete()
        }
        Library.addSong(song, item.playlistId)
        com.zul3.dengar.shrink.Shrink.request()
        val size = "%.1f MB".format(file.length() / 1_048_576.0)
        set(item.key) {
            it.copy(status = DlStatus.Done, progress = 1f, note = if (note != null) "$size, $note" else size)
        }
        scope.launch { runCatching { LyricsRepo.load(song) } }
        // Remake the karaoke copy in high quality only if the old small song had one.
        if (existing?.instrumentalFile != null) Separator.enqueue(listOf(id))
        return true
    }

    private fun pickThumb(images: List<Image>?): String? {
        if (images.isNullOrEmpty()) return null
        val sized = images.filter { it.height in 150..400 }
        return (sized.minByOrNull { it.height } ?: images.last()).url
    }
}
