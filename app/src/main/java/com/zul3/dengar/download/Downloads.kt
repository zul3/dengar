package com.zul3.dengar.download

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.zul3.dengar.data.Library
import com.zul3.dengar.data.Settings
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
    val note: String? = null,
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

    fun start(ctx: Context, link: String, highQuality: Boolean = false) {
        val url = YouTube.extractUrl(link) ?: link.trim()
        ContextCompat.startForegroundService(
            ctx, Intent(ctx, DownloadService::class.java)
                .putExtra(DownloadService.EXTRA_URL, url)
                .putExtra(DownloadService.EXTRA_HQ, highQuality)
        )
    }

    internal fun enqueue(url: String, highQuality: Boolean = false) {
        _pending.update { it + 1 }
        scope.launch {
            try {
                mutex.withLock { process(url, highQuality) }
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

    private fun process(url: String, hq: Boolean) {
        try {
            if (YouTube.isPlaylist(url)) {
                _message.value = "Reading playlist…"
                val pl = YouTube.playlist(url)
                Library.upsertPlaylist(pl.id, pl.name, url)
                val newItems = pl.items.map {
                    DlItem(UUID.randomUUID().toString(), it.url, it.name ?: it.url, pl.id, hq)
                }
                _items.update { it + newItems }
                _message.value = "Playlist \"${pl.name}\": ${newItems.size} songs"
                newItems.forEach { downloadOne(it) }
            } else {
                val item = DlItem(UUID.randomUUID().toString(), url, "Reading link…", null, hq)
                _items.update { it + item }
                downloadOne(item)
            }
        } catch (e: Exception) {
            _message.value = "Couldn't read that link. ${e.message ?: ""}".trim()
        }
    }

    private fun downloadOne(item: DlItem) {
        set(item.key) { it.copy(status = DlStatus.Working, progress = 0f) }
        try {
            val info = StreamInfo.getInfo(item.url)
            val id = info.id
            val title = info.name ?: item.title
            set(item.key) { it.copy(title = title) }

            val existing = Library.song(id)
            // A small copy is replaced when the same song is added again with High quality ticked.
            val upgrade = existing != null && item.highQuality && !existing.highQuality
            if (existing != null && Library.fileOf(existing).exists() && !upgrade) {
                Library.addToPlaylist(item.playlistId, id)
                set(item.key) { it.copy(status = DlStatus.Skipped, progress = 1f, note = "Already on your phone") }
                return
            }

            val stream = YouTube.pickAudio(info, item.highQuality)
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
                sourceUrl = item.url,
                sizeBytes = file.length(),
                addedAt = existing?.addedAt ?: System.currentTimeMillis(),
                highQuality = item.highQuality,
            )
            if (existing != null) {
                // Drop the old small file and its small karaoke copy.
                if (existing.fileName != song.fileName) Library.fileOf(existing).delete()
                Library.instrumentalOf(existing)?.delete()
            }
            Library.addSong(song, item.playlistId)
            set(item.key) {
                it.copy(status = DlStatus.Done, progress = 1f, note = "%.1f MB".format(file.length() / 1_048_576.0))
            }
            scope.launch { runCatching { LyricsRepo.load(song) } }
            // Remake the karaoke copy in high quality if the old small song had one.
            val hadKaraoke = existing?.instrumentalFile != null
            if (Settings.autoKaraoke.value || hadKaraoke) Separator.enqueue(listOf(id))
        } catch (e: Exception) {
            set(item.key) { it.copy(status = DlStatus.Failed, note = e.message ?: e.javaClass.simpleName) }
        }
    }

    private fun pickThumb(images: List<Image>?): String? {
        if (images.isNullOrEmpty()) return null
        val sized = images.filter { it.height in 150..400 }
        return (sized.minByOrNull { it.height } ?: images.last()).url
    }
}
