package com.fieldrepository.app.ui

import com.fieldrepository.app.data.TwoFactorStatusDto
import com.fieldrepository.app.data.TwoStepSwitch
import org.junit.Assert.assertEquals
import org.junit.Test

class PrimitivesTest {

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
}
