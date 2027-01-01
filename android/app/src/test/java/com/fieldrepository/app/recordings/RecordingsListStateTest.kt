package com.fieldrepository.app.recordings

import androidx.compose.runtime.saveable.SaverScope
import com.fieldrepository.app.recordings.data.RecordingsShown
import com.fieldrepository.app.recordings.ui.RecordingsListState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class RecordingsListStateTest {
    private fun searched() = RecordingsListState(RecordingsShown.ALL).apply {
        typed = "proof"
        status = "ready"
        page = 2
    }

    private fun place(state: RecordingsListState) = listOf(state.shown, state.typed, state.status, state.page)

    @Test
    fun `opening a recording keeps the place in the list`() {
        val state = searched()
        state.leftForOne()
        assertEquals(listOf(RecordingsShown.ALL, "proof", "ready", 2), place(state))
    }

    @Test
    fun `leaving the page starts the next visit afresh`() {
        val state = searched()
        state.clear()
        assertEquals(listOf(RecordingsShown.MINE, "", "", 1), place(state))
        assertFalse(state.filtered)
    }

    @Test
    fun `the place comes back when the screen is built again`() {
        val saved = with(RecordingsListState.Saver) { SaverScope { true }.save(searched()) }!!
        assertEquals(listOf(RecordingsShown.ALL, "proof", "ready", 2), place(RecordingsListState.Saver.restore(saved)!!))
    }
}
