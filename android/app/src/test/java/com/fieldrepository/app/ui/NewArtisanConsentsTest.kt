package com.fieldrepository.app.ui

import com.fieldrepository.app.data.ConsentChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NewArtisanConsentsTest {
    @Test
    fun `an older draft takes back an answer given since`() {
        val older = NewArtisanConsents().saved()
        val given = NewArtisanConsents().apply {
            transcribe = ConsentChoice(on = false, touched = true)
            share = ConsentChoice(on = true, touched = true)
        }
        val answers = given.saved()
        given.restore(older)
        assertNull("nobody answered in the older draft", given.share)
        assertEquals(ConsentChoice(), given.transcribe)
        given.restore(answers)
        assertEquals(ConsentChoice(on = true, touched = true), given.share)
        assertEquals(false, given.transcribe.on)
    }
}
