package com.fieldrepository.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CodeWordsTest {
    @Test
    fun aStoredCodeReadsAsWordsAndWhatAPersonWroteStays() {
        assertEquals("Finished good", codeWords("FINISHED_GOOD"))
        assertEquals("Approved", codeWords("APPROVED"))
        assertEquals("Needs revision", codeWords("NEEDS_REVISION"))
        assertEquals("Red clay", codeWords("Red clay"))
        assertNull(codeWords(null))
        assertEquals("Artisan", fieldWords("artisanId"))
        assertEquals("Selling Price", fieldWords("sellingPrice"))
    }
}
