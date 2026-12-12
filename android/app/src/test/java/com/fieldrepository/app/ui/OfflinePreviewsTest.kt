package com.fieldrepository.app.ui

import com.fieldrepository.app.data.PreviewCache
import org.junit.Assert.assertEquals
import org.junit.Test

class OfflinePreviewsTest {
    private class Harness(var ticket: PreviewCache.Ticket? = PreviewCache.Ticket("user-a", 3)) {
        val pending = ArrayList<suspend () -> Unit>()
        val stored = ArrayList<Triple<PreviewCache.Ticket, String, Int>>()
        var encodes = 0
        val keeper = PreviewKeeper(
            mediaId = "media-1",
            ticket = { ticket },
            launch = { pending += it },
            store = { t, id, bytes -> stored += Triple(t, id, bytes.size) }
        )

        fun offer(alreadyHeld: Boolean = false) = keeper.offer(alreadyHeld) { encodes++; ByteArray(5) }

        fun runPending() = kotlinx.coroutines.runBlocking { pending.toList().forEach { it() }; pending.clear() }
    }

    @Test
    fun `the write goes to the account signed in when the image loaded`() {
        val h = Harness()
        h.offer()
        h.ticket = PreviewCache.Ticket("user-b", 4)
        h.runPending()
        assertEquals("user-a", h.stored.single().first.account)
    }

    @Test
    fun `nothing is written when the device already holds the preview or nobody is signed in`() {
        val held = Harness()
        held.offer(alreadyHeld = true)
        held.runPending()
        assertEquals(0, held.encodes)

        val signedOut = Harness(ticket = null)
        signedOut.offer()
        signedOut.runPending()
        assertEquals(0, signedOut.encodes)
        signedOut.ticket = PreviewCache.Ticket("user-a", 1)
        signedOut.offer()
        signedOut.runPending()
        assertEquals(1, signedOut.stored.size)
    }
}
