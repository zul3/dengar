package com.zul3.dengar

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.zul3.dengar.data.Library
import com.zul3.dengar.download.NpDownloader
import org.schabi.newpipe.extractor.NewPipe

class DengarApp : Application() {
    override fun onCreate() {
        super.onCreate()
        NewPipe.init(NpDownloader())
        Library.init(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_DOWNLOADS, "Downloads", NotificationManager.IMPORTANCE_LOW)
        )
    }

    companion object {
        const val CHANNEL_DOWNLOADS = "downloads"
    }
}
