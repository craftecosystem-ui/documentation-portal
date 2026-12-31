package com.fieldrepository.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkshopChoiceTest {
    @Test
    fun aWorkshopEmptiedOnPurposeStaysEmptyWhenTheDraftComesBack() {
        val restored = WorkshopChoice("", "").restored(WorkshopChoice("", "default").kept())
        assertEquals("", restored.selectedId)
        assertEquals("default", restored.baselineId)
        assertFalse(restored.takesDefault())
        assertFalse(restored.takesCarried())
    }

    @Test
    fun aRestoredWorkshopIsNotReplacedByTheCarriedOne() {
        val restored = WorkshopChoice("", "").restored(WorkshopChoice("chosen", "chosen").kept())
        assertEquals("chosen", restored.selectedId)
        assertFalse(restored.takesCarried())
    }

    @Test
    fun aDraftOfAnEarlierVersionStillGivesItsWorkshop() {
        assertEquals("chosen", WorkshopChoice("default", "default").restored("chosen").selectedId)
        assertEquals(WorkshopChoice("a", "b"), WorkshopChoice("a", "b").restored(null))
    }

    @Test
    fun anUntouchedFormTakesTheDefaultAndTheCarriedWorkshop() {
        assertTrue(WorkshopChoice("", "").takesDefault())
        assertTrue(WorkshopChoice("default", "default").takesCarried())
        assertFalse(WorkshopChoice("chosen", "default").takesCarried())
    }
}
