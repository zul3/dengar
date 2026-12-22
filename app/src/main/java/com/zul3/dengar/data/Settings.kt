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
        _saveFolder.value = prefs.getString("saveFolder", "") ?: ""
        _skipSilence.value = prefs.getBoolean("skipSilence", true)
        // Karaoke is never made automatically any more.
        prefs.edit().remove("autoKaraoke").apply()
        _offsets.value = prefs.all.filterKeys { it.startsWith("lyricsOffset.") }
            .mapNotNull { (k, v) -> (v as? Long)?.let { k.removePrefix("lyricsOffset.") to it } }
            .toMap()
    }

    /** Loop mode saved between app starts: 0 off, 1 loop song, 2 loop playlist (Media3's values). */
    val repeatMode: Int get() = prefs.getInt("repeatMode", 0)
    val shuffle: Boolean get() = prefs.getBoolean("shuffle", false)

    private val _skipSilence = MutableStateFlow(true)

    /** Jumps over silent parts, like quiet intros and the gap at the end of a song. On by default. */
    val skipSilence: StateFlow<Boolean> = _skipSilence

    fun setSkipSilence(on: Boolean) {
        _skipSilence.value = on
        prefs.edit().putBoolean("skipSilence", on).apply()
    }

    fun savePlayMode(repeatMode: Int, shuffle: Boolean) {
        prefs.edit().putInt("repeatMode", repeatMode).putBoolean("shuffle", shuffle).apply()
    }

    private val _saveFolder = MutableStateFlow("")

    /** Folder the user picked for saved playlists (a document tree link). Blank when not set. */
    val saveFolder: StateFlow<String> = _saveFolder

    fun setSaveFolder(uri: String) {
        _saveFolder.value = uri
        prefs.edit().putString("saveFolder", uri).apply()
    }

    /** Saved playlists the user deleted in the app, to drop from the save folder on the next sync. */
    val droppedSaved: Set<String> get() = prefs.getStringSet("droppedSaved", emptySet()) ?: emptySet()

    fun forgetSavedPlaylists(ids: List<String>) {
        if (ids.isEmpty()) return
        prefs.edit().putStringSet("droppedSaved", droppedSaved + ids).apply()
    }

    fun clearDropped(ids: Set<String>) {
        prefs.edit().putStringSet("droppedSaved", droppedSaved - ids).apply()
    }

    /** The High quality box, shared by the link box and search. Not kept between app starts. */
    val highQuality = MutableStateFlow(false)

    fun setLyricsOffset(songId: String, ms: Long) {
        _offsets.value = if (ms == 0L) _offsets.value - songId else _offsets.value + (songId to ms)
        prefs.edit().apply {
            if (ms == 0L) remove("lyricsOffset.$songId") else putLong("lyricsOffset.$songId", ms)
        }.apply()
    }
}
