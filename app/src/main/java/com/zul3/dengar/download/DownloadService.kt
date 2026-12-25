package com.zul3.dengar.download

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.zul3.dengar.DengarApp
import com.zul3.dengar.R
import com.zul3.dengar.karaoke.Separator
import com.zul3.dengar.shrink.Shrink
import com.zul3.dengar.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Keeps the app alive while songs download, so they finish even with the screen off. */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watcher: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = notification("Getting ready…", 0, 0)
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, n)
        }
        intent?.getStringExtra(EXTRA_URL)?.let {
            Downloads.enqueue(
                it, intent.getBooleanExtra(EXTRA_HQ, false),
                intent.getStringExtra(EXTRA_PL_ID), intent.getStringExtra(EXTRA_PL_NAME),
            )
        }
        if (intent?.getBooleanExtra(EXTRA_RETRY, false) == true) Downloads.enqueueRetry()
        if (intent?.getBooleanExtra(EXTRA_RESUME, false) == true) Downloads.resumeQueue()
        if (intent?.getBooleanExtra(EXTRA_SHRINK, false) == true) Shrink.request()
        intent?.getStringArrayExtra(EXTRA_KARAOKE_IDS)?.let { Separator.enqueue(it.toList()) }
        if (watcher == null) {
            watcher = scope.launch {
                combine(
                    combine(Downloads.pending, Downloads.items, Separator.pending, Separator.jobs) { p, items, kp, jobs ->
                        Snapshot(p, items, kp, jobs)
                    },
                    Shrink.pending, Shrink.progress,
                ) { snap, sp, prog -> Triple(snap, sp, prog) }.collect { (snap, shrinking, prog) ->
                    val items = snap.items
                    if (snap.downloads + snap.karaoke + shrinking == 0) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    } else if (snap.downloads + snap.karaoke == 0) {
                        val text = prog?.let { "${it.done} of ${it.total} songs done" } ?: "Getting ready…"
                        getSystemService(NotificationManager::class.java)
                            .notify(NOTIF_ID, notification(text, prog?.done ?: 0, prog?.total ?: 0, "Making songs smaller"))
                    } else if (snap.downloads == 0) {
                        val text = snap.jobs.entries.firstOrNull { it.value >= 0 }?.let { (id, _) ->
                            "${com.zul3.dengar.data.Library.song(id)?.title ?: "Song"}: removing the singer online…"
                        } ?: "Waiting…"
                        getSystemService(NotificationManager::class.java)
                            .notify(NOTIF_ID, notification(text, 0, 0, "Making karaoke online (${snap.karaoke} left)"))
                    } else {
                        val total = items.size
                        val finished = items.count { it.status != DlStatus.Queued && it.status != DlStatus.Working }
                        val current = items.firstOrNull { it.status == DlStatus.Working }?.title ?: "Reading link…"
                        getSystemService(NotificationManager::class.java)
                            .notify(NOTIF_ID, notification(current, finished, total))
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private data class Snapshot(
        val downloads: Int,
        val items: List<DlItem>,
        val karaoke: Int,
        val jobs: Map<String, Float>,
    )

    private fun notification(text: String, done: Int, total: Int, title: String? = null): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, DengarApp.CHANNEL_DOWNLOADS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title ?: if (total > 0) "Downloading $done of $total" else "Downloading")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .setProgress(total, done, total == 0)
            .build()
    }

    /** Android 15 limits how long this kind of background work may run. Stop cleanly when told. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_HQ = "hq"
        const val EXTRA_PL_ID = "playlist_id"
        const val EXTRA_PL_NAME = "playlist_name"
        const val EXTRA_RETRY = "retry"
        const val EXTRA_RESUME = "resume"
        const val EXTRA_SHRINK = "shrink"
        const val EXTRA_KARAOKE_IDS = "karaoke_ids"
        private const val NOTIF_ID = 42
    }
}
