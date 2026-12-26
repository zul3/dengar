package com.zul3.dengar.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder
import androidx.media3.common.Timeline
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.zul3.dengar.data.Settings
import com.zul3.dengar.ui.MainActivity
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Plays music in the background with lock-screen and notification controls. */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    /** The song list the current balanced shuffle order was made for. */
    private var shuffledFor: List<String>? = null

    override fun onCreate() {
        super.onCreate()
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setAudioProcessors(arrayOf(KaraokeProcessor(), com.zul3.dengar.sound.SoundProcessor()))
                .build()
        }
        // Online previews (Suggestion tab) use the same browser identity as downloads.
        val http = androidx.media3.datasource.DefaultHttpDataSource.Factory()
            .setUserAgent(com.zul3.dengar.download.Http.USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
        val sources = androidx.media3.exoplayer.source.DefaultMediaSourceFactory(
            androidx.media3.datasource.DefaultDataSource.Factory(this, http)
        )
        val player = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(sources)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
        player.repeatMode = Settings.repeatMode
        player.shuffleModeEnabled = Settings.shuffle
        // Skip silence: quiet intros and the silent tail of a song are jumped over.
        scope.launch { Settings.skipSilence.collect { player.skipSilenceEnabled = it } }
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                Karaoke.playingInstrumental = mediaItem?.mediaId?.startsWith(PlayerConnection.INST) == true
                com.zul3.dengar.shrink.Shrink.playingId = mediaItem?.mediaId?.removePrefix(PlayerConnection.INST)
            }

            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) balanceShuffle(player)
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                if (shuffleModeEnabled) {
                    shuffledFor = null
                    balanceShuffle(player)
                }
            }
        })
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        session = MediaSession.Builder(this, player).setSessionActivity(open).build()
    }

    /** Replaces the player's random shuffle with one that is fair to every playlist. */
    private fun balanceShuffle(player: ExoPlayer) {
        if (!player.shuffleModeEnabled) return
        val count = player.mediaItemCount
        if (count < 3) return
        val ids = (0 until count).map { player.getMediaItemAt(it).mediaId.removePrefix(PlayerConnection.INST) }
        if (ids == shuffledFor) return
        shuffledFor = ids
        runCatching {
            val order = BalancedShuffle.order(ids, player.currentMediaItemIndex)
            player.setShuffleOrder(DefaultShuffleOrder(order, Random.nextLong()))
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}
