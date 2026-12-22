package com.zul3.dengar.shrink

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.zul3.dengar.data.Library
import com.zul3.dengar.data.Song
import com.zul3.dengar.download.DownloadService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.Collections

/**
 * Makes every song small on its own, with no button: songs already on the phone after
 * the update, and each new song after it downloads. A song's file is only replaced once
 * the small copy opens, lasts as long, and is at least 10% smaller. Songs saved with
 * High quality ticked are left at full size.
 */
object Shrink {
    data class Progress(val done: Int, val total: Int)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Any()
    private var running = false
    /** Songs that failed this time. They are tried again next time the app opens. */
    private val failed = Collections.synchronizedSet(HashSet<String>())

    /** The song playing now. It is skipped until another song plays, so playback isn't disturbed. */
    @Volatile var playingId: String? = null

    private val _pending = MutableStateFlow(0)
    val pending: StateFlow<Int> = _pending

    private val _progress = MutableStateFlow<Progress?>(null)
    val progress: StateFlow<Progress?> = _progress

    private fun needsSong(s: Song) = !s.keepFull && !s.small
    private fun needsInst(s: Song) = !s.keepFull && s.instrumentalFile != null && !s.instSmall

    private fun todo(): List<Song> =
        Library.state.value.songs.filter { (needsSong(it) || needsInst(it)) && it.id !in failed }

    fun hasWork() = Transcoder.supported && todo().isNotEmpty()

    /** From the screen: starts the background service to carry on shrinking, if anything is left. */
    fun startIfNeeded(ctx: Context) {
        if (running || !hasWork()) return
        runCatching {
            ContextCompat.startForegroundService(
                ctx, Intent(ctx, DownloadService::class.java).putExtra(DownloadService.EXTRA_SHRINK, true)
            )
        }
    }

    /** From work already in the background service (downloads, karaoke, the service itself). */
    fun request() {
        synchronized(lock) {
            if (running || !hasWork()) return
            running = true
        }
        _pending.update { it + 1 }
        scope.launch {
            try {
                var done = 0
                _progress.value = Progress(0, todo().size)
                while (true) {
                    val next = todo().firstOrNull { it.id != playingId } ?: break
                    shrinkOne(next)
                    done++
                    _progress.value = Progress(done, done + todo().size)
                }
            } finally {
                synchronized(lock) { running = false }
                _progress.value = null
                _pending.update { it - 1 }
            }
        }
    }

    private fun shrinkOne(song: Song) {
        try {
            if (needsSong(song)) {
                if (!shrinkFile(Library.fileOf(song))) { failed += song.id; return }
                Library.markSmall(song.id)
            }
            val fresh = Library.song(song.id) ?: return
            if (needsInst(fresh)) {
                val inst = Library.instrumentalOf(fresh)
                if (inst == null || shrinkFile(inst)) Library.markInstSmall(song.id) else failed += song.id
            }
        } catch (e: Exception) {
            failed += song.id
        }
    }

    /**
     * Replaces [f] with a small copy under the same name, so lists and the player keep working.
     * Returns true when done, or when a small copy wouldn't save space (the file is kept).
     */
    private fun shrinkFile(f: File): Boolean {
        if (!f.exists()) return false
        val tmp = File(f.parentFile, f.name + ".shrink")
        if (!Transcoder.transcode(f, tmp)) return false
        if (tmp.length() >= f.length() * 9 / 10) {
            tmp.delete()
            return true
        }
        if (!tmp.renameTo(f)) {
            tmp.delete()
            return false
        }
        return true
    }
}
