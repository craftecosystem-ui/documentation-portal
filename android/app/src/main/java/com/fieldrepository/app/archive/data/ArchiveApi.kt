package com.fieldrepository.app.archive.data

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface ArchiveApi {
    @POST("archive/ask")
    suspend fun ask(@Body body: ArchiveAskBody): ArchiveAnswer

    @GET("archive/answers")
    suspend fun answers(
        @Query("scopeKind") scopeKind: String? = null,
        @Query("scopeId") scopeId: String? = null,
        @Query("cursor") cursor: String? = null,
        @Query("limit") limit: Int? = null,
    ): ArchiveAnswerPage

    @GET("archive/answers/{id}")
    suspend fun answer(@Path("id") id: String): ArchiveAnswer

    @PATCH("archive/answers/{id}")
    suspend fun share(@Path("id") id: String, @Body body: ArchiveShareBody): ArchiveAnswer

    @DELETE("archive/answers/{id}")
    suspend fun delete(@Path("id") id: String): Response<Unit>
}
