package com.fieldrepository.app.questionnaire.data

import android.content.SharedPreferences
import com.fieldrepository.app.questionnaire.QFeature
import com.fieldrepository.app.questionnaire.portal.QuestionnairePortal
import com.fieldrepository.app.questionnaire.ui.FilterField
import com.fieldrepository.app.questionnaire.ui.activePills
import com.fieldrepository.app.questionnaire.ui.merged
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.File
import java.nio.file.Files

class RecordingFiltersTest {
    private fun repoRoot(): File =
        generateSequence(File(".").absoluteFile) { it.parentFile }.firstOrNull { File(it, "shared/questionnaire-chips.json").isFile }
            ?: error("shared/questionnaire-chips.json not found above ${File(".").absolutePath}")

    private val vectors: JsonObject by lazy { Json.parseToJsonElement(File(repoRoot(), "shared/questionnaire-chips.json").readText()) as JsonObject }

    private fun filtersOf(o: JsonObject): QuestionnaireFilters = o.entries.fold(QuestionnaireFilters()) { f, (k, v) ->
        f.with(k, if (v is JsonArray) v.map { it.jsonPrimitive.content } else listOf(v.jsonPrimitive.content))
    }

    private fun plain(f: QuestionnaireFilters): Map<String, List<String>> = f.values.filterValues { it.isNotEmpty() }

    @QFeature("E3")
    @Test fun `every list sends the canonical query, and reads it back`() {
        (vectors["queryCases"] as JsonArray).forEach { case ->
            case as JsonObject
            val f = filtersOf(case["filters"] as JsonObject)
            val query = case["query"]!!.jsonPrimitive.content
            assertEquals(query, f.toQuery())
            assertEquals(plain(f), plain(QuestionnaireFilters.fromQuery(query)))
        }
        val f = QuestionnaireFilters().with("dateFrom", listOf("2026-10-01")).with("dateTo", listOf("2026-10-31")).withQ("loom")
        assertEquals("a range is one filter, the text none", 1, f.activeCount)
    }

    @QFeature("E6")
    @Test fun `with no signal a list filters the rows this phone last read`() {
        val dir = Files.createTempDirectory("rows").toFile()
        var me: String? = "u1"
        val rows = OfflineRows(dir, { me })
        val json = QuestionnairePortal.json
        val r1 = json.decodeFromString(QRecording.serializer(), """{"id":"r1","capturedAt":"2026-10-20T05:00:00Z","subjects":[{"artisanId":"a1"}],"transcript":{"status":"COMPLETED","text":"the loom came from Bagru"},"chips":{"questionnaire":{"id":"f1","title":"Survey","kind":"MARKET_SURVEY"},"targets":[{"kind":"SECTION","sectionId":"secA","sectionCode":"A","sectionTitle":"Materials"}],"artisans":[{"id":"a1","name":"Giriraj"}],"sessionDate":"2026-10-20","source":"APP"}}""")
        val r2 = json.decodeFromString(QRecording.serializer(), """{"id":"r2","capturedAt":"2026-10-21T20:00:00Z","subjects":[{"artisanId":"a3","role":"PRESENT"}],"chips":{"questionnaire":{"id":"f1","title":"Survey"},"targets":[{"kind":"QUESTION","questionLineageId":"q3","sectionId":"secB","displayCode":"B1"}],"artisans":[{"id":"a3","name":"Ravi","role":"PRESENT"}],"sessionDate":"2026-10-20","capturedOn":"2026-10-22","workshop":{"id":"dw1","name":"Bagru","type":"DESIGN"},"source":"UPLOAD"}}""")
        rows.keepRecordings(listOf(r1, r2))
        fun ids(f: QuestionnaireFilters) = rows.recordings(f).map { it.id }
        val none = QuestionnaireFilters()
        assertEquals("newest first", listOf("r2", "r1"), ids(none))
        assertEquals(listOf("r2"), ids(none.with("artisanId", listOf("a3"))))
        assertEquals(listOf("r1"), ids(none.with("sectionId", listOf("secA"))))
        assertEquals(listOf("r2"), ids(none.with("questionLineageId", listOf("q3"))))
        assertEquals("the capture day counts", listOf("r2"), ids(none.with("dateFrom", listOf("2026-10-22")).with("dateTo", listOf("2026-10-22"))))
        assertEquals(listOf("r1"), ids(none.with("transcript", listOf("HAS"))))
        assertEquals(listOf("r2"), ids(none.with("transcript", listOf("NONE"))))
        assertEquals(listOf("r2"), ids(none.with("designWorkshopId", listOf("dw1"))))
        assertEquals(listOf("r2"), ids(none.with("source", listOf("UPLOAD"))))
        assertEquals("the transcript is searched", listOf("r1"), ids(none.withQ("LOOM")))
        assertEquals(listOf("r1"), ids(none.with("kind", listOf("MARKET_SURVEY"))))

        val s1 = json.decodeFromString(QSession.serializer(), """{"id":"s1","title":"Interview_2026-10-20_Bagru","sessionDate":"2026-10-20","participants":[{"artisanId":"a1","name":"Giriraj"}],"questionnaire":{"id":"f1","title":"Survey"},"source":"APP"}""")
        rows.keepSessions(listOf(s1))
        assertEquals(listOf("s1"), rows.sessions(none.with("artisanId", listOf("a1"))).map { it.id })
        assertTrue(rows.sessions(none.with("artisanId", listOf("a9"))).isEmpty())
        assertTrue("a session row cannot say its takes' sections offline", rows.sessions(none.with("sectionId", listOf("secA"))).isEmpty())
        me = "u2"
        assertTrue("another account never sees them", rows.recordings(none).isEmpty())
        dir.deleteRecursively()
    }
}
