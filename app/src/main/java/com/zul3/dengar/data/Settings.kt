package com.zul3.dengar.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

object Settings {
    private lateinit var prefs: SharedPreferences
    private val _autoKaraoke = MutableStateFlow(false)
    /** Make an AI karaoke version automatically after each download. */
    val autoKaraoke: StateFlow<Boolean> = _autoKaraoke

    fun init(ctx: Context) {
        prefs = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        _autoKaraoke.value = prefs.getBoolean("autoKaraoke", false)
    }

    fun setAutoKaraoke(on: Boolean) {
        _autoKaraoke.value = on
        prefs.edit().putBoolean("autoKaraoke", on).apply()
    }
}
