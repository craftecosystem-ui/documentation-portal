package com.fieldrepository.app.data

import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class CoverageSummaryTest {
    private val body = """
        {"asOf":"2026-10-18T00:00:00Z",
         "register":{"lgdAsOf":"2026-10-18","listVersion":1,"districtCount":795,"stateCount":36},
         "filters":{"level":"STATE","craftCode":[],"scheme":[],"fy":[],"stateLgd":null},
         "units":[
          {"stateLgd":8,"districtLgd":null,"state":"Rajasthan","district":null,"polygon":"STATE",
           "counts":{"designWorkshops":0,"workshops":2,"artisans":14,"crafts":2,"products":5,"tools":3,"media":40},
           "peer":null,"craftCodes":["ajrakh"],"clusters":[]},
          {"stateLgd":32,"districtLgd":null,"state":"Goa","district":null,"polygon":"STATE",
           "counts":{"workshops":1,"artisans":1,"crafts":1,"products":0,"tools":0,"media":0}}
         ],
         "markers":[],"markersTruncated":false,
         "gaps":{
          "craftsNeverDocumented":[{"code":"bidri","name":"Bidri"},{"code":"pattachitra","name":"Pattachitra"}],
          "districtsWithoutWorkshop":{"count":3,"byState":[
           {"stateLgd":8,"state":"Rajasthan","total":33,"without":[
            {"lgd":99,"name":"Barmer"}]},
           {"stateLgd":21,"state":"Odisha","total":2,"without":[{"lgd":350,"name":"Angul"},{"lgd":351,"name":"Balangir"}]}
          ]},
          "statesWithoutWorkshop":[{"lgd":21,"name":"Odisha"}]},
         "unmatched":{"count":0},
         "truncated":false}
    """.trimIndent()

    @Test
    fun theStateLevelAnswerDecodesAndFoldsIntoRows() {
        val dto = ApiClient.json.decodeFromString(CoverageDto.serializer(), body)
        val summary = coverageSummary(dto)

        assertEquals(2, summary.craftsNeverDocumented)
        assertEquals(3, summary.districtsWithoutWorkshop)
        assertFalse(summary.isEmpty)
        assertEquals(listOf("Goa", "Odisha", "Rajasthan"), summary.states.map { it.name }.sorted())

        val goa = summary.states.first()
        assertEquals("Goa", goa.name)
        assertNull(goa.total)
        assertEquals("Every district has a workshop", CoverageCopy.districts(goa))

        val rajasthan = summary.states.single { it.name == "Rajasthan" }
        assertEquals(32, rajasthan.withWorkshop)
        assertEquals("32 of 33 districts with a workshop", CoverageCopy.districts(rajasthan))
        assertEquals(64, rajasthan.records)
        assertEquals("64 records", CoverageCopy.records(rajasthan.records))

        assertEquals(listOf("Goa", "Rajasthan", "Odisha"), summary.states.map { it.name })
        assertEquals("Crafts never documented: 2", CoverageCopy.crafts(summary.craftsNeverDocumented))
    }

    private fun recordingApi(sent: MutableList<HttpUrl>, reply: String): FieldRepositoryApi {
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                sent += chain.request().url
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(reply.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()
        return Retrofit.Builder()
            .baseUrl("https://field-repository.invalid/api/")
            .client(client)
            .addConverterFactory(ApiClient.json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(FieldRepositoryApi::class.java)
    }

    @Test
    fun theRepositorySendsTheWebQuery() = runBlocking {
        val sent = mutableListOf<HttpUrl>()
        val repository = FieldRepository(recordingApi(sent, body), unopenedTokenStore())

        val all = repository.coverage()
        assertEquals("/api/map/coverage", sent.last().encodedPath)
        assertNull(sent.last().query)
        assertEquals(2, all.units.size)

        repository.coverage(
            CoverageQuery(level = CoverageLevel.STATE, craftCode = listOf("ajrakh", "bidri"), fy = listOf(2025), stateLgd = 8)
        )
        val url = sent.last()
        assertEquals("STATE", url.queryParameter("level"))
        assertEquals("ajrakh,bidri", url.queryParameter("craftCode"))
        assertEquals("2025", url.queryParameter("fy"))
        assertEquals("8", url.queryParameter("stateLgd"))
    }

    @Test
    fun aUnitsRecordsAreAskedForUnderTheMapsFilters() = runBlocking {
        val sent = mutableListOf<HttpUrl>()
        val repository = FieldRepository(recordingApi(sent, """{"buckets":{"artisans":{"total":1,"items":[{"id":"a1","title":"Asha","href":"/artisans/a1"}]}}}"""), unopenedTokenStore())

        val page = repository.coverageUnitRecords(
            stateLgd = 8,
            districtLgd = 99,
            query = CoverageQuery(craftCode = listOf("ajrakh"), stateLgd = 8),
            bucket = "artisans",
            cursor = "c1"
        )
        val url = sent.last()
        assertEquals("/api/map/coverage/units/8/99/records", url.encodedPath)
        assertEquals("ajrakh", url.queryParameter("craftCode"))
        assertNull(url.queryParameter("stateLgd"))
        assertEquals("artisans", url.queryParameter("bucket"))
        assertEquals("c1", url.queryParameter("cursor"))
        assertEquals("Asha", page.buckets.getValue("artisans").items.single().title)

        repository.coverageUnitRecords(8, 99, CoverageQuery(level = CoverageLevel.STATE))
        assertEquals("/api/map/coverage/units/8/0/records", sent.last().encodedPath)
    }
}
