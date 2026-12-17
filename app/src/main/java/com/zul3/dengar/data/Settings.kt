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

    private val _hfSpace = MutableStateFlow("")
    private val _hfToken = MutableStateFlow("")

    /** The user's own Hugging Face Space that makes karaoke versions, like "name/dengar-karaoke". */
    val hfSpace: StateFlow<String> = _hfSpace
    /** Their Hugging Face access token (read only is enough). Kept only on this phone. */
    val hfToken: StateFlow<String> = _hfToken

    fun karaokeReady() = _hfSpace.value.isNotBlank()

    fun saveKaraokeServer(space: String, token: String) {
        _hfSpace.value = space.trim()
        _hfToken.value = token.trim()
        prefs.edit().putString("hfSpace", space.trim()).putString("hfToken", token.trim()).apply()
    }

    fun init(ctx: Context) {
        prefs = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        _hfSpace.value = prefs.getString("hfSpace", "") ?: ""
        _hfToken.value = prefs.getString("hfToken", "") ?: ""
        // Karaoke is never made automatically any more.
        prefs.edit().remove("autoKaraoke").apply()
        _offsets.value = prefs.all.filterKeys { it.startsWith("lyricsOffset.") }
            .mapNotNull { (k, v) -> (v as? Long)?.let { k.removePrefix("lyricsOffset.") to it } }
            .toMap()
    }

    /** Loop mode saved between app starts: 0 off, 1 loop song, 2 loop playlist (Media3's values). */
    val repeatMode: Int get() = prefs.getInt("repeatMode", 0)
    val shuffle: Boolean get() = prefs.getBoolean("shuffle", false)

    fun savePlayMode(repeatMode: Int, shuffle: Boolean) {
        prefs.edit().putInt("repeatMode", repeatMode).putBoolean("shuffle", shuffle).apply()
    }

    fun setLyricsOffset(songId: String, ms: Long) {
        _offsets.value = if (ms == 0L) _offsets.value - songId else _offsets.value + (songId to ms)
        prefs.edit().apply {
            if (ms == 0L) remove("lyricsOffset.$songId") else putLong("lyricsOffset.$songId", ms)
        }.apply()
    }
}
