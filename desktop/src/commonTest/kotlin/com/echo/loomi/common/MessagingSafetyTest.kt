package com.echo.loomi.common

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MessagingSafetyTest {
    @Test
    fun duplicateSendIsAcknowledgedOnlyOnce() {
        val sender = DeduplicatingSender()

        assertTrue(sender.begin("message-1"))
        assertFalse(sender.begin("message-1"))
        sender.acknowledge("message-1")
        assertTrue(sender.isAcknowledged("message-1"))
        assertFalse(sender.begin("message-1"))
    }

    @Test
    fun failedSendCanBeRetried() {
        val sender = DeduplicatingSender()
        assertTrue(sender.begin("message-2"))
        sender.fail("message-2")
        assertTrue(sender.begin("message-2"))
    }

    @Test
    fun staleOutOfOrderEventIsRejected() {
        val guard = OutOfOrderGuard()
        assertTrue(guard.accept(200, "b"))
        assertFalse(guard.accept(100, "a"))
        assertTrue(guard.accept(300, "c"))
    }

    @Test
    fun retryBackoffIsBoundedAndResettable() {
        val policy = RetryPolicy(initialDelayMs = 2_000, maxDelayMs = 10_000)
        assertEquals(2_000, policy.nextDelayMs())
        assertEquals(4_000, policy.nextDelayMs())
        assertEquals(8_000, policy.nextDelayMs())
        assertEquals(10_000, policy.nextDelayMs())
        policy.reset()
        assertEquals(2_000, policy.nextDelayMs())
    }

    @Test
    fun expiredOrLoggedOutSessionIsInactive() {
        val session = SessionGate()
        assertTrue(session.isActive())
        session.expire()
        assertFalse(session.isActive())

        val logout = SessionGate()
        logout.logout()
        assertFalse(logout.isActive())
    }

    @Test
    fun inputValidationRejectsUnsafeOrBlankValues() {
        assertTrue(InputValidator.validUid("user_123"))
        assertFalse(InputValidator.validUid(" "))
        assertFalse(InputValidator.validUid("bad uid"))
        assertTrue(InputValidator.validChatId("user_1_user_2"))
        assertFalse(InputValidator.validChatId(""))
        assertTrue(InputValidator.validMessage("hello"))
        assertFalse(InputValidator.validMessage(" "))
        assertTrue(InputValidator.validIdempotencyKey("msg-1_abc"))
        assertFalse(InputValidator.validIdempotencyKey("../secret"))
    }
}
