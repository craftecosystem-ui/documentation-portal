package com.fieldrepository.app.fieldvisitreport.data

import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Streaming

interface ReportApi {
    @POST("workshops/{id}/field-visit-reports")
    suspend fun make(@Path("id") workshopId: String, @Body body: MakeReportBody): FieldVisitReport

    @GET("workshops/{id}/field-visit-reports")
    suspend fun page(@Path("id") workshopId: String, @Query("cursor") cursor: String? = null): ReportPage

    @GET("field-visit-reports/{id}")
    suspend fun report(@Path("id") reportId: String): FieldVisitReport

    @Streaming
    @GET("field-visit-reports/{id}/download")
    suspend fun download(@Path("id") reportId: String, @Query("format") format: String): Response<ResponseBody>
}
