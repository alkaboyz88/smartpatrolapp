package com.example

import com.example.data.auth.AuthAccessPolicy
import com.example.data.local.UserEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AuthAccessPolicyTest {
    @Test
    fun `petugas pending approval cannot login`() {
        val user = baseUser(isApproved = false, dutyStatus = "PENDING")

        assertEquals(
            AuthAccessPolicy.APPROVAL_PENDING_LOGIN_MESSAGE,
            AuthAccessPolicy.loginBlockMessage(user)
        )
    }

    @Test
    fun `petugas approved but not assigned cannot login`() {
        val user = baseUser(isApproved = true, dutyStatus = "OFF_DUTY", vesselName = null)

        assertEquals(
            AuthAccessPolicy.VESSEL_ASSIGNMENT_PENDING_LOGIN_MESSAGE,
            AuthAccessPolicy.loginBlockMessage(user)
        )
    }

    @Test
    fun `petugas assigned on duty can login`() {
        val user = baseUser(isApproved = true, dutyStatus = "ON_DUTY", vesselName = "MT SINDANG")

        assertNull(AuthAccessPolicy.loginBlockMessage(user))
    }

    private fun baseUser(
        isApproved: Boolean,
        dutyStatus: String,
        vesselName: String? = null
    ) = UserEntity(
        fullName = "Petugas Baru",
        instansi = "BUJP",
        workerId = "PKJ-TEST",
        email = "petugas@example.com",
        password = "hash",
        phone = "0800000000",
        isApproved = isApproved,
        role = "PETUGAS",
        vesselName = vesselName,
        dutyStatus = dutyStatus
    )
}
