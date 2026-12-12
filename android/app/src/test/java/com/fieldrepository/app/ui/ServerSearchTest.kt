package com.fieldrepository.app.ui

import com.fieldrepository.app.data.PageResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ServerSearchTest {

    private data class Row(val id: String, val name: String)

    private fun rows(vararg names: String) = names.map { Row(it.lowercase(), it) }

    private fun page(items: List<Row>, total: Int, page: Int = 1) =
        PageResponse(items, total, page, SERVER_SEARCH_PAGE_SIZE, (total + SERVER_SEARCH_PAGE_SIZE - 1) / SERVER_SEARCH_PAGE_SIZE)

    private class FakeRoute(val all: List<Row>) {
        val calls = mutableListOf<Pair<String?, Int>>()
        var failWith: Throwable? = null
        suspend fun fetch(search: String?, page: Int): PageResponse<Row> {
            calls += search to page
            failWith?.let { throw it }
            val matching = if (search == null) all else all.filter { serverSearchMatches(it.name, search) }
            val from = (page - 1) * SERVER_SEARCH_PAGE_SIZE
            val items = matching.drop(from).take(SERVER_SEARCH_PAGE_SIZE)
            return PageResponse(items, matching.size, page, SERVER_SEARCH_PAGE_SIZE, (matching.size + 99) / 100)
        }
    }

    private fun state(route: FakeRoute) = ServerSearchState<Row>({ it.id }, { it.name }).also { s ->
        s.fetch = { search, p -> route.fetch(search, p) }
        s.scope = CoroutineScope(Dispatchers.Unconfined)
    }

    private val table = (1..2000).map { Row("a$it", "Artisan $it") }

    @Test
    fun `typing asks the server, and load more pages the matches rather than the plain list`() = runBlocking {
        val route = FakeRoute(table)
        val s = state(route)
        s.seed(page(table.take(100), 2000))
        s.updateQuery("Artisan 1")
        s.search("Artisan 1")
        assertEquals(table.count { serverSearchMatches(it.name, "Artisan 1") }, s.total)
        assertEquals(100, s.rows.size)
        s.loadMore()
        assertEquals(listOf<Pair<String?, Int>>("Artisan 1" to 1, "Artisan 1" to 2), route.calls)
        assertEquals(200, s.rows.size)
        val deep = s.rows.last()
        s.updateQuery("")
        assertTrue(s.known.any { it.id == deep.id })
        assertTrue(s.rows.none { it.id == deep.id })
    }

    @Test
    fun `offline, a search falls back to the saved rows and says so in one line`() = runBlocking {
        val route = FakeRoute(table)
        val s = state(route)
        s.cached = rows("Ram Lal", "Asha")
        route.failWith = IOException("no route to host")
        s.loadBrowse()
        assertEquals(SERVER_SEARCH_OFFLINE_NOTE, s.note)
        assertFalse(s.browseLoaded)
        assertEquals(rows("Ram Lal", "Asha"), s.rows)

        s.updateQuery("ram")
        s.search("ram")
        assertEquals(rows("Ram Lal"), s.rows)
        assertFalse(s.hasMore)
        assertEquals(SERVER_SEARCH_OFFLINE_NOTE, s.note)

        route.failWith = null
        s.retry()
        assertTrue(s.browseLoaded)
        assertNull(s.note)
    }

    @Test
    fun `only a whole list may vouch that a carried record is gone`() {
        assertEquals(CarryScopeState.LOADED, carryScopeStateFor(page(table.take(40), 40), page(table.take(3), 3)))
        assertEquals(CarryScopeState.UNAVAILABLE, carryScopeStateFor(page(table.take(100), 2000)))
        assertEquals(CarryScopeState.UNAVAILABLE, carryScopeStateFor(null))
    }
}
