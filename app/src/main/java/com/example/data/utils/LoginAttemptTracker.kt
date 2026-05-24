package com.example.data.utils

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import java.security.MessageDigest
import java.util.Locale

object LoginBackoffPolicy {
    fun lockDurationMs(attempts: Int): Long = when (attempts) {
        in 1..2 -> 0L
        3 -> 30_000L
        4 -> 2 * 60_000L
        else -> 15 * 60_000L
    }
}

class LoginAttemptTracker(context: Context) {
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        "smartpatrol_login_attempts",
        Context.MODE_PRIVATE
    )

    fun lockoutRemainingMs(email: String): Long {
        val lockUntil = prefs.getLong(keyLockUntil(email), 0L)
        val now = SystemClock.elapsedRealtime()
        return (lockUntil - now).coerceAtLeast(0L)
    }

    fun recordFailure(email: String): Long {
        val attemptsKey = keyAttempts(email)
        val attempts = prefs.getInt(attemptsKey, 0) + 1
        val lockDuration = LoginBackoffPolicy.lockDurationMs(attempts)

        val editor = prefs.edit().putInt(attemptsKey, attempts)
        if (lockDuration > 0L) {
            editor.putLong(keyLockUntil(email), SystemClock.elapsedRealtime() + lockDuration)
        }
        editor.apply()
        return lockDuration
    }

    fun recordSuccess(email: String) {
        prefs.edit()
            .remove(keyAttempts(email))
            .remove(keyLockUntil(email))
            .apply()
    }

    private fun keyAttempts(email: String): String = "attempts_${hashEmail(email)}"

    private fun keyLockUntil(email: String): String = "lock_until_${hashEmail(email)}"

    private fun hashEmail(email: String): String {
        val normalized = email.trim().lowercase(Locale.ROOT)
        val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray())
        return digest.joinToString(separator = "") { "%02x".format(it) }
    }
}
