package com.fieldrepository.app.ui

import com.fieldrepository.app.data.OutboxDuplicateCandidate
import com.fieldrepository.app.data.OutboxKind
import com.fieldrepository.app.data.PendingEntry
import org.junit.Assert.assertEquals
import org.junit.Test

class OutboxTrayReloadTest {
    private fun entry(id: String, failure: String? = null, held: Boolean = false) = PendingEntry(
        id = id,
        type = "artisan",
        payloadJson = """{"name":"$id"}""",
        label = id,
        createdAt = "2026-10-19T09:00:00Z",
        kind = OutboxKind.CREATE,
        failure = failure,
        duplicateCandidates = if (held) listOf(OutboxDuplicateCandidate("a1", "Meena Devi", "Bhuj")) else emptyList()
    )

    private val refusedOne = entry("Meena", failure = "Aadhaar is already registered.")

    @Test
    fun a_read_keeps_only_refused_entries_that_are_not_duplicate_holds() {
        val queue = listOf(refusedOne, entry("Queued"), entry("Held", failure = "Not saved yet.", held = true))
        assertEquals(listOf(refusedOne), refusedAfterRead(null, Result.success(queue)))
    }
}
