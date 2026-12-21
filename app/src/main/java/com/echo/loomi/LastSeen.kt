package com.echo.loomi

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun formatLastSeen(value: Any?): String {
    val time: Long = when (value) {
        null -> 0L
        is Number -> value.toLong()
        is Date -> value.time
        is String -> value.toLongOrNull() ?: return value
        else -> runCatching {
            (value.javaClass.getMethod("toDate").invoke(value) as Date).time
        }.getOrDefault(0L)
    }
    if (time <= 0L) return "last seen recently"

    val minutes = (System.currentTimeMillis() - time) / 60_000
    return when {
        minutes < 1 -> "last seen just now"
        minutes < 60 -> "last seen $minutes min ago"
        else -> "last seen " +
            SimpleDateFormat("d MMM, h:mm a", Locale.getDefault()).format(Date(time))
    }
}
