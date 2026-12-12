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

    @Test
    fun `the web declares the same record kinds in the same order`() {
        val expected = RecordSwitchKind.values().joinToString(", ") { "\"${it.singular}\"" }
        assertTrue(
            "$WEB_RECORD_KINDS must declare RECORD_KINDS as [$expected]",
            repoSource(WEB_RECORD_KINDS, "../$WEB_RECORD_KINDS").contains("RECORD_KINDS = [$expected] as const")
        )
    }

    private companion object {
        const val WEB_RECORD_KINDS = "frontend/lib/recordEditHref.ts"
    }
}
