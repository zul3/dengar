package com.zul3.dengar

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.zul3.dengar.data.Backup
import com.zul3.dengar.data.Library
import com.zul3.dengar.data.Settings
import com.zul3.dengar.karaoke.Separator
import com.zul3.dengar.download.NpDownloader
import org.schabi.newpipe.extractor.NewPipe

class DengarApp : Application() {
    override fun onCreate() {
        super.onCreate()
        NewPipe.init(NpDownloader())
        Settings.init(this)
        com.zul3.dengar.data.Net.init(this)
        com.zul3.dengar.sound.Sound.init(this)
        com.zul3.dengar.sound.Voice.init(this)
        Library.init(this)
        com.zul3.dengar.download.Downloads.init(this)
        Backup.init(this)
        Separator.init(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_DOWNLOADS, "Downloads and karaoke", NotificationManager.IMPORTANCE_LOW)
        )
    }

    companion object {
        const val CHANNEL_DOWNLOADS = "downloads"
    }
}
