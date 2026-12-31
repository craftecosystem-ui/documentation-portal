package com.fieldrepository.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class NoteRowsTest {
    @Test
    fun aNoteThatComesLateIsShownAndTypingAddsToIt() {
        val restored = noteRowsFor(listOf(""), "a minute of speech\n\nsecond")
        assertEquals(listOf("a minute of speech", "second"), restored)
        val typed = listOf(restored[0] + " more", restored[1])
        assertSame(typed, noteRowsFor(typed, joinNotes(typed)))
        assertEquals("a minute of speech more\n\nsecond", joinNotes(typed))
    }

    @Test
    fun aSavedRecordsNoteGivesWayToTheUnsavedOneRestoredAfterIt() {
        val fromTheServer = noteRowsFor(emptyList(), "server note")
        assertEquals(listOf("server note"), fromTheServer)
        val restored = noteRowsFor(fromTheServer, "server note, and what was added")
        assertEquals(listOf("server note, and what was added"), restored)
        assertEquals("server note, and what was added. More", joinNotes(restored.map { "$it. More" }))
    }

    @Test
    fun anEmptyRowAndAHalfTypedWordStayWhileOneWrites() {
        listOf(listOf("first", ""), listOf("", "second"), listOf("first ", "")).forEach { rows ->
            assertSame(rows, noteRowsFor(rows, joinNotes(rows)))
        }
    }

    @Test
    fun aClearedNoteStaysClearedAndOneRowIsAlwaysThere() {
        assertEquals(listOf(""), noteRowsFor(listOf(""), ""))
        assertEquals(listOf(""), noteRowsFor(listOf("first"), ""))
        assertEquals(listOf(""), noteRowsFor(emptyList(), ""))
    }
}
