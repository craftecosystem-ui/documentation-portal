package com.fieldrepository.app.ui

import com.fieldrepository.app.data.AccessRosterCreateBody
import com.fieldrepository.app.data.FirstPasswordRequest
import com.fieldrepository.app.data.UserDto
import com.fieldrepository.app.data.accountHasPassword
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountRecoveryCopyTest {
    private val wire = Json { ignoreUnknownKeys = true; explicitNulls = false }

    private fun user(
        provider: String? = "LOCAL",
        passwordSetAt: String? = null,
        hasPassword: Boolean? = null,
    ) = UserDto(
        id = "u1",
        email = "asha@example.org",
        name = "Asha",
        role = "RESEARCHER",
        authProvider = provider,
        passwordSetAt = passwordSetAt,
        hasPassword = hasPassword,
    )

    @Test
    fun `the server's hasPassword wins whenever it is sent`() {
        assertTrue(accountHasPassword(user(provider = "GOOGLE", hasPassword = true)))
        assertFalse(accountHasPassword(user(provider = "LOCAL", passwordSetAt = "2026-01-01", hasPassword = false)))
    }

    @Test
    fun `an older server reads a provider account with no password stamp as password-less`() {
        assertFalse(accountHasPassword(user(provider = "GOOGLE")))
        assertFalse(accountHasPassword(user(provider = "microsoft")))
        assertTrue(accountHasPassword(user(provider = "GOOGLE", passwordSetAt = "2026-01-01")))
        assertTrue(accountHasPassword(user(provider = "LOCAL")))
        assertTrue(accountHasPassword(null))
    }

    @Test
    fun `the access body carries no password keys for a provider sign-in`() {
        val provider = wire.encodeToString(AccessRosterCreateBody(email = "a@b.org"))
        assertFalse(provider.contains("password"))
        assertFalse(provider.contains("mustChangePassword"))
        val withPassword = wire.encodeToString(
            AccessRosterCreateBody(email = "a@b.org", password = "long enough", mustChangePassword = true)
        )
        assertTrue(withPassword.contains("\"password\":\"long enough\""))
        assertTrue(withPassword.contains("\"mustChangePassword\":true"))
    }

    @Test
    fun `a first password asks for the two-step code only when two-step is on`() {
        val twoStep = user(provider = "GOOGLE", hasPassword = false).copy(twoFactorEnabled = true)
        assertTrue(firstPasswordNeedsCode(hasPassword = false, user = twoStep))
        assertFalse(firstPasswordNeedsCode(hasPassword = false, user = user(provider = "GOOGLE", hasPassword = false)))
        assertFalse(firstPasswordNeedsCode(hasPassword = true, user = twoStep))
        assertFalse(firstPasswordNeedsCode(hasPassword = false, user = null))
    }

    @Test
    fun `the first-password body carries the code only when one was typed`() {
        assertEquals(
            """{"newPassword":"longenough1","twoFactorCode":"123456"}""",
            wire.encodeToString(FirstPasswordRequest(newPassword = "longenough1", twoFactorCode = "123456"))
        )
        assertEquals(
            """{"newPassword":"longenough1"}""",
            wire.encodeToString(FirstPasswordRequest(newPassword = "longenough1"))
        )
    }
}
