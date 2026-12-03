package com.abyss.manager.data.local

import android.content.Context

/** Remembers playback position per file id for "resume playback". */
class PlaybackStore(context: Context) {
    private val prefs = context.getSharedPreferences("playback_positions", Context.MODE_PRIVATE)

    fun position(id: String): Long = prefs.getLong(id, 0L)

    fun save(id: String, positionMs: Long) {
        prefs.edit().putLong(id, positionMs.coerceAtLeast(0L)).apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }
}
