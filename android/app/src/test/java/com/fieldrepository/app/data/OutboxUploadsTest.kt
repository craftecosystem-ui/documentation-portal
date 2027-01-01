package com.fieldrepository.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OutboxUploadsTest {
    private val seen = mapOf("a" to OutboxFile("one.m4a", 100), "b" to OutboxFile("two.m4a", 300), "c" to OutboxFile("three.m4a", 50))

    private fun Map<String, OutboxFile>.saved(vararg paths: String) = mapValues { (path, file) -> file.copy(saved = path in paths) }

    @Test fun `a file taken out of the outbox is not called saved`() {
        val left = outboxSeen(seen.saved("a"), waiting = emptyMap(), held = setOf("c"))
        assertEquals(setOf("a", "c"), left.keys)
        val tally = outboxTally(left, waiting = emptySet(), held = setOf("c"), sent = emptyMap())
        assertEquals(1, tally.saved)
        assertEquals(listOf("three.m4a"), tally.held)
    }

    @Test fun `a file already saved stays saved while another one joins`() {
        val now = outboxSeen(seen.saved("a", "b", "c"), waiting = mapOf("d" to OutboxFile("four.m4a", 10)), held = emptySet())
        assertEquals("3 of 4 saved", OutboxUploadText.saved(outboxTally(now, setOf("d"), emptySet(), emptyMap())))
    }

    @Test fun `a file counts as saved only when it has left the outbox`() {
        val tally = outboxTally(seen.saved("a"), waiting = setOf("b", "c"), held = emptySet(), sent = mapOf("b" to 150L))
        assertEquals("1 of 3 saved", OutboxUploadText.saved(tally))
        assertEquals(2, tally.waiting)
        assertEquals(250L, tally.sentBytes)
        assertEquals(450L, tally.totalBytes)
    }

    @Test fun `a file sent to its last byte is not saved yet`() {
        val tally = outboxTally(seen.saved("a", "c"), waiting = setOf("b"), held = emptySet(), sent = mapOf("b" to 900L))
        assertEquals(2, tally.saved)
        assertEquals(1f, tally.fraction)
    }

    @Test fun `a file the server refused is named`() {
        val tally = outboxTally(seen.saved("a", "c"), waiting = emptySet(), held = setOf("b"), sent = emptyMap())
        assertEquals("2 of 3 saved", OutboxUploadText.ended(tally))
        assertEquals("2 of 3 saved", OutboxUploadText.progress(tally))
        assertEquals("two.m4a wasn't saved.", OutboxUploadText.held(tally.held))
        assertNull(OutboxUploadText.held(emptyList()))
    }

    @Test fun `one file tells how much of it is sent`() {
        val one = outboxTally(mapOf("a" to OutboxFile("one.m4a", 2048)), waiting = setOf("a"), held = emptySet(), sent = mapOf("a" to 1024L))
        assertEquals("Uploading", OutboxUploadText.title(one))
        assertEquals(OutboxUploadText.moved(one), OutboxUploadText.progress(one))
    }

    @Test fun `the end names the count`() {
        assertEquals("3 files saved", OutboxUploadText.ended(outboxTally(seen.saved("a", "b", "c"), emptySet(), emptySet(), emptyMap())))
    }

    @Test fun `a name is the file's own and never the number of the picker`() {
        assertEquals("visit.m4a", fileNameFromSegment("primary:Download/visit.m4a"))
        assertNull(fileNameFromSegment("msf:1000021"))
        assertNull(fileNameFromSegment("1000021"))
        assertNull(fileNameFromSegment(null))
    }

    @Test fun `a name carries no path and no hidden characters`() {
        assertEquals("passwd", plainFileName("../../etc/passwd"))
        assertEquals("talk.m4a", plainFileName("C:\\Users\\a\\talk.m4a"))
        assertEquals("talk4pm.exe", plainFileName("talk\u202e4pm.exe"))
    }
}
