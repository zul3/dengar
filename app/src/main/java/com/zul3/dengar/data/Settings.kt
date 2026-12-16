package com.zul3.dengar.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Small settings kept on the phone. */
object Settings {
    private lateinit var prefs: SharedPreferences
    private val _offsets = MutableStateFlow<Map<String, Long>>(emptyMap())

    /** Per-song lyrics timing fix in ms. Positive shows lines later, negative earlier. */
    val lyricsOffsets: StateFlow<Map<String, Long>> = _offsets

    fun init(ctx: Context) {
        prefs = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        // Karaoke is never made automatically any more.
        prefs.edit().remove("autoKaraoke").apply()
        _offsets.value = prefs.all.filterKeys { it.startsWith("lyricsOffset.") }
            .mapNotNull { (k, v) -> (v as? Long)?.let { k.removePrefix("lyricsOffset.") to it } }
            .toMap()
    }

    fun setLyricsOffset(songId: String, ms: Long) {
        _offsets.value = if (ms == 0L) _offsets.value - songId else _offsets.value + (songId to ms)
        prefs.edit().apply {
            if (ms == 0L) remove("lyricsOffset.$songId") else putLong("lyricsOffset.$songId", ms)
        }.apply()
    }
}
