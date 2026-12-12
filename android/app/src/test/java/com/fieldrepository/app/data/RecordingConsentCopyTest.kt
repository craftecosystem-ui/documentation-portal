package com.fieldrepository.app.data

import com.fieldrepository.app.questionnaire.data.QConsentGet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingConsentCopyTest {
    @Test
    fun onByDefault() {
        assertEquals("On by default", RecordingConsentCopy.status(QConsentGet(), null))
        assertTrue("no answer on record: the switch is on", RecordingConsentCopy.granted(QConsentGet()))
        assertFalse("a refusal turns it off", RecordingConsentCopy.granted(QConsentGet(state = "REFUSED")))
    }
}
