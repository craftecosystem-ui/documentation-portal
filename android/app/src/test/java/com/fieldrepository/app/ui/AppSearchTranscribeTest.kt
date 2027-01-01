package com.fieldrepository.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSearchTranscribeTest {
    @Test
    fun `the search finds the recordings page for whoever may use it`() {
        var opened = 0
        val found = appSearchTranscribeItems(allowed = true) { opened++ }.single()
        assertEquals("Transcribe recordings", found.title)
        assertEquals(AppSearchGroup.SCREENS, found.group)
        found.onOpen()
        assertEquals(1, opened)
    }

    @Test
    fun `nobody else is shown a page they cannot open`() {
        assertTrue(appSearchTranscribeItems(allowed = false) {}.isEmpty())
    }
}
