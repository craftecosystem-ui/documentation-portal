package com.fieldrepository.app.recording

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RecoveryScannerTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun draft(key: String, bytes: Int, queued: Boolean = false): RecordingDraft {
        val adts = File(tmp.root, "$key.aac").apply { if (bytes > 0) writeBytes(ByteArray(bytes)) }
        return RecordingDraft(key, "c-1", "q", adts.absolutePath, "2026-07-01T10:0${key.last()}:00Z", label = "Section D", queued = queued)
    }

    @Test
    fun `a cut-short take is offered, the running and queued ones are not`() {
        val drafts = listOf(draft("k1", 64_000), draft("k2", 64_000), draft("k3", 64_000, queued = true), draft("k4", 0))
        assertEquals(listOf("k1"), RecoveryScanner.recoverable(drafts, activeClipKey = "k2").map { it.clientClipKey })
        assertEquals(listOf("k4"), RecoveryScanner.empty(drafts, activeClipKey = "k2").map { it.clientClipKey })
    }

    @Test
    fun `a cut-short take is offered only to the person who recorded it`() {
        val drafts = listOf(draft("k1", 64_000).copy(recordedBy = "asha"), draft("k2", 64_000), draft("k3", 64_000).copy(sessionKey = "gone"))
        val owners = mapOf("c-1" to "asha")
        fun offered(me: String) = RecoveryScanner.recoverableBy(me, drafts, null, owners).map { it.clientClipKey }
        assertEquals(listOf("k1", "k2", "k3"), offered("asha"))
        assertEquals("one without any owner stays anybody's", listOf("k3"), offered("bina"))
        assertEquals(listOf("k1", "k2"), RecoveryScanner.ofOthers("bina", drafts, null, owners).map { it.clientClipKey })
    }
}
