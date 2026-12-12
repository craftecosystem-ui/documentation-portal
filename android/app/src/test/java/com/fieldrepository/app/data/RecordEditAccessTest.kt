package com.fieldrepository.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordEditAccessTest {
    @Test
    fun fill_empty_locks_only_filled_fields() {
        assertTrue(fieldLocked("FILL_EMPTY", "Ramesh"))
        assertFalse(fieldLocked("FILL_EMPTY", ""))
        assertFalse(fieldLocked("FILL_EMPTY", null))
        assertFalse(fieldLocked("FULL", "Ramesh"))
        assertFalse(fieldLocked(null, "Ramesh"))
        assertEquals(FILL_EMPTY_NOTE, editAccessNote("FILL_EMPTY"))
        assertEquals(VIEW_ONLY_NOTE, editAccessNote("NONE"))
        assertNull(editAccessNote("FULL"))
        assertNull(editAccessNote(null))
    }

    @Test
    fun only_refusals_keep_the_form_open_for_a_retry() {
        assertTrue(isEditRefusal(403))
        assertTrue(isEditRefusal(409))
        assertTrue(isEditRefusal(422))
        assertFalse(isEditRefusal(500))
        assertFalse(isEditRefusal(401))
    }
}
