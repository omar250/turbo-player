package com.turboplayer

import android.content.Context
import androidx.core.content.edit

class PositionStore(context: Context) {

    private val prefs = context.getSharedPreferences("positions", Context.MODE_PRIVATE)

    fun get(key: String): Long = prefs.getLong(key, 0L)

    fun put(key: String, positionMs: Long) {
        prefs.edit { putLong(key, positionMs) }
    }
}
