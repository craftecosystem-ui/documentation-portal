package com.fieldrepository.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordSwitcherTest {

    @Test
    fun `a cut list searches the server, and a blank box is not a search`() {
        assertTrue(shouldSearchServer(loaded = 100, total = 240, query = "ram"))
        assertFalse(shouldSearchServer(loaded = 100, total = 240, query = ""))
        assertFalse(shouldSearchServer(loaded = 100, total = 240, query = "   "))
    }
}
