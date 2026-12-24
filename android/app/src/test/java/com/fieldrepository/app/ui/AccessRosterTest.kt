package com.fieldrepository.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AccessRosterTest {

    @Test
    fun `loading every queue page reaches the last request`() = kotlinx.coroutines.runBlocking {
        val everyone = (1..62).map { "r$it" }
        val asked = mutableListOf<Int>()
        val fetch: suspend (Int) -> com.fieldrepository.app.data.PageResponse<String> = { page ->
            asked += page
            val rows = everyone.drop((page - 1) * 25).take(25)
            com.fieldrepository.app.data.PageResponse(rows, total = 62, page = page, pageSize = 25, pages = 3)
        }
        assertEquals(25, accessQueuePages(1, fetch).items.size)
        val all = accessQueuePages(3, fetch)
        assertEquals(everyone, all.items)
        assertEquals("r62", all.items.last())
        assertNull(accessQueueNotice(shown = all.items.size, total = 62))
        assertEquals(listOf(1, 1, 2, 3), asked)
    }
}
