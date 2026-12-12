package com.fieldrepository.app.explorer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fieldrepository.app.explorer.data.ExplorerApi
import com.fieldrepository.app.explorer.data.ExplorerCrumb
import com.fieldrepository.app.explorer.data.ExplorerDownloadsTap
import com.fieldrepository.app.explorer.data.ExplorerEntry
import com.fieldrepository.app.explorer.data.ExplorerInfo
import com.fieldrepository.app.explorer.data.ExplorerInfoField
import com.fieldrepository.app.explorer.data.ExplorerLanguage
import com.fieldrepository.app.explorer.data.ExplorerLanguages
import com.fieldrepository.app.explorer.data.ExplorerMore
import com.fieldrepository.app.explorer.data.ExplorerMoreApi
import com.fieldrepository.app.explorer.data.ExplorerOverview
import com.fieldrepository.app.explorer.data.ExplorerPeaks
import com.fieldrepository.app.explorer.data.ExplorerReport
import com.fieldrepository.app.explorer.data.ExplorerReportOptionsBody
import com.fieldrepository.app.explorer.data.ExplorerSelectionBody
import com.fieldrepository.app.explorer.data.ExplorerSheet
import com.fieldrepository.app.explorer.data.ExplorerStats
import com.fieldrepository.app.explorer.data.ExplorerStatsBody
import com.fieldrepository.app.explorer.data.ExplorerTaxonomy
import com.fieldrepository.app.explorer.data.ExplorerTranscript
import com.fieldrepository.app.explorer.data.ExplorerTranscriptList
import com.fieldrepository.app.explorer.data.ExplorerTree
import com.fieldrepository.app.explorer.data.ExplorerTypeStats
import com.fieldrepository.app.explorer.data.ExplorerView
import com.fieldrepository.app.explorer.data.ExplorerViewBody
import com.fieldrepository.app.explorer.data.ExplorerViews
import com.fieldrepository.app.explorer.data.ExplorerVisit
import com.fieldrepository.app.explorer.data.ExplorerVisitBody
import com.fieldrepository.app.explorer.ui.ExplorerScreen
import com.fieldrepository.app.transcript.data.DataTranscriptFile
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import retrofit2.Response
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class ExplorerScreenUiTest {
    @get:Rule
    val compose = createComposeRule()

    private class More : ExplorerMore {
        val visits = mutableListOf<String>()
        override suspend fun reportOptions() = ExplorerReportOptionsBody(null)
        override suspend fun saveReportOptions(body: ExplorerReportOptionsBody) = body
        override suspend fun visit(body: ExplorerVisitBody): ExplorerVisit {
            visits += body.path
            return ExplorerVisit(path = body.path, previousVisitAt = "2026-11-01T00:00:00Z", newFiles = 3, newTranscripts = 1)
        }
        var overview: ExplorerOverview? = null
        override suspend fun overview(path: String, status: String?) = overview ?: ExplorerOverview(path = path)
        var saved: ExplorerView? = null
        override suspend fun view(id: String): ExplorerView = saved ?: throw java.io.IOException("missing")
        var peaks = ExplorerPeaks()
        override suspend fun peaks(id: String) = peaks
        override suspend fun views() = ExplorerViews()
        override suspend fun saveView(body: ExplorerViewBody) = ExplorerView(id = "v1", name = body.name, path = body.path)
        override suspend fun transcripts(path: String, q: String?, status: String?, offset: Int?, sort: String?, filters: Map<String, String>) = ExplorerTranscriptList()
        override suspend fun reportSheets(path: String, status: String?, q: String?, filters: Map<String, String>) = com.fieldrepository.app.explorer.data.ExplorerReportSheets(
            path = path,
            sheets = listOf(com.fieldrepository.app.explorer.data.ExplorerReportSheetInfo(key = "tools", name = "Tools", count = 120, group = "Records", description = "Every tool")),
            extras = listOf(com.fieldrepository.app.explorer.data.ExplorerReportExtra("quotes", "Quotes")),
            locales = listOf("en", "hi"),
        )
        val shared = mutableListOf<com.fieldrepository.app.explorer.data.ExplorerShareBody>()
        override suspend fun createShare(body: com.fieldrepository.app.explorer.data.ExplorerShareBody): com.fieldrepository.app.explorer.data.ExplorerShare {
            shared += body
            return com.fieldrepository.app.explorer.data.ExplorerShare(id = "s1", url = "https://portal.example.org/report-share/tok", expiresAt = "2026-11-12T00:00:00Z")
        }
        override suspend fun shares(path: String) = com.fieldrepository.app.explorer.data.ExplorerShares()
        override suspend fun revokeShare(id: String): Response<Unit> = Response.success(Unit)
        override suspend fun goMedia(id: String, form: String) = com.fieldrepository.app.explorer.data.ExplorerGoMedia(fileName = "$id.m4a", mediaId = id)
        override suspend fun goOpen(kind: String, id: String) = com.fieldrepository.app.explorer.data.ExplorerGoOpen(kind, id)
        override suspend fun goTranscript(id: String, format: String) = com.fieldrepository.app.explorer.data.ExplorerGoTranscript(id, format)
        override suspend fun bundle(id: String) = com.fieldrepository.app.explorer.data.ExplorerBundle(id = id, label = "Bundle $id", path = "w", fileCount = 3, bytes = 3_000)
    }

    private class Fake : ExplorerApi {
        val transcriptCalls = AtomicInteger(0)
        val calls: MutableList<String> = java.util.concurrent.CopyOnWriteArrayList()
        val folder = ExplorerEntry(name = "Bagru workshop", path = "w/bagru", kind = "folder", recordType = "workshop")
        val video = ExplorerEntry(name = "Dabu.mp4", path = "w/v1", mediaId = "v1", mediaType = "VIDEO", sizeBytes = 701L * 1024 * 1024, previewPath = "/data/media/v1/preview", transcriptAvailable = false)
        val photo = ExplorerEntry(name = "Block.jpg", path = "w/p1", mediaId = "p1", mediaType = "IMAGE", sizeBytes = 2_700_000, thumbnailPath = "/data/media/p1/thumbnail")
        val audio = ExplorerEntry(
            name = "Interview.m4a", path = "w/a1", mediaId = "a1", mediaType = "AUDIO", sizeBytes = 9_000_000, transcriptAvailable = true,
            transcriptFiles = listOf(DataTranscriptFile("a.md", "md", "both", true)),
        )
        val crumbs = listOf(ExplorerCrumb("All workshops", "by-workshop"), ExplorerCrumb("Giriraj Prasad Chhipa", "w"))
        val info = ExplorerInfo(
            title = "Giriraj Prasad Chhipa",
            fields = listOf(
                ExplorerInfoField("Craft", "Dabu printing"), ExplorerInfoField("Location", "Bagru, Rajasthan"),
                ExplorerInfoField("Recorded fields", "34 of 40"), ExplorerInfoField("Review", "Approved"), ExplorerInfoField("Phone", "98"),
            ),
        )
        val taxonomies = listOf(
            ExplorerTaxonomy("workshop", "Workshop", "by-workshop", "Workshop › artisan › record.", isDefault = true),
            ExplorerTaxonomy("craft", "Craft", "by-craft", "Craft › artisan."),
        )

        var long: Int? = null
        var pageSize = 10
        var tableTotal: Int? = null
        var unfiled = false
        var sortable = false

        private fun longPage(path: String, cursor: String?, n: Int, sort: String? = null): ExplorerTree {
            val from = cursor?.toInt() ?: 0
            val until = minOf(from + pageSize, n)
            val bySize = sortable && sort?.startsWith("size") == true
            val order = if (bySize) (n downTo 1).toList() else (1..n).toList()
            val entries = order.subList(from, until).map {
                ExplorerEntry(name = "Photo $it.jpg", path = "w/q$it", mediaId = "q$it", mediaType = "IMAGE", sizeBytes = if (sortable) it * 1_000L else null)
            }
            val applied = if (sortable) com.fieldrepository.app.explorer.data.ExplorerSortApplied(if (bySize) "size" else "name", if (bySize) "desc" else "asc") else null
            return ExplorerTree(
                path = path, crumbs = crumbs, info = info, entries = entries, nextCursor = if (until < n) "$until" else null, total = n,
                taxonomies = taxonomies, taxonomy = "workshop", sort = applied, sorts = if (sortable) listOf("name", "size") else emptyList(),
            )
        }

        private fun tablePage(total: Int, offset: Int): ExplorerReport {
            val numbers = ((offset + 1)..minOf(offset + 200, total)).toList()
            return ExplorerReport(listOf(ExplorerSheet(name = "Artisans", columns = listOf(JsonPrimitive("Name")), rows = numbers.map { listOf(JsonPrimitive("Artisan $it")) }, totalRows = total, rowNumbers = numbers, preview = offset + 200 < total, offset = offset)))
        }

        override suspend fun tree(path: String, status: String?, cursor: String?, slim: Int, sort: String?, filters: Map<String, String>): ExplorerTree {
            calls += "tree:$path:${cursor.orEmpty()}:$slim"
            long?.let { return longPage(path, cursor, it, sort) }
            return if (cursor == null) {
                ExplorerTree(path = path, crumbs = crumbs, info = info, entries = listOf(folder, video, photo, audio), nextCursor = "next", total = 5, taxonomies = taxonomies, taxonomy = "workshop")
            } else {
                ExplorerTree(path = path, crumbs = crumbs, entries = listOf(ExplorerEntry(name = "Late.jpg", path = "w/p2", mediaId = "p2", mediaType = "IMAGE")), total = 5)
            }
        }

        override suspend fun locate(type: String, id: String): JsonElement = JsonObject(mapOf("path" to if (unfiled) JsonNull else JsonPrimitive("w")))
        override suspend fun transcript(id: String): ExplorerTranscript {
            transcriptCalls.incrementAndGet()
            return ExplorerTranscript(mediaId = id, content = "**Giriraj** Clay and gum.")
        }
        override suspend fun stats(path: String, include: String?, filters: Map<String, String>): ExplorerStats {
            calls += "stats:$path"
            return ExplorerStats(files = 926, bytes = 7_150_000_000, byType = mapOf("videos" to ExplorerTypeStats(57, 3_650_000_000), "images" to ExplorerTypeStats(869, 3_500_000_000)))
        }
        override suspend fun selectionStats(body: ExplorerStatsBody): ExplorerStats {
            calls += "stats-selection:${body.paths}:${body.mediaIds}"
            return ExplorerStats(files = 12, bytes = 40_000_000)
        }
        val reportQueries = mutableListOf<String?>()
        override suspend fun reportJson(path: String, q: String?, format: String, sheet: String?, offset: Int?, filters: Map<String, String>): ExplorerReport {
            tableTotal?.let { total ->
                calls += "report:${offset ?: 0}"
                return tablePage(total, offset ?: 0)
            }
            reportQueries += q
            val rows = listOf(listOf(JsonPrimitive("Giriraj"), JsonPrimitive("Bagru")), listOf(JsonPrimitive("Meena"), JsonPrimitive("Sanganer")))
            val matched = if (q == null) rows else rows.filter { r -> r.any { it.content.contains(q, ignoreCase = true) } }
            return ExplorerReport(listOf(ExplorerSheet(name = "Artisans", columns = listOf(JsonPrimitive("Name"), JsonPrimitive("Place")), rows = matched, totalRows = 2, matchedRows = matched.size)))
        }
        override suspend fun languages() = ExplorerLanguages(listOf(ExplorerLanguage("hi", "Hindi", 3), ExplorerLanguage("raj", "Rajasthani", 1)))
        override suspend fun manifestStream(path: String, include: String?, stream: Int): Response<ResponseBody> = Response.success("".toResponseBody(null))
        override suspend fun selectionManifestStream(body: ExplorerSelectionBody): Response<ResponseBody> = Response.success("".toResponseBody(null))
        override suspend fun media(id: String, format: String?, fallback: String?, range: String?): Response<ResponseBody> = Response.success("".toResponseBody(null))
        override suspend fun path(path: String, range: String?): Response<ResponseBody> = Response.success("".toResponseBody(null))
    }

    private val more = More()

    @Before fun fakes() {
        com.fieldrepository.app.explorer.ui.ExplorerTablesMemory.clear()
        ExplorerMoreApi.override = more
    }

    @After fun reset() {
        ExplorerMoreApi.override = null
    }

    private val sections = mutableListOf<String>()

    private fun show(
        fake: Fake,
        fontScale: Float? = null,
        width: Int? = null,
        start: String = "w",
        search: @androidx.compose.runtime.Composable (onOpen: (String, String, String) -> Unit) -> Unit = { Text("search-slot", modifier = Modifier.testTag("explorer.search.slot")) },
    ) {
        compose.setContent {
            MaterialTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale ?: density.fontScale)) {
                    val body: @androidx.compose.runtime.Composable () -> Unit = {
                        ExplorerScreen(
                            onBack = {},
                            api = fake,
                            more = more,
                            startPath = start,
                            onOpenSection = { artisan, key -> sections += "$artisan:$key" },
                            search = search,
                        )
                    }
                    if (width != null) Box(Modifier.requiredWidth(width.dp)) { body() } else body()
                }
            }
        }
        compose.waitUntil(5_000) { fake.calls.any { it.startsWith("tree:$start") } }
        compose.waitForIdle()
    }

    private fun tryScroll(tag: String): Boolean {
        compose.waitForIdle()
        return runCatching { compose.onNodeWithTag("explorer.tree").performScrollToNode(hasTestTag(tag)) }.isSuccess
    }

    private fun scrollTo(tag: String, timeoutMillis: Long = 10_000) {
        compose.waitUntil(timeoutMillis) { tryScroll(tag) }
        compose.waitForIdle()
    }

    private fun reach(tag: String, timeoutMillis: Long = 60_000) {
        compose.waitUntil(timeoutMillis) {
            if (tryScroll(tag)) {
                true
            } else {
                tryScroll("explorer.more")
                false
            }
        }
        compose.waitForIdle()
    }

    @QFeature("X1")
    @Test fun theShowingLineLoadsMoreUntilEntryThirtyOneOfThirtyOne() {
        val fake = Fake().apply { long = 31 }
        show(fake)
        reach("explorer.file.q31")
        compose.onNodeWithTag("explorer.file.q31").assertExists()
        assertTrue(listOf(10, 20, 30).all { at -> fake.calls.contains("tree:w:$at:1") })
        compose.onNodeWithTag("explorer.shown", useUnmergedTree = true).assertDoesNotExist()
    }

    @QFeature("X6")
    @Test fun reportOptionsListTheServerSheetsExtrasAndLanguageAndMakeALiveLink() {
        val fake = Fake()
        show(fake)
        scrollTo("explorer.report")
        compose.onNodeWithTag("explorer.report").performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag("explorer.report.extra.quotes")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("explorer.report.sheet.Tools").assertExists()
        compose.onNodeWithTag("explorer.seg.locale.hi").assertExists()
        compose.onNodeWithTag("explorer.report.pack").assertExists()
        compose.onNodeWithTag("explorer.report.sheet").performScrollToNode(hasTestTag("explorer.share.create"))
        compose.onNodeWithTag("explorer.share.create").performClick()
        compose.waitUntil(5_000) { more.shared.isNotEmpty() }
        assertEquals("w", more.shared.first().path)
        assertEquals(7, more.shared.first().expiresInDays)
    }
}
