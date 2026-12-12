package com.fieldrepository.app.transcript

import com.fieldrepository.app.transcript.data.TranscriptPreview
import com.fieldrepository.app.transcript.data.TranscriptPreviewDto
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptPreviewTest {
    private val contract get() = TranscriptContractTest.contract
    private val fixtures: JsonObject get() = contract["fixtures"]!!.jsonObject

    @Test fun `every preview case of the contract`() {
        val cases = fixtures["preview"]!!.jsonObject["cases"]!!.jsonArray
        assertTrue(cases.size >= 5)
        for (case in cases) {
            val c = case.jsonObject
            val name = c["name"]!!.jsonPrimitive.content
            val got = if (c["markdown"] != null) {
                TranscriptPreview.fromMarkdown(c["markdown"]!!.jsonPrimitive.content)
            } else {
                TranscriptPreview.preview(c["turns"]!!.jsonArray.map { t ->
                    val o = t.jsonObject
                    TranscriptPreview.Turn(o["speakerKey"]?.jsonPrimitive?.content, o["speaker"]?.jsonPrimitive?.content, o["text"]!!.jsonPrimitive.content)
                })
            }
            val expected = c["expected"]!!.let { if (it is JsonNull) null else TranscriptContractTest.json.decodeFromJsonElement(TranscriptPreviewDto.serializer(), it) }
            assertEquals(name, expected, got)
        }
    }
}
