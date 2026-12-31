package com.fieldrepository.app.speech

import com.craftecosystem.speech.SpeechUpdate
import com.craftecosystem.speech.SpokenWord
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.time.Instant
import java.util.TimeZone
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechHeardTest {
    private val sound = listOf(floatArrayOf(0f, 0.5f), floatArrayOf(-0.5f, -1f))

    @Test
    fun anEmptyResultIsReadOnceMoreAndThenSaidPlainlyWithTheRecordingKept() {
        var readings = 0
        fun hear(
            first: SpeechReading,
            second: SpeechReading,
            heard: List<FloatArray> = sound,
            atTheMicrophone: SpeechDoubt? = null,
        ): SpeechHeard {
            readings = 0
            return speechHeard(heard, first, atTheMicrophone) {
                readings += 1
                second
            }
        }

        assertEquals(SpeechHeard.Words("नमस्ते"), hear(SpeechReading(" नमस्ते "), SpeechReading("")))
        assertEquals("Words at the first reading need no second.", 0, readings)

        assertEquals(SpeechHeard.Words("नमस्ते", SpeechDoubt.SECOND_READING), hear(SpeechReading(" "), SpeechReading("नमस्ते")))
        assertEquals(1, readings)

        assertEquals(SpeechHeard.NothingUnderstood(sound, null), hear(SpeechReading(""), SpeechReading("")))
        assertEquals("The recording was read more than once more.", 1, readings)

        val stopped = SpeechReading("", IllegalStateException("stopped"))
        assertEquals(SpeechHeard.NothingUnderstood(sound, stopped.failure), hear(stopped, stopped))
        assertEquals(SpeechHeard.Words("नमस्ते", SpeechDoubt.SECOND_READING), hear(stopped, SpeechReading("नमस्ते")))
        assertEquals(
            "An engine that stopped halfway passed for one that finished.",
            SpeechHeard.Words("नमस्ते", SpeechDoubt.ENGINE_STOPPED),
            hear(stopped.copy(text = "नमस्ते"), SpeechReading("")),
        )
        assertEquals(
            SpeechHeard.Words("नमस्ते", SpeechDoubt.SOUND_LOST),
            hear(SpeechReading("नमस्ते"), SpeechReading(""), atTheMicrophone = SpeechDoubt.SOUND_LOST),
        )

        assertEquals(SpeechHeard.NothingRecorded, hear(SpeechReading(""), SpeechReading(""), emptyList()))
        assertEquals(0, readings)
    }

    @Test
    fun lostSoundAndSpeechWithoutWordsAreNoticed() {
        assertFalse("A steady microphone passed for one that lost sound.", speechSoundLost(240_300, 240L * SPEECH_SAMPLE_RATE))
        assertTrue(speechSoundLost(240_000, 239L * SPEECH_SAMPLE_RATE))
        assertTrue(speechSoundLost(5_000, 4L * SPEECH_SAMPLE_RATE))

        fun seconds(count: Int, level: Float) = List(count * 10) { FloatArray(SPEECH_SAMPLE_RATE / 10) { level } }
        fun words(from: Int, until: Int) =
            (from * 2 until until * 2).map { SpokenWord("शब्द", it / 2.0, it / 2.0 + 0.4, false) }
        val talk = seconds(60, 0.1f)
        assertFalse(littleWritten(talk, words(0, 60)))
        assertTrue("A minute was spoken and only its first half written.", littleWritten(talk, words(0, 30)))
        assertTrue("Two invented words hid the gap.", littleWritten(talk, words(0, 30) + words(40, 41)))
        assertFalse("A long pause is no gap.", littleWritten(seconds(30, 0.1f) + seconds(30, 0.01f), words(0, 30)))
        assertFalse("A quiet room is not a dead microphone.", microphoneWasSilent(seconds(30, 0.0001f)))
        assertFalse(microphoneWasSilent(seconds(9, 0f) + seconds(1, 0.1f) + seconds(9, 0f)))
        assertTrue(microphoneWasSilent(talk + seconds(11, 0f)))
        val torn = List(4) { seconds(2, 0.1f) + FloatArray(SPEECH_SAMPLE_RATE / 5) }.flatMap { it }
        assertTrue("Sound torn off in the middle of speech was not noticed.", microphoneWasSilent(torn))
        assertFalse("One short gap is no doubt.", microphoneWasSilent(seconds(2, 0.1f) + FloatArray(SPEECH_SAMPLE_RATE / 5) + seconds(2, 0.1f)))
        val gated = List(4) { seconds(2, 0.1f) + seconds(1, 0.005f) + FloatArray(SPEECH_SAMPLE_RATE / 5) }.flatMap { it }
        assertFalse("A phone that writes a quiet room as zeros was put in doubt.", microphoneWasSilent(gated + seconds(11, 0f)))
        assertFalse("A slow speaker is no gap.", littleWritten(talk, words(0, 60).filterIndexed { at, _ -> at % 4 == 0 }))
    }

    @Test
    fun speechAfterTheLastWrittenWordIsSaidAndTheTextStays() {
        val leadIn = speechLeadIn().size / SPEECH_SAMPLE_RATE.toDouble()
        fun seconds(count: Double, level: Float) = List((count * 10).toInt()) { FloatArray(SPEECH_SAMPLE_RATE / 10) { level } }
        val words = (0 until 10).map { SpokenWord("शब्द", it / 2.0 + leadIn, it / 2.0 + 0.5 + leadIn, false) }
        val text = "शब्द शब्द"
        fun hear(vararg after: List<FloatArray>) =
            speechHeard(seconds(5.0, 0.1f) + after.toList().flatten(), SpeechReading(text, words = words)) { error("The text was read again.") }

        val missing = SpeechHeard.Words(text, SpeechDoubt.LITTLE_WRITTEN)
        assertEquals("The words end at 5 seconds and the speech at 12.", missing, hear(seconds(7.0, 0.1f)))
        assertEquals("After a pause.", missing, hear(seconds(3.0, 0.001f), seconds(4.0, 0.08f)))
        assertEquals("A pause in the lost part hid it.", missing, hear(seconds(1.2, 0.1f), seconds(2.0, 0.001f), seconds(1.2, 0.1f)))

        val whole = SpeechHeard.Words(text)
        assertEquals(whole, hear())
        assertEquals("A breath or a knock at the end is no speech.", whole, hear(seconds(1.5, 0.1f)))
        assertEquals("An even hum of 0.7 seconds is no speech.", whole, hear(seconds(1.1, 0.001f), seconds(0.7, 0.1f)))
        assertEquals("From 0.8 seconds on any sound counts.", missing, hear(seconds(1.1, 0.001f), seconds(0.8, 0.1f)))
        assertEquals("Two short words count.", missing, hear(seconds(1.1, 0.001f), seconds(0.2, 0.1f), seconds(0.1, 0.001f), seconds(0.4, 0.1f)))
        assertEquals("A quiet room is no speech.", whole, hear(seconds(30.0, 0.04f)))

        val failed = SpeechReading(text, IllegalStateException("stopped"), words)
        listOf(seconds(0.0, 0f), seconds(30.0, 0.001f), seconds(7.0, 0.1f)).forEach { after ->
            assertEquals(
                "An engine that failed after some words is always said, whatever the loudness.",
                SpeechHeard.Words(text, SpeechDoubt.ENGINE_STOPPED),
                speechHeard(seconds(5.0, 0.1f) + after, failed) { error("The text was read again.") },
            )
        }
    }

    @Test
    fun fourSentencesWhoseEndTheSpeechPackLeftOutAreSaidToBeIncomplete() {
        val stopped = listOf(
            "hindi, four words" to Pair(
                "0.76-1.0 1.28-1.84 1.84-2.0 2.0-2.2 3.88-4.32 4.56-5.12 5.12-5.16",
                """
                62 84 101 50 84 110 138 126 129 101 133 122 149 80 106 98 69 81 131 141 46 65 134 98 72 79 121 148
                122 65 94 133 89 120 99 125 116 163 110 112 129 72 59 71 96 183 169 62 99 130 105 129 103 114 54 123
                101 101 169 97 96 52 88 88 69 110
                """,
            ),
            "bengali, only an even hum" to Pair(
                "0.76-1.6 1.6-1.8 2.08-2.12 2.4-2.88 2.88-3.52 3.52-3.56 3.84-4.48 4.48-5.2 5.2-5.56 5.84-5.88 6.16-6.2 6.48-6.52 7.32-7.8 7.8-8.52 8.52-9.12 9.12-9.48 9.76-9.8 10.24-10.28 10.72-11.52 11.52-12.04 12.32-12.36 12.96-13.0 13.44-13.48 13.92-14.08 14.08-14.56 14.56-15.2 15.2-15.88 16.48-16.52 16.96-17.32",
                """
                272 278 285 286 295 356 349 290 358 321 295 362 308 295 321 308 343 293 303 276 320 299 284 286 396
                317 282 309 292 310 328 400 290 305 316 338 338 323 301 333 285 340 296 301 331 280 371 293 391 290
                307 294 354 286 275 334 294 295 355 299 328 307 318 315 319 318 316 312 310 315 356 347 316 461 398
                459 318 384 407 305 384 369 321 307 335 300 458 323 313 371 362 367 357 316 456 423 372 308 299 305
                306 319 453 360 378 313 332 326 327 337 323 328 307 338 315 349 342 335 303 336 313 317 333 386 314
                304 294 293 309 385 412 283 440 392 346 274 277 285 326 273 315 441 321 293 310 319 328 331 323 314
                293 305 305 298 292 328 331 314 270 269 272 274 280 276 312 344 279 355 318 310 279 282 269 245 238
                238 265 302 304 311 319 325 321 316 317 327 333 312
                """,
            ),
            "hindi" to Pair(
                "0.32-0.36 0.64-1.04 1.04-1.2 1.2-1.52 1.52-1.68 1.68-1.84 1.84-2.32 2.32-2.48 2.48-2.64 2.64-3.12 3.12-3.44 3.44-3.6 3.6-3.64 3.92-4.24 4.24-4.56 4.56-4.72 4.72-5.04 5.04-5.28",
                """
                17 20 32 277 127 425 114 319 199 198 338 485 315 352 408 192 502 516 125 217 273 127 193 349 386 363
                500 290 202 263 251 249 496 142 273 255 251 392 323 202 274 185 200 152 82 456 317 450 258 27 20 21
                20 20 21 20 20 21 20 20 20 20 20 20 20 20 21 21 20 21 20 21 20 20 20 20 20 21 20 117 204 137 360 228
                78 208 187 221 146 29 279 256 114 242 130 30 48 103 32 23 22 19
                """,
            ),
            "bengali" to Pair(
                "0.76-1.6 1.6-1.8 2.08-2.12 2.4-2.88 2.88-3.52 3.52-3.56 3.84-4.48 4.48-5.24 5.24-5.6 5.88-6.24 8.08-8.12 8.4-8.44",
                """
                272 278 285 286 295 356 349 290 358 321 295 362 308 295 321 308 343 293 303 276 320 299 284 286 396
                317 282 309 292 310 328 400 290 305 316 338 338 323 301 333 285 340 296 301 331 280 371 293 391 290
                307 294 354 286 275 334 295 90 29 29 30 30 30 30 30 30 30 31 30 29 29 29 29 30 30 30 30 283 355 299
                328 307 318 315 319 318 316 312 310 315 356 347 316 461 398 459 318 384 407 305 384 369 321 307 335
                300 458 323 313 371 362 367 357 316 456 423 372 308 299 305 306 319 453 360 378 313 332 326 327 337
                323 328 307 338 315 349 342 335 303 336 313 317 333 386 314 304 294 293 309 385 412 283 440 392 346
                274 277 285 326 273 315 441 321 293 310 319 328 331 323 314 293 305 305 298 292 328 331 314 270 269
                272 274 280 276 312 344 279 355 318 310 279 282 269 245 238 238 265 302 304 311 319 325 321 316 317
                327 333 312
                """,
            ),
            "tamil" to Pair(
                "0.96-1.32 1.6-2.4",
                """
                0 48 24 17 16 15 633 1991 2115 928 1232 1178 687 282 1419 1147 800 1030 1233 1426 787 266 116 48 27
                19 22 21 1409 1545 510 800 754 688 568 1162 943 1157 1569 2023 882 1489 1217 775 911 1209 281 126 57
                28 24 173 1950 1992 2271 1250 1464 918 1863 1287 1221 1401 1220 795 1261 1255 902 690 895 2283 1183
                1657 981 934 974 478 1463 1058 408 592 844 1264 1044 560 1001 538 251 84 35 24 725 1838 1313 1048
                2077 1837 1292 1396 1074 1212 1073 1626 1785 1268 1540 1018 1389 1226 1137 605 562 1188 367 199 81
                29 727 661 966 536 395 1171 1544 1665 1055 431 614 1328 1222 833 811 1284 958 958 1144 461 1692 1240
                1354 1165 861 476 425 502 190 93 44 26 24 24 24 15 456 1761 609 892 1048 575 212 94 42 21 15 22 14
                1411 1972 813 1134 873 806 804 1321 775 1137 1154 2035 862 1337 1120 1056 484 1363 1305 926 990 1034
                1040 1310 1092 1329 748 371 743 444 236 89 39 177 1265 673 633 1920 2287 1186 1137 709 1019 841 1305
                1979 897 1188 1822 1130 919 461 850 447 250 507 1101 762 475 1419 1486 1121 1146 1404 1101 1158 1329
                1370 1148 833 879 1349 868 801 314 788 797 379 213 130 474 897 931 774 351 132 46 313 1280 1055 1078
                710 415 1078 1368 694 971 949 869 603 834 848 2122 1167 1046 884 587 414 396 181 100 58 33 22 22 20
                20 20 20 18 22 21
                """,
            ),
        )
        stopped.forEach { (language, reading) ->
            val (times, levels) = reading
            val words = times.split(" ").map { SpokenWord("शब्द", it.substringBefore("-").toDouble(), it.substringAfter("-").toDouble(), false) }
            val heard = levels.trim().split(Regex("\\s+")).map { level -> FloatArray(SPEECH_SAMPLE_RATE / 10) { level.toFloat() / 10_000 } }
            assertEquals(
                language,
                SpeechHeard.Words("शब्द", SpeechDoubt.LITTLE_WRITTEN.takeUnless { "hum" in language }),
                speechHeard(heard, SpeechReading("शब्द", words = words)) { error("The text was read again.") },
            )
        }
    }

    @Test
    fun aSavedDictationIsNamedAsEveryOtherFile() {
        val name = speechRecordingName(Instant.parse("2026-12-30T22:42:00Z"))
        assertTrue(name, name.endsWith("_2026-12-31_0412_Dictation_Recording.wav"))
    }

    @Test
    fun aKeptRecordingBelongsToOneAccountAndOutlivesTheApp() {
        val root = Files.createTempDirectory("speech-kept").toFile()
        val folder = SpeechKeptFolder(root)
        val before = File(root, "dictation-before.wav").apply { writeBytes(speechWaveHeader(0)) }

        val tape = folder.begin("asha")
        sound.forEach { tape.write(it) }
        assertEquals("A dictation under way is not a kept recording.", listOf(before.name), folder.recordings("asha").map { it.name })
        val recording = checkNotNull(tape.finish())
        assertEquals(setOf(before.name, recording.name), folder.recordings("asha").map { it.name }.toSet())
        assertTrue("Another account was shown the recording.", folder.recordings("ravi").isEmpty())

        val wave = ByteBuffer.wrap(recording.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(wave.array(), 0, 4))
        assertEquals("WAVE", String(wave.array(), 8, 4))
        assertEquals(wave.limit() - 8, wave.getInt(4))
        assertEquals(16_000, wave.getInt(24))
        assertEquals(8, wave.getInt(40))
        assertArrayEquals(
            shortArrayOf(0, 16_384, -16_384, -32_768),
            ShortArray(4) { wave.getShort(44 + it * 2) },
        )

        val cutOff = File(recording.parentFile, "dictation-cut-off.part")
        cutOff.writeBytes(speechWaveHeader(0) + speechWaveSamples(sound.first()))
        val found = folder.recordings("asha").first { it.name == "dictation-cut-off.wav" }
        assertEquals(4, ByteBuffer.wrap(found.readBytes()).order(ByteOrder.LITTLE_ENDIAN).getInt(40))

        folder.begin("ravi").apply { write(sound.first()) }.discard()
        assertTrue(folder.recordings("ravi").isEmpty())
        assertTrue("Three files were expected.", folder.recordings("asha").size == 3)
        assertTrue(root.deleteRecursively())

        fun left(count: Int) = LeftOnThisPhone(count, "recorded dictation", "recorded dictations")
        val entries = LeftOnThisPhone(2, "entry", "entries")
        assertEquals(null, leftAtSignOut(listOf(left(0))))
        assertEquals(
            "1 recorded dictation stays on this phone. Sign in to this account again to go on with it.",
            leftAtSignOut(listOf(left(1), entries.copy(count = 0))),
        )
        assertEquals(
            "2 entries, 1 unfinished form and 3 recorded dictations stay on this phone. Sign in to this account again to go on with them.",
            leftAtSignOut(listOf(entries, LeftOnThisPhone(1, "unfinished form", "unfinished forms"), left(3))),
        )
    }

    @Test
    fun wordsGoIntoTheFieldInPiecesAndEachWordOnlyOnce() {
        fun word(text: String, joins: Boolean = false) = SpokenWord(text, 0.0, 0.0, joins)
        val spoken = SpokenSoFar()
        spoken.take(SpeechUpdate(listOf(word("one"), word("two")), "thr"))
        assertEquals("one", spoken.piece())
        assertEquals("two thr", spoken.rest())
        assertEquals("The last word may still be joined to the next.", "", spoken.piece())
        spoken.take(SpeechUpdate(listOf(word(",", joins = true), word("three")), ""))
        assertEquals("two,", spoken.piece())
        assertEquals("three", spoken.rest())
        assertEquals("one two, three", spoken.whole())

        val twice = SpokenSoFar()
        twice.take(SpeechUpdate(listOf(word("আছে"), word("।.", joins = true), word("আমি")), "যাই। ."))
        assertEquals("আছে।", twice.piece())
        assertEquals("আমি যাই।", twice.rest())
        assertEquals("আছে। আমি যাই।", twice.whole())
    }

    @Test
    fun theLastHalfMinuteOfADictationIsCountedDown() {
        val longest = 4 * 60 * 1000L
        fun after(seconds: Int) = speechSecondsLeft(seconds.toLong() * SPEECH_SAMPLE_RATE, longest)
        assertEquals(listOf(null, null, 30, 1, 0), listOf(0, 209, 210, 239, 240).map(::after))
        assertEquals(
            listOf(SPEECH_MICROPHONE_HELD, "This dictation ends in 1 second. Then tap the microphone to go on.", "Listening — speak now."),
            listOf(speechHintSentence(true, 20), speechHintSentence(false, 1), speechHintSentence(false, null)),
        )
    }

    @Test
    fun aDictationCutOffByAKillIsMarkedNamedByTheTimeItWasSpokenAndSettledOnce() {
        val folder = SpeechKeptFolder(Files.createTempDirectory("speech-cut").toFile())
        val spokenAt = Instant.parse("2026-12-30T23:52:00Z")
        val finished = folder.begin("asha", "hi-IN", spokenAt).apply { write(FloatArray(5 * SPEECH_SAMPLE_RATE)) }.finish()
        assertEquals(SpeechKeptFacts("hi-IN", spokenAt, 5L, cutOff = false), speechKeptFacts(checkNotNull(finished)))

        val killed = File(finished.parentFile, "dictation-mr-IN-${spokenAt.toEpochMilli() + 1}-x.part")
        killed.writeBytes(speechWaveHeader(0) + speechWaveSamples(FloatArray(31 * SPEECH_SAMPLE_RATE)))
        val cut = folder.recordings("asha").last()
        assertEquals(SpeechKeptFacts("mr-IN", spokenAt.plusMillis(1), 31L, cutOff = true), speechKeptFacts(cut))
        assertEquals("A dictation of 31 seconds was not finished.", speechCutOffSentence(31))
        assertTrue("Another account was told of it.", folder.recordings("ravi").isEmpty())

        folder.settle(cut)
        assertEquals(listOf(false, false), folder.recordings("asha").map { speechKeptFacts(it).cutOff })
        assertEquals(listOf(5L, 31L), folder.recordings("asha").map { speechKeptFacts(it).seconds })
    }

    @Test
    fun theQuestionBeforeDeletingNamesTheRecordingInIndianTimeWhateverThePhoneIsSetTo() {
        val recording = SpeechKeptFacts("mr-IN", Instant.parse("2026-12-30T23:52:00Z"), 31L, cutOff = false)
        val phone = TimeZone.getDefault()
        try {
            listOf("UTC", "Asia/Kolkata", "America/New_York").forEach { zone ->
                TimeZone.setDefault(TimeZone.getTimeZone(zone))
                assertEquals(
                    "The dictation of 31 Dec 2026, 05:22, 31 seconds long, goes from this phone. It cannot be brought back.",
                    speechDeleteQuestion(recording),
                )
                assertTrue(zone, "2026-12-31_0522" in speechRecordingName(recording.spokenAt))
            }
        } finally {
            TimeZone.setDefault(phone)
        }
    }

    @Test
    fun aKeptRecordingIsReadBackAsItWasSpoken() {
        val wave = speechWaveHeader(8) + sound.map(::speechWaveSamples).reduce(ByteArray::plus)
        assertArrayEquals(floatArrayOf(0f, 0.5f, -0.5f, -1f), speechWaveBlocks(wave, 3).reduce(FloatArray::plus), 0.0001f)
    }
}
