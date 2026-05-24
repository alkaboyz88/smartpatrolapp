package com.example.data.utils

object NotificationAllowlist {
    private val ALLOWED_TYPES = setOf(
        "SHIFT_CHANGE",
        "PENDING_CHECKPOINT",
        "FINDING_REPORT",
        "FINDING_UPDATE",
        "NEW_USER_REGISTRATION",
        "NEW_USER_ASSIGNMENT",
        // Legacy type names used in existing codebase that map to allowed categories
        "PENDING",  // Used for checkpoint and assignment notifications
        "TEMUAN"    // Used for finding reports
    )

    fun isAllowed(type: String): Boolean = type.uppercase() in ALLOWED_TYPES
}
