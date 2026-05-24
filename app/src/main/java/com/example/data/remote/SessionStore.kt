package com.example.data.remote

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Encrypted persistent storage untuk Supabase JWT session.
 *
 * Pakai EncryptedSharedPreferences (AES-256 + KeyStore-backed master key)
 * supaya token tidak ke-extract via `adb pull` atau backup biasa. Singleton
 * supaya init MasterKey cuma sekali per proses.
 *
 * Field yang disimpan:
 *  - access_token: JWT yang dipakai sebagai Bearer di header REST request
 *  - refresh_token: dipakai untuk panggil /auth/v1/token?grant_type=refresh_token
 *  - expires_at: epoch millis kapan access_token expire (untuk preemptive refresh)
 *  - user_id: uuid Supabase Auth user (untuk filter query di public.users)
 *  - user_email: dipakai untuk display & sebagai lookup key di Room cache
 */
class SessionStore private constructor(prefs: SharedPreferences) {

    private val prefs: SharedPreferences = prefs

    fun save(session: AuthSession) {
        val accessToken = session.access_token ?: return
        val refreshToken = session.refresh_token ?: return
        val expiresIn = session.expires_in ?: DEFAULT_EXPIRES_IN_SECONDS
        val expiresAt = System.currentTimeMillis() + (expiresIn * 1000L)
        val userId = session.user?.id
        val email = session.user?.email
        prefs.edit()
            .putString(KEY_ACCESS_TOKEN, accessToken)
            .putString(KEY_REFRESH_TOKEN, refreshToken)
            .putLong(KEY_EXPIRES_AT, expiresAt)
            .putString(KEY_USER_ID, userId)
            .putString(KEY_USER_EMAIL, email)
            .apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    val accessToken: String?
        get() = prefs.getString(KEY_ACCESS_TOKEN, null)

    val refreshToken: String?
        get() = prefs.getString(KEY_REFRESH_TOKEN, null)

    val userId: String?
        get() = prefs.getString(KEY_USER_ID, null)

    val userEmail: String?
        get() = prefs.getString(KEY_USER_EMAIL, null)

    val expiresAt: Long
        get() = prefs.getLong(KEY_EXPIRES_AT, 0L)

    fun hasSession(): Boolean = accessToken != null && refreshToken != null

    fun isExpiringSoon(thresholdMs: Long = REFRESH_THRESHOLD_MS): Boolean {
        val exp = expiresAt
        if (exp == 0L) return true
        return System.currentTimeMillis() + thresholdMs >= exp
    }

    companion object {
        private const val TAG = "SessionStore"
        private const val PREFS_FILE = "smartpatrol_session"
        private const val KEY_ACCESS_TOKEN = "access_token"
        private const val KEY_REFRESH_TOKEN = "refresh_token"
        private const val KEY_EXPIRES_AT = "expires_at"
        private const val KEY_USER_ID = "user_id"
        private const val KEY_USER_EMAIL = "user_email"
        private const val DEFAULT_EXPIRES_IN_SECONDS = 3600L
        private const val REFRESH_THRESHOLD_MS = 60_000L

        @Volatile
        private var INSTANCE: SessionStore? = null

        fun getInstance(context: Context): SessionStore {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: build(context.applicationContext).also { INSTANCE = it }
            }
        }

        private fun build(context: Context): SessionStore {
            val prefs: SharedPreferences = try {
                val masterKey = MasterKey.Builder(context)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
                EncryptedSharedPreferences.create(
                    context,
                    PREFS_FILE,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                )
            } catch (e: Throwable) {
                Log.w(TAG, "EncryptedSharedPreferences gagal init, fallback ke regular prefs", e)
                context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
            }
            return SessionStore(prefs)
        }
    }
}
