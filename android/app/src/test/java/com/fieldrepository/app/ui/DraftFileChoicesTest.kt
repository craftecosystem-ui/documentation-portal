package com.fieldrepository.app.ui

import com.fieldrepository.app.transcript.data.SpokenLanguageChoices
import com.fieldrepository.app.transcript.data.TranscribeChoices
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DraftFileChoicesTest {
    private val picked = "content://gallery/recording"
    private val copy = "content://app/copy"
    private val plain = "content://app/plain"

    @After
    fun forget() = listOf(picked, copy, plain).forEach {
        TranscribeChoices.forget(it)
        SpokenLanguageChoices.forget(it)
    }

    @Test
    fun aFilesChoicesFollowItToTheCopyTheDraftKeeps() {
        TranscribeChoices.set(picked, true)
        SpokenLanguageChoices.set(picked, "hi")
        val language = SpokenLanguageChoices.forKey(picked)
        val kept = draftFiles(listOf(plain, picked))
        val copied = JsonObject(kept + ("v" to JsonArray(listOf(JsonPrimitive(plain), JsonPrimitive(copy)))))
        TranscribeChoices.clear()
        SpokenLanguageChoices.forget(picked)
        assertEquals(listOf(plain, copy), draftFilesBack(copied))
        assertTrue(TranscribeChoices.isOn(copy))
        assertEquals(language, SpokenLanguageChoices.forKey(copy))
        assertFalse(TranscribeChoices.isOn(plain))
        assertNull(SpokenLanguageChoices.forKey(plain))
    }

    @Test
    fun aDraftOfAnEarlierVersionStillGivesItsFiles() {
        val old = JsonObject(mapOf("t" to JsonPrimitive("uris"), "v" to JsonArray(listOf(JsonPrimitive(plain)))))
        assertEquals(listOf(plain), draftFilesBack(old))
        assertNull(draftFilesBack(JsonPrimitive("x")))
    }
}
