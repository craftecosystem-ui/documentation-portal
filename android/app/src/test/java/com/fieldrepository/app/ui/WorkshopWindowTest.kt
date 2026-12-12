package com.fieldrepository.app.ui

import com.fieldrepository.app.data.WorkshopDetailDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class WorkshopWindowTest {

    private val thirdToolkit = WorkshopDetailDto(
        id = "wsp_3",
        title = "Shristi O Anusandhan 3rd Toolkit Workshop for Mud Craft Tradition",
        startDate = "2026-09-14T00:00:00+00:00",
        endDate = "2026-09-23T23:59:59.999000+00:00",
        date = "2026-09-14T00:00:00+00:00",
    )

    private fun ist(day: Int, hour: Int = 12, minute: Int = 0, month: Int = 9): Instant =
        java.time.OffsetDateTime
            .parse("2026-%02d-%02dT%02d:%02d:00+05:30".format(month, day, hour, minute))
            .toInstant()

    @Test
    fun `a workshop opening this morning is in window at five past midnight IST`() {
        val moment = ist(14, 0, 55)
        assertEquals("the premise", "2026-09-13T19:25:00Z", moment.toString())

        val today = workshopToday(moment)
        assertEquals(LocalDate.parse("2026-09-14"), today)
        assertEquals(WorkshopWindowState.IN_WINDOW, workshopWindowState(null, thirdToolkit, today))
        assertNull(
            workshopWindowNotice(
                state = workshopWindowState(null, thirdToolkit, today),
                startLabel = formatWorkshopDay(thirdToolkit.startDate),
                endLabel = formatWorkshopDay(thirdToolkit.endDate),
                needsAdminApproval = true,
            )
        )
    }
}
