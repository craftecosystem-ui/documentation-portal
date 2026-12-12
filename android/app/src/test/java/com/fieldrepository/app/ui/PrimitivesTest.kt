package com.fieldrepository.app.ui

import com.fieldrepository.app.data.TwoFactorStatusDto
import com.fieldrepository.app.data.TwoStepSwitch
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrimitivesTest {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }

    @Test
    fun `a code is exactly six ascii digits`() {
        assertEquals(6, OtpCode.LENGTH)
        assertTrue(OtpCode.isComplete("123456"))
        assertFalse(OtpCode.isComplete("12345"))
        assertFalse(OtpCode.isComplete("1234567"))
        assertFalse(OtpCode.isComplete("12345a"))
        assertEquals("123", OtpCode.onlyDigits("a1b2-c3 ٤"))
    }

    @Test
    fun `a pasted or autofilled code fills every box and replaces a half-typed one`() {
        assertEquals("123456", OtpCode.accept("", "123 456"))
        assertEquals("987654", OtpCode.accept("", "Your code is 987654, valid 30s"))
        assertEquals("345678", OtpCode.accept("12", "12345678"))
        assertTrue(OtpCode.isComplete(OtpCode.accept("", "123-456")))
    }

    private val off = TwoFactorStatusDto(enabled = false, pending = false)
    private val pendingOnly = TwoFactorStatusDto(enabled = false, pending = true)
    private val on = TwoFactorStatusDto(enabled = true, recoveryCodesRemaining = 8, enabledAt = "2026-10-17T09:00:00Z")

    @Test
    fun `only a verified code turns the switch on`() {
        assertEquals(TwoStepSwitch.View.OFF, TwoStepSwitch.view(off, settingUpHere = false))
        assertEquals(TwoStepSwitch.View.SETTING_UP, TwoStepSwitch.view(off, settingUpHere = true))
        assertEquals(TwoStepSwitch.View.OFF, TwoStepSwitch.view(pendingOnly, settingUpHere = false))
        assertEquals(TwoStepSwitch.View.ON, TwoStepSwitch.view(on, settingUpHere = false))
        assertEquals(TwoStepSwitch.View.OFF, TwoStepSwitch.view(null, settingUpHere = false))
    }

    @Test
    fun `the status decodes pending and an older server reads as not pending`() {
        val withPending = json.decodeFromString(
            TwoFactorStatusDto.serializer(),
            """{"enabled":false,"pending":true,"recovery_codes_remaining":0,"enabled_at":null}"""
        )
        assertTrue(withPending.pending)
        val older = json.decodeFromString(
            TwoFactorStatusDto.serializer(),
            """{"enabled":false,"recovery_codes_remaining":0,"enabled_at":null}"""
        )
        assertFalse(older.pending)
    }
}
