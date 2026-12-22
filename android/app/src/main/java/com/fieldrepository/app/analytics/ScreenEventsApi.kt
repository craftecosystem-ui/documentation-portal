package com.fieldrepository.app.analytics

import android.content.Context
import com.fieldrepository.app.data.ApiClient
import com.fieldrepository.app.data.TokenStore
import kotlinx.serialization.Serializable
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Query

@Serializable
data class ScreenEventDto(
    val id: String,
    val screen: String,
    val action: String,
    val durationMs: Long? = null,
    val at: String,
)

@Serializable
data class ScreenEventBatchDto(
    val client: String,
    val appVersion: String? = null,
    val events: List<ScreenEventDto>,
)

@Serializable
data class ScreenClientFiguresDto(
    val views: Int? = null,
    val identifiedUsers: Int? = null,
    val avgDurationMs: Long? = null,
    val timeMs: Long? = null,
    val withheld: Boolean = false,
    val withheldBecause: String? = null,
)

@Serializable
data class ScreenByClientDto(
    val web: ScreenClientFiguresDto = ScreenClientFiguresDto(),
    val android: ScreenClientFiguresDto = ScreenClientFiguresDto(),
)

@Serializable
data class ScreenFiguresDto(
    val screen: String,
    val label: String = "",
    val views: Int? = null,
    val identifiedUsers: Int? = null,
    val avgDurationMs: Long? = null,
    val p50DurationMs: Long? = null,
    val timeMs: Long? = null,
    val actions: Map<String, Int>? = null,
    val byClient: ScreenByClientDto = ScreenByClientDto(),
    val withheld: Boolean = false,
    val withheldBecause: String? = null,
)

@Serializable
data class ScreenUsagePageDto(
    val client: String = "all",
    val total: Int = 0,
    val screens: List<ScreenFiguresDto> = emptyList(),
    val nextCursor: String? = null,
    val minimumIdentifiedUsers: Int = 5,
    val notes: List<String> = emptyList(),
)

@Serializable
data class ActionTopScreenDto(val screen: String, val label: String = "", val count: Int)

@Serializable
data class ActionByClientDto(val web: Int = 0, val android: Int = 0)

@Serializable
data class ActionFiguresDto(
    val action: String,
    val count: Int? = null,
    val identifiedUsers: Int? = null,
    val byClient: ActionByClientDto? = null,
    val topScreens: List<ActionTopScreenDto>? = null,
    val withheld: Boolean = false,
    val withheldBecause: String? = null,
)

@Serializable
data class ActionUsageDto(
    val client: String = "all",
    val actions: List<ActionFiguresDto> = emptyList(),
    val minimumIdentifiedUsers: Int = 5,
    val notes: List<String> = emptyList(),
)

interface ScreenEventsApi {

    @POST("usage/screen-events")
    suspend fun send(@Body batch: ScreenEventBatchDto): Response<Unit>

    @GET("usage/screen-events/screens")
    suspend fun screens(
        @Query("from") from: String,
        @Query("to") to: String,
        @Query("client") client: String,
        @Query("cursor") cursor: String? = null,
    ): ScreenUsagePageDto

    @GET("usage/screen-events/actions")
    suspend fun actions(
        @Query("from") from: String,
        @Query("to") to: String,
        @Query("client") client: String,
    ): ActionUsageDto
}

object ScreenEventsClient {
    @Volatile
    private var service: ScreenEventsApi? = null

    fun of(context: Context): ScreenEventsApi {
        service?.let { return it }
        return synchronized(this) {
            service ?: ApiClient.retrofit(TokenStore(context.applicationContext))
                .create(ScreenEventsApi::class.java)
                .also { service = it }
        }
    }
}
