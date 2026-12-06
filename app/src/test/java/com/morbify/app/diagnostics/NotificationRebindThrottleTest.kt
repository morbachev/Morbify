package com.morbify.app.diagnostics

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationRebindThrottleTest {
    @Test
    fun firstRequestIsAllowedAndRapidRepeatIsSuppressed() {
        assertTrue(NotificationRebindThrottle.shouldRequest(Long.MIN_VALUE, 1_000L))
        assertFalse(NotificationRebindThrottle.shouldRequest(1_000L, 1_000L + NotificationRebindThrottle.COOLDOWN_MS - 1))
        assertTrue(NotificationRebindThrottle.shouldRequest(1_000L, 1_000L + NotificationRebindThrottle.COOLDOWN_MS))
    }
}
