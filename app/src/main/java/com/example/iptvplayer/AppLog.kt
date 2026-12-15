package com.example.iptvplayer

import androidx.compose.runtime.mutableStateListOf
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object AppLog {
    private const val MAX_ENTRIES = 250
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault())

    val entries = mutableStateListOf<String>()

    fun log(tag: String, message: String) {
        val ts = timeFormat.format(Date())
        val line = "$ts | $tag | $message"
        if (entries.size >= MAX_ENTRIES) {
            entries.removeAt(0)
        }
        entries.add(line)
    }

    fun dump(): String = entries.joinToString("\n")

    fun clear() {
        entries.clear()
    }
}
