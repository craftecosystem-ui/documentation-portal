package com.fieldrepository.app.explorer

import com.fieldrepository.app.explorer.data.ExplorerJson
import com.fieldrepository.app.explorer.data.ExplorerSort
import com.fieldrepository.app.explorer.data.ExplorerSorts
import com.fieldrepository.app.explorer.data.ExplorerTranscriptList
import com.fieldrepository.app.explorer.data.ExplorerTree
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExplorerSortTest {
    @QFeature("X1")
    @Test fun `responses carry the applied sort and the offered keys, and older servers parse without them`() {
        val fresh = ExplorerJson.decodeFromString(ExplorerTree.serializer(), """{"path":"w","entries":[],"sort":{"key":"recorded","dir":"asc"},"sorts":["name","recorded"]}""")
        assertEquals(ExplorerSort("recorded", "asc"), fresh.sort?.toSort())
        assertEquals(listOf("name", "recorded"), fresh.sorts)
        val old = ExplorerJson.decodeFromString(ExplorerTree.serializer(), """{"path":"w","entries":[]}""")
        assertNull(old.sort)
        assertTrue(old.sorts.isEmpty())
        val list = ExplorerJson.decodeFromString(ExplorerTranscriptList.serializer(), """{"items":[],"sort":{"key":"folder","dir":"asc"},"sorts":["folder","name"]}""")
        assertEquals(ExplorerSorts.TRANSCRIPTS, list.sort?.toSort())
    }
}
