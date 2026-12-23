package com.echo.loomi.common

class DeduplicatingSender {
    private val inFlight = mutableSetOf<String>()
    private val acknowledged = mutableSetOf<String>()

    fun begin(key: String): Boolean {
        if (key.isBlank() || key in inFlight || key in acknowledged) return false
        inFlight += key
        return true
    }

    fun acknowledge(key: String) {
        inFlight -= key
        acknowledged += key
    }

    fun fail(key: String) {
        inFlight -= key
    }

    fun isAcknowledged(key: String): Boolean = key in acknowledged
}

class OutOfOrderGuard {
    private var latestTimestamp = Long.MIN_VALUE

    fun accept(timestamp: Long, id: String): Boolean {
        if (id.isBlank()) return false
        if (timestamp < latestTimestamp) return false
        latestTimestamp = timestamp
        return true
    }
}

class RetryPolicy(
    private val initialDelayMs: Long = 2_000,
    private val maxDelayMs: Long = 60_000
) {
    private var attempt = 0

    fun nextDelayMs(): Long {
        val multiplier = 1L shl attempt.coerceAtMost(5)
        attempt++
        return (initialDelayMs * multiplier).coerceAtMost(maxDelayMs)
    }

    fun reset() {
        attempt = 0
    }
}

class SessionGate {
    private var active = true

    fun expire() {
        active = false
    }

    fun logout() {
        active = false
    }

    fun isActive(): Boolean = active
}

object InputValidator {
    fun validUid(uid: String): Boolean =
        uid.isNotBlank() && uid.length <= 128 && uid.none { it.isWhitespace() }

    fun validChatId(chatId: String): Boolean =
        chatId.isNotBlank() && chatId.length <= 256 && chatId.none { it.isWhitespace() }

    fun validMessage(message: String, maxLength: Int = 10_000): Boolean =
        message.isNotBlank() && message.length <= maxLength

    fun validIdempotencyKey(key: String): Boolean =
        key.isNotBlank() && key.length <= 128 && key.all { it.isLetterOrDigit() || it in "-_." }
}
