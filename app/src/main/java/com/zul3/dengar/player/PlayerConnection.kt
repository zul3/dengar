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
import com.zul3.dengar.data.Settings
import com.zul3.dengar.data.Song

/** The screen's handle on the background player. */
class PlayerConnection {
    var controller by mutableStateOf<MediaController?>(null); private set
    var currentId by mutableStateOf<String?>(null); private set
    var isPlaying by mutableStateOf(false); private set
    var durationMs by mutableLongStateOf(0L); private set
    var hasNext by mutableStateOf(false); private set
    var hasPrevious by mutableStateOf(false); private set
    var repeatMode by mutableStateOf(Player.REPEAT_MODE_OFF); private set
    var shuffle by mutableStateOf(false); private set

    private var future: ListenableFuture<MediaController>? = null

    companion object {
        const val INST = "inst:"
        /** Media id prefix for a song streamed online to listen before downloading. */
        const val PREVIEW = "preview:"
    }

    /** Plays a song online, without saving it. Used to listen before downloading. */
    fun playPreview(id: String, streamUrl: String, title: String, artist: String, thumb: String?) {
        val c = controller ?: return
        val item = MediaItem.Builder()
            .setMediaId(PREVIEW + id)
            .setUri(Uri.parse(streamUrl))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist("$artist · Preview")
                    .setArtworkUri(thumb?.let { Uri.parse(it) })
                    .build()
            )
            .build()
        c.setMediaItem(item)
        c.prepare()
        c.play()
    }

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
        currentId = p.currentMediaItem?.mediaId?.removePrefix(INST)
        isPlaying = p.isPlaying
        durationMs = p.duration.coerceAtLeast(0L)
        hasNext = p.hasNextMediaItem()
        hasPrevious = p.hasPreviousMediaItem()
        repeatMode = p.repeatMode
        shuffle = p.shuffleModeEnabled
    }

    fun position(): Long = controller?.currentPosition ?: 0L

    private fun itemFor(song: Song, karaoke: Boolean): MediaItem {
        val inst = if (karaoke) Library.instrumentalOf(song) else null
        return MediaItem.Builder()
            .setMediaId(if (inst != null) INST + song.id else song.id)
            .setUri(Uri.fromFile(inst ?: Library.fileOf(song)))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(song.title)
                    .setArtist(if (inst != null) "${song.artist} · Karaoke" else song.artist)
                    .setArtworkUri(Library.thumbOf(song)?.let { Uri.fromFile(it) })
                    .build()
            )
            .build()
    }

    fun play(queue: List<Song>, startIndex: Int) {
        val c = controller ?: return
        val items = queue.map { itemFor(it, Karaoke.enabled) }
        c.setMediaItems(items, startIndex.coerceIn(0, items.lastIndex.coerceAtLeast(0)), 0L)
        c.prepare()
        c.play()
    }

    /**
     * Turns karaoke on or off. Songs with an AI minus-one file switch to it, keeping
     * the same spot in the song. Others use the live vocal cut.
     */
    fun setKaraoke(on: Boolean) {
        Karaoke.set(on)
        val c = controller ?: return
        val cur = c.currentMediaItemIndex
        val pos = c.currentPosition
        for (i in 0 until c.mediaItemCount) {
            val item = c.getMediaItemAt(i)
            val song = Library.song(item.mediaId.removePrefix(INST)) ?: continue
            val wanted = itemFor(song, on)
            if (wanted.mediaId != item.mediaId) {
                c.replaceMediaItem(i, wanted)
                if (i == cur) c.seekTo(cur, pos)
            }
        }
    }

    fun toggle() {
        val c = controller ?: return
        if (c.isPlaying) c.pause() else c.play()
    }

    /** Loop song and loop playlist are one choice each; tapping the one that is on turns looping off. */
    fun setLoop(mode: Int) {
        val c = controller ?: return
        c.repeatMode = if (c.repeatMode == mode) Player.REPEAT_MODE_OFF else mode
        Settings.savePlayMode(c.repeatMode, c.shuffleModeEnabled)
    }

    fun toggleShuffle() {
        val c = controller ?: return
        c.shuffleModeEnabled = !c.shuffleModeEnabled
        Settings.savePlayMode(c.repeatMode, c.shuffleModeEnabled)
    }

    fun next() = controller?.seekToNextMediaItem()
    fun previous() = controller?.seekToPrevious()
    fun seekTo(ms: Long) = controller?.seekTo(ms)

    /** Stops playback if any of these songs is queued, since their files are about to be deleted. */
    fun forget(ids: Set<String>) {
        val c = controller ?: return
        for (i in c.mediaItemCount - 1 downTo 0) {
            if (c.getMediaItemAt(i).mediaId.removePrefix(INST) in ids) c.removeMediaItem(i)
        }
    }
}
