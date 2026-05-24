package com.example

import com.example.data.utils.LoginBackoffPolicy
import org.junit.Assert.assertEquals
import org.junit.Test

class LoginAttemptTrackerTest {
    @Test
    fun `login backoff escalates after repeated failures`() {
        assertEquals(0L, LoginBackoffPolicy.lockDurationMs(1))
        assertEquals(0L, LoginBackoffPolicy.lockDurationMs(2))
        assertEquals(30_000L, LoginBackoffPolicy.lockDurationMs(3))
        assertEquals(120_000L, LoginBackoffPolicy.lockDurationMs(4))
        assertEquals(900_000L, LoginBackoffPolicy.lockDurationMs(5))
    }
}
