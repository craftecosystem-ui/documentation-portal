package com.fieldrepository.app.workshopsetup.data

import com.fieldrepository.app.ui.StatedPlace
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkshopSetupDraftTest {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    @Test
    fun `a draft written by 0_0_12 still opens`() {
        val old = """{"draft":{"clientKey":"android-setup-1","title":"Bagru visit","startDate":"2026-12-30","endDate":"2026-12-31",
            "location":{"latitude":26.8105,"longitude":75.5466,"state":"Rajasthan"},"craftIds":["c1"]},"step":1,"savedAt":"2026-12-30T08:00:00Z"}"""
        val back = json.decodeFromString(StoredSetupDraft.serializer(), old)
        assertEquals("Bagru visit", back.draft.title)
        assertEquals("Rajasthan", back.draft.location?.state)
        assertTrue(back.draft.statedPlace.isEmpty)
        assertEquals(1, back.step)
    }

    @Test
    fun `a state and district chosen without a pin come back with the draft`() {
        val draft = WorkshopSetupRules.newDraft().copy(statedPlace = StatedPlace(state = "Gujarat", district = "Kutch"))
        val text = json.encodeToString(StoredSetupDraft.serializer(), StoredSetupDraft(draft, 1, "2026-12-31T08:00:00Z"))
        val back = json.decodeFromString(StoredSetupDraft.serializer(), text).draft
        assertEquals(draft, back)
        assertNull(back.location)
    }
}
