package com.zul3.dengar.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import com.zul3.dengar.download.YouTube
import com.zul3.dengar.player.PlayerConnection

class MainActivity : ComponentActivity() {
    private val player = PlayerConnection()
    private val sharedLink = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handle(intent)
        // Finish links that were still in line when the app was last closed.
        com.zul3.dengar.download.Downloads.resumeIfNeeded(this)
        // Make songs small on their own, including all songs already on the phone.
        com.zul3.dengar.shrink.Shrink.startIfNeeded(this)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        setContent {
            DengarTheme {
                DengarRoot(player = player, sharedLink = sharedLink)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        player.connect(this)
    }

    override fun onStop() {
        // Android doesn't let an app hear the mic from the background, so Mic mode stops here.
        com.zul3.dengar.sound.Voice.stop()
        player.disconnect()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    /** Lets you tap Share > Dengar inside the YouTube app. */
    private fun handle(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND) {
            intent.getStringExtra(Intent.EXTRA_TEXT)?.let { YouTube.extractUrl(it) }?.let { sharedLink.value = it }
        }
    }
}
