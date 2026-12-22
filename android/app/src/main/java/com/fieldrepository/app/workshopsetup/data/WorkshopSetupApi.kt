package com.fieldrepository.app.workshopsetup.data

import com.fieldrepository.app.data.LocationRequest
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.data.errorBodyObject
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import retrofit2.HttpException
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface WorkshopSetupApi {
    @GET("workshops/setup/sources")
    suspend fun sources(@Query("search") search: String?): SetupSourcesDto

    @GET("workshops/setup/sources/{workshopId}/roster")
    suspend fun sourceRoster(@Path("workshopId") workshopId: String): SetupSourceRosterDto

    @GET("users/directory")
    suspend fun directory(@Query("search") search: String?): List<SetupPersonDto>

    @POST("workshops/setup/preview")
    suspend fun preview(@Body body: SetupPreviewBody): SetupPreviewDto

    @POST("workshops/setup")
    suspend fun setUp(@Body body: WorkshopSetupBody, @Header("Idempotency-Key") idempotencyKey: String): SetupResultDto

    @GET("workshops/setup/by-key/{clientKey}")
    suspend fun setUpByKey(@Path("clientKey") clientKey: String): SetupByKeyDto
}

const val REUSED_KEY_CODE = "IDEMPOTENCY_KEY_REUSED"

fun Throwable.reusedSetupKey(): Boolean {
    val http = this as? HttpException ?: return false
    if (http.code() != 422) return false
    val raw = attempt {
        val source = http.response()?.errorBody()?.source() ?: return@attempt null
        source.request(Long.MAX_VALUE)
        source.buffer.clone().readUtf8()
    }.getOrNull()
    return (errorBodyObject(raw)?.get("code") as? JsonPrimitive)?.contentOrNull == REUSED_KEY_CODE
}

@Serializable
data class SetupSourceWorkshopDto(
    val id: String,
    val title: String? = null,
    val startDate: String? = null,
    val rosterCount: Int = 0,
)

@Serializable
data class SetupSourceQuestionnaireDto(
    val id: String,
    val title: String? = null,
    val sections: Int = 0,
    val isShared: Boolean = false,
)

@Serializable
data class SetupCraftDto(val id: String, val name: String)

@Serializable
data class SetupSourcesDto(
    val workshops: List<SetupSourceWorkshopDto> = emptyList(),
    val workshopsTotal: Int = 0,
    val questionnaires: List<SetupSourceQuestionnaireDto> = emptyList(),
    val questionnairesTotal: Int? = null,
    val crafts: List<SetupCraftDto> = emptyList(),
)

@Serializable
data class SetupRosterPersonDto(
    val userId: String,
    val name: String? = null,
    val email: String? = null,
    val accessLevel: String = WorkshopSetupRules.DEFAULT_LEVEL,
)

@Serializable
data class SetupSourceRosterDto(val roster: List<SetupRosterPersonDto> = emptyList())

@Serializable
data class SetupPersonDto(
    val id: String,
    val name: String? = null,
    val email: String? = null,
    val role: String? = null,
)

@Serializable
data class SetupPreviewBody(
    val title: String,
    val startDate: String? = null,
    val endDate: String? = null,
    val place: String? = null,
    val message: String? = null,
)

@Serializable
data class SetupPreviewDto(val subject: String = "", val text: String = "")

@Serializable
data class SetupQuestionBody(val prompt: String, val isRequired: Boolean = false)

@Serializable
data class SetupSectionBody(val title: String, val questions: List<SetupQuestionBody>)

@Serializable
data class SetupBuildBody(val title: String, val sections: List<SetupSectionBody>)

@Serializable
data class SetupQuestionnaireBody(
    val cloneFromId: String? = null,
    val title: String? = null,
    val build: SetupBuildBody? = null,
)

@Serializable
data class SetupGrantBody(val userId: String, val accessLevel: String)

@Serializable
data class SetupRosterBody(
    val copyFromWorkshopId: String? = null,
    val add: List<SetupGrantBody> = emptyList(),
)

@Serializable
data class SetupPlaceholderBody(val name: String, val craftId: String? = null)

@Serializable
data class SetupAnnounceBody(val userIds: List<String>, val message: String? = null)

@Serializable
data class WorkshopSetupBody(
    val clientKey: String,
    val title: String,
    val startDate: String,
    val endDate: String? = null,
    val place: String,
    val location: LocationRequest,
    val craftIds: List<String> = emptyList(),
    val questionnaire: SetupQuestionnaireBody? = null,
    val roster: SetupRosterBody = SetupRosterBody(),
    val placeholder: SetupPlaceholderBody? = null,
    val announce: SetupAnnounceBody? = null,
)

@Serializable
data class SetupWorkshopRefDto(val id: String, val title: String? = null)

@Serializable
data class SetupByKeyDto(val workshop: SetupWorkshopRefDto)

@Serializable
data class SetupGrantDto(val userId: String, val accessLevel: String? = null)

@Serializable
data class SetupResultDto(
    val workshop: SetupWorkshopRefDto,
    val questionnaireId: String? = null,
    val roster: List<SetupGrantDto> = emptyList(),
    val placeholderArtisanId: String? = null,
    val announced: Int = 0,
    val alreadyAnnounced: Int = 0,
)
