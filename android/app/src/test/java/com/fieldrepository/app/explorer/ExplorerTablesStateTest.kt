package com.fieldrepository.app.explorer

import com.fieldrepository.app.explorer.data.ExplorerReport
import com.fieldrepository.app.explorer.data.ExplorerSheet
import com.fieldrepository.app.explorer.ui.ExplorerTablesMemory
import com.fieldrepository.app.explorer.ui.ExplorerTablesState
import com.fieldrepository.app.explorer.ui.TablesLoad
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ExplorerTablesStateTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Before fun forget() = ExplorerTablesMemory.clear()

    @After fun stop() = scope.cancel()

    private suspend fun until(check: () -> Boolean) = withTimeout(5_000) { while (!check()) delay(5) }

    private fun tables(api: FakeExplorerApi) = ExplorerTablesState(api, scope, owner = "u1", debounceMs = 60, busyTickMs = 1)

    private fun reports(api: FakeExplorerApi) = api.calls.filter { it.startsWith("report:") }

    private fun tablePage(offset: Int, total: Int = 450, size: Int = 200): ExplorerSheet {
        val numbers = ((offset + 1)..minOf(offset + size, total)).toList()
        return ExplorerSheet(
            name = "Tools",
            columns = listOf(JsonPrimitive("Name")),
            rows = numbers.map { listOf(JsonPrimitive("r$it")) },
            totalRows = total,
            rowNumbers = numbers,
            preview = offset + size < total,
            offset = offset,
        )
    }

    @QFeature("X6")
    @Test fun `show more rows walks the loaded rows and then the server to the last row`() = runBlocking {
        val api = FakeExplorerApi()
        api.report = { _, _ -> ExplorerReport(listOf(tablePage(0))) }
        api.reportPage = { _, _, _, offset -> ExplorerReport(listOf(tablePage(offset))) }
        val t = tables(api)
        t.show("w/a")
        until { t.load is TablesLoad.Ready }
        assertEquals(20, ExplorerTablesState.window(t.ready!!.report.sheets.first(), false, t.shown).size)
        var taps = 0
        while (ExplorerTablesState.canShowMore(t.ready!!.report.sheets.first(), false, t.shown)) {
            val before = t.shown
            t.more(t.ready!!.report.sheets.first())
            until { t.shown > before }
            taps++
            assertTrue(taps < 50)
        }
        val window = ExplorerTablesState.window(t.ready!!.report.sheets.first(), false, t.shown)
        assertEquals(450, window.size)
        assertEquals((1..450).toList(), window.map { it.second })
        assertEquals("r450", (window.last().first.first() as JsonPrimitive).content)
        assertEquals(listOf("report:w/a::json", "report:w/a::json:Tools:200", "report:w/a::json:Tools:400"), reports(api))
        assertFalse(t.rowsFailed)
    }
}
