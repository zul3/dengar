package com.zul3.dengar.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.zul3.dengar.data.Library
import com.zul3.dengar.data.Song

/** The screen's handle on the background player. */
class PlayerConnection {
    var controller by mutableStateOf<MediaController?>(null); private set
    var currentId by mutableStateOf<String?>(null); private set
    var isPlaying by mutableStateOf(false); private set
    var durationMs by mutableLongStateOf(0L); private set
    var hasNext by mutableStateOf(false); private set
    var hasPrevious by mutableStateOf(false); private set

    private var future: ListenableFuture<MediaController>? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = sync(player)
    }

    fun connect(ctx: Context) {
        if (future != null) return
        val token = SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))
        val f = MediaController.Builder(ctx, token).buildAsync()
        future = f
        f.addListener({
            runCatching { f.get() }.getOrNull()?.let { c ->
                c.addListener(listener)
                controller = c
                sync(c)
            }
        }, ContextCompat.getMainExecutor(ctx))
    }

    fun disconnect() {
        controller?.removeListener(listener)
        future?.let { MediaController.releaseFuture(it) }
        future = null
        controller = null
    }

    private fun sync(p: Player) {
        currentId = p.currentMediaItem?.mediaId
        isPlaying = p.isPlaying
        durationMs = p.duration.coerceAtLeast(0L)
        hasNext = p.hasNextMediaItem()
        hasPrevious = p.hasPreviousMediaItem()
    }

    fun position(): Long = controller?.currentPosition ?: 0L

    fun play(queue: List<Song>, startIndex: Int) {
        val c = controller ?: return
        val items = queue.map { song ->
            MediaItem.Builder()
                .setMediaId(song.id)
                .setUri(Uri.fromFile(Library.fileOf(song)))
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(song.title)
                        .setArtist(song.artist)
                        .setArtworkUri(Library.thumbOf(song)?.let { Uri.fromFile(it) })
                        .build()
                )
                .build()
        }
        c.setMediaItems(items, startIndex.coerceIn(0, items.lastIndex.coerceAtLeast(0)), 0L)
        c.prepare()
        c.play()
    }

    fun toggle() {
        val c = controller ?: return
        if (c.isPlaying) c.pause() else c.play()
    }

    fun next() = controller?.seekToNextMediaItem()
    fun previous() = controller?.seekToPrevious()
    fun seekTo(ms: Long) = controller?.seekTo(ms)

    /** Stops playback if any of these songs is queued, since their files are about to be deleted. */
    fun forget(ids: Set<String>) {
        val c = controller ?: return
        for (i in c.mediaItemCount - 1 downTo 0) {
            if (c.getMediaItemAt(i).mediaId in ids) c.removeMediaItem(i)
        }
    }
}
