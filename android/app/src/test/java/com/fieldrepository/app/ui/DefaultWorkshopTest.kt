package com.fieldrepository.app.ui

import com.fieldrepository.app.questionnaire.QFeature
import com.fieldrepository.app.data.WorkshopDetailDto
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class DefaultWorkshopTest {
    private val today = LocalDate.of(2026, 10, 20)

    private fun ws(id: String, startDate: String?, canRecord: Boolean? = null, createdAt: String = "2026-01-01T00:00:00.000Z") =
        WorkshopDetailDto(id = id, title = id, startDate = startDate, date = startDate ?: "2026-01-01T00:00:00.000Z", createdAt = createdAt, canRecord = canRecord)

    @QFeature("B30")
    @Test
    fun picksTheMostRecentByTheDayItRanNotListOrder() {
        val list = listOf(ws("older", "2026-09-14T00:00:00.000Z"), ws("recent", "2026-10-12T00:00:00.000Z"), ws("oldest", "2026-08-01T00:00:00.000Z"))
        assertEquals("recent", mostRecentRecordableWorkshop(list, today)?.id)
    }

    @Test
    fun skipsWorkshopsTheUserMayNotRecordIn() {
        val list = listOf(ws("closed", "2026-10-18T00:00:00.000Z", canRecord = false), ws("mine", "2026-10-01T00:00:00.000Z", canRecord = true))
        assertEquals("mine", mostRecentRecordableWorkshop(list, today)?.id)
    }
}
