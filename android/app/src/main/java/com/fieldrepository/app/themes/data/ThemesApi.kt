package com.fieldrepository.app.themes.data

import kotlinx.serialization.json.JsonObject
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Streaming

interface ThemesApi {

    @GET("themes/codebooks")
    suspend fun codebooks(
        @Query("scope") scope: String? = null,
        @Query("scopeId") scopeId: String? = null,
        @Query("mediaId") mediaId: String? = null,
        @Query("archived") archived: Boolean? = null,
        @Query("q") q: String? = null,
        @Query("cursor") cursor: String? = null,
    ): CodebookList

    @POST("themes/codebooks")
    suspend fun createCodebook(@Body body: CodebookCreateBody): CodebookDetail

    @GET("themes/codebooks/{codebookId}")
    suspend fun codebook(@Path("codebookId") codebookId: String): CodebookDetail

    @PATCH("themes/codebooks/{codebookId}")
    suspend fun updateCodebook(@Path("codebookId") codebookId: String, @Body body: CodebookPatchBody): CodebookDetail

    @POST("themes/codebooks/{codebookId}/themes")
    suspend fun createTheme(@Path("codebookId") codebookId: String, @Body body: ThemeCreateBody): ThemeOut

    @PATCH("themes/{themeId}")
    suspend fun updateTheme(@Path("themeId") themeId: String, @Body body: JsonObject): ThemeOut

    @GET("themes/options")
    suspend fun options(@Query("kind") kind: String, @Query("q") q: String? = null): ThemeOptionList

    @GET("themes/tags")
    suspend fun tags(
        @Query("mediaId") mediaId: String? = null,
        @Query("answerId") answerId: String? = null,
        @Query("themeId") themeId: String? = null,
        @Query("codebookId") codebookId: String? = null,
        @Query("status") status: String? = null,
        @Query("cursor") cursor: String? = null,
        @Query("limit") limit: Int? = null,
    ): TagPage

    @POST("themes/tags")
    suspend fun tagPassage(@Body body: PassageTagBody): TagOut

    @POST("themes/tags")
    suspend fun tagAnswer(@Body body: AnswerTagBody): TagOut

    @POST("themes/tags/{tagId}/decision")
    suspend fun decide(@Path("tagId") tagId: String, @Body body: TagDecisionBody): TagOut

    @DELETE("themes/tags/{tagId}")
    suspend fun deleteTag(@Path("tagId") tagId: String): Response<Unit>

    @POST("themes/codebooks/{codebookId}/suggestions")
    suspend fun suggest(@Path("codebookId") codebookId: String, @Body body: SuggestionCreateBody): SuggestionRun

    @GET("themes/suggestions/{runId}")
    suspend fun suggestionRun(@Path("runId") runId: String): SuggestionRun

    @GET("themes/codebooks/{codebookId}/matrix")
    suspend fun matrix(@Path("codebookId") codebookId: String, @Query("cursor") cursor: String? = null): ThemeMatrix

    @GET("themes/codebooks/{codebookId}/matrix/cell")
    suspend fun matrixCell(
        @Path("codebookId") codebookId: String,
        @Query("themeId") themeId: String,
        @Query("row") row: String,
    ): MatrixCellQuotes

    @GET("themes/codebooks/{codebookId}/recordings")
    suspend fun recordings(
        @Path("codebookId") codebookId: String,
        @Query("q") q: String? = null,
        @Query("cursor") cursor: String? = null,
    ): ThemeRecordingPage

    @GET("themes/codebooks/{codebookId}/answers")
    suspend fun answers(
        @Path("codebookId") codebookId: String,
        @Query("interviewId") interviewId: String? = null,
        @Query("cursor") cursor: String? = null,
    ): ThemeAnswerPage

    @Streaming
    @GET("themes/codebooks/{codebookId}/export")
    suspend fun export(@Path("codebookId") codebookId: String, @Query("format") format: String): Response<ResponseBody>
}
