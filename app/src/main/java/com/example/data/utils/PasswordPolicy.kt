package com.example.data.utils

object PasswordPolicy {

    const val MIN_LENGTH = 8

    sealed class Result {
        object Ok : Result()
        data class Invalid(val message: String) : Result()
    }

    fun validate(password: String): Result {
        if (password.length < MIN_LENGTH) {
            return Result.Invalid("Password minimal $MIN_LENGTH karakter.")
        }
        if (!password.any { it.isUpperCase() }) {
            return Result.Invalid("Password harus mengandung minimal 1 huruf besar.")
        }
        if (!password.any { it.isLowerCase() }) {
            return Result.Invalid("Password harus mengandung minimal 1 huruf kecil.")
        }
        if (!password.any { it.isDigit() }) {
            return Result.Invalid("Password harus mengandung minimal 1 angka.")
        }
        return Result.Ok
    }
}
