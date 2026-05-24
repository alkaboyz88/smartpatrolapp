package com.example.data.auth

import com.example.data.local.UserEntity
import java.util.Locale

object AuthAccessPolicy {
    const val REGISTRATION_PENDING_NOTICE =
        "Registrasi berhasil. Mohon tunggu maksimal 1 x 24 jam untuk verifikasi dan di-assign kapal oleh Admin. Login baru bisa dilakukan setelah kapal ditugaskan."

    const val APPROVAL_PENDING_LOGIN_MESSAGE =
        "Akun menunggu verifikasi Admin maksimal 1 x 24 jam. Login baru bisa dilakukan setelah Admin menyetujui dan meng-assign kapal."

    const val VESSEL_ASSIGNMENT_PENDING_LOGIN_MESSAGE =
        "Akun sudah disetujui, tetapi belum di-assign kapal. Mohon tunggu maksimal 1 x 24 jam sampai Admin menetapkan kapal, lalu login kembali."

    const val DECLINED_LOGIN_MESSAGE =
        "Pendaftaran ditolak Admin. Hubungi Admin untuk klarifikasi."

    fun loginBlockMessage(user: UserEntity): String? {
        val role = user.role.uppercase(Locale.ROOT)
        val dutyStatus = user.dutyStatus.uppercase(Locale.ROOT)
        if (role != "PETUGAS") return null
        if (dutyStatus == "DECLINED") return DECLINED_LOGIN_MESSAGE
        if (!user.isApproved || dutyStatus == "PENDING") return APPROVAL_PENDING_LOGIN_MESSAGE
        if (dutyStatus != "ON_DUTY" || user.vesselName.isNullOrBlank()) {
            return VESSEL_ASSIGNMENT_PENDING_LOGIN_MESSAGE
        }
        return null
    }
}
