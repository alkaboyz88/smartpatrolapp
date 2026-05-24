package com.example.data.utils

import at.favre.lib.crypto.bcrypt.BCrypt

/**
 * Wrapper around bcrypt-favre untuk local cache password handling.
 *
 * Format hash bcrypt selalu diawali "$2a$", "$2b$", atau "$2y$" diikuti cost factor.
 * Method [looksHashed] dipakai untuk membedakan password lama (plaintext, legacy
 * sebelum migrasi auth) dengan password baru (bcrypt hash).
 */
object PasswordHasher {

    private const val COST = 12

    fun hash(password: String): String =
        BCrypt.withDefaults().hashToString(COST, password.toCharArray())

    fun verify(password: String, hash: String): Boolean =
        BCrypt.verifyer().verify(password.toCharArray(), hash).verified

    fun looksHashed(candidate: String): Boolean {
        if (candidate.length < 60) return false
        val prefix = candidate.take(4)
        return prefix == "\$2a\$" || prefix == "\$2b\$" || prefix == "\$2y\$"
    }
}
