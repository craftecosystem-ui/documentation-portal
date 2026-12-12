package com.fieldrepository.app.explorer

import com.fieldrepository.app.explorer.data.ExplorerCache
import com.fieldrepository.app.explorer.data.ExplorerEntry
import com.fieldrepository.app.explorer.data.ExplorerTree
import com.fieldrepository.app.explorer.ui.ExplorerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExplorerStateTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))

    @After fun stop() = scope.cancel()

    private fun state(api: FakeExplorerApi, cache: ExplorerCache? = null, online: Boolean = true, fallbackMs: Long = 200) = ExplorerState(
        api = api,
        scope = scope,
        cache = cache,
        rootName = "Repository",
        defaultStatus = null,
        statusParamOf = { it },
        online = { online },
        fallbackMs = fallbackMs,
    )

    private suspend fun until(check: () -> Boolean) = withTimeout(5_000) { while (!check()) delay(10) }

    private fun file(id: String) = ExplorerEntry(name = "$id.m4a", path = "w/$id", mediaId = id, mediaType = "AUDIO", transcriptAvailable = true)

    @QFeature("X8")
    @Test fun `pages of a long folder are appended and the cursor ends`() = runBlocking {
        val api = FakeExplorerApi()
        api.trees = { path, _, cursor ->
            when (cursor) {
                null -> ExplorerTree(path = path, entries = (1..3).map { file("a$it") }, nextCursor = "p2", total = 5, truncated = true)
                else -> ExplorerTree(path = path, entries = (4..5).map { file("a$it") }, nextCursor = null, total = 5)
            }
        }
        val s = state(api)
        s.open("w")
        until { s.entries.size == 3 }
        assertEquals("p2", s.cursor)
        s.loadMore()
        until { s.entries.size == 5 }
        assertNull(s.cursor)
        assertEquals(listOf("tree:w::", "tree:w::p2"), api.calls)
    }
}
