package com.fieldrepository.app.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechPacksTest {
    @Test
    fun everyLanguageOfTheListHasItsPackAndNoneIsNamedThatTheEngineLacks() {
        val tags = SPEECH_LANGUAGES.map { it.tag }
        assertEquals(13, tags.distinct().size)
        assertEquals(tags.distinct(), tags)
        val lacking = listOf("ne-IN", "sa-IN", "kok-IN", "mni-IN", "ks-IN", "sd-IN")
        assertTrue(tags.none { it in lacking })
        assertEquals(SPEECH_PACKS.map { it.id }.toSet(), SPEECH_LANGUAGES.map { it.packId }.toSet())
    }

    @Test
    fun aLanguageIsOfferedOnlyWhenItIsSwitchedOnAndThatNeedsAScore() {
        val score = SpeechScore(13.8, 6.0, "test", 200, 4_000)
        val hindi = SPEECH_LANGUAGES.first().copy(switchedOn = false, score = null)
        val odia = SPEECH_LANGUAGES.first { it.tag == "or-IN" }.copy(switchedOn = true, score = score)
        assertEquals(listOf(odia), speechLanguagesOffered(tryOut = false, languages = listOf(hindi, odia)))
        assertEquals(listOf(hindi, odia), speechLanguagesOffered(tryOut = true, languages = listOf(hindi, odia)))
        assertTrue(runCatching { hindi.copy(switchedOn = true) }.isFailure)
    }

    @Test
    fun aPackWritesFirstUnlessThePersonOrTheTableSaysOnlyWithoutInternet() {
        assertEquals(SpeechPackPlace.ABSENT, speechPackPlace(answers = false, online = false, phoneFirst = true, stopped = false))
        assertEquals(SpeechPackPlace.FIRST, speechPackPlace(answers = true, online = true, phoneFirst = true, stopped = false))
        assertEquals(SpeechPackPlace.LAST, speechPackPlace(answers = true, online = true, phoneFirst = false, stopped = false))
        assertEquals(SpeechPackPlace.FIRST, speechPackPlace(answers = true, online = false, phoneFirst = false, stopped = false))
        listOf(true, false).forEach { online ->
            assertEquals(SpeechPackPlace.LAST, speechPackPlace(answers = true, online = online, phoneFirst = true, stopped = true))
        }
    }

    @Test
    fun theEmulatorProcessorCountsOnlyInTheTryOutBuild() {
        assertTrue(speechEngineRunsOn(listOf("armeabi-v7a"), tryOut = false))
        assertFalse(speechEngineRunsOn(listOf("x86_64"), tryOut = false))
        assertTrue(speechEngineRunsOn(listOf("x86_64"), tryOut = true))
    }
}
