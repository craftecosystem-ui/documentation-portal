package com.fieldrepository.app.data

import android.content.Context
import kotlinx.serialization.Serializable
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PUT
import retrofit2.http.Path

@Serializable
data class CrossPortalStatusDto(
    val enabled: Boolean = false,
    val sharedFields: String? = null,
)

@Serializable
data class SharingConsentDto(
    val granted: Boolean = true,
    val recorded: Boolean = false,
    val basis: String? = null,
    val recordedAt: String? = null,
    val linkedRecords: Int = 0,
)

@Serializable
data class SharingConsentRequest(val granted: Boolean)

interface CrossPortalSharingApi {
    @GET("cross-portal/status")
    suspend fun status(): CrossPortalStatusDto

    @GET("cross-portal/artisans/{id}/consent")
    suspend fun consent(@Path("id") id: String): SharingConsentDto

    @PUT("cross-portal/artisans/{id}/consent")
    suspend fun setConsent(@Path("id") id: String, @Body body: SharingConsentRequest): SharingConsentDto
}

class CrossPortalSharingClient(private val api: CrossPortalSharingApi) {
    suspend fun enabled(): Boolean = attempt { api.status().enabled }.getOrDefault(false)

    suspend fun status(): CrossPortalStatusDto = attempt { api.status() }.getOrDefault(CrossPortalStatusDto())
    suspend fun consent(id: String): SharingConsentDto = api.consent(id)
    suspend fun setConsent(id: String, granted: Boolean): SharingConsentDto = api.setConsent(id, SharingConsentRequest(granted))

    companion object {
        fun create(context: Context): CrossPortalSharingClient =
            CrossPortalSharingClient(
                ApiClient.retrofit(TokenStore(context.applicationContext)).create(CrossPortalSharingApi::class.java)
            )
    }
}

object SharingConsentCopy {
    const val LABEL = "Share with the Designer Portal"

    const val SHARED_FIELDS_FALLBACK = "name, local name, gender, date of birth, Pehchan card, phone number, address, place, craft and craft experience"

    fun description(sharedFields: String?): String =
        "On by default. Switch off if the artisan does not want designers to look up their ${sharedFields?.trim()?.ifBlank { null } ?: SHARED_FIELDS_FALLBACK}. Aadhaar never leaves this portal."
    const val SAVE_FAILED = "Couldn't save. Try again."

    fun status(consent: SharingConsentDto, date: String?): String {
        val links = if (consent.linkedRecords > 0) {
            " · linked to ${consent.linkedRecords} Designer Portal record${if (consent.linkedRecords == 1) "" else "s"}"
        } else ""
        if (consent.granted && consent.basis == ConsentBasis.PRETICKED_UNCHANGED.wire) {
            return "Pre-ticked, unchanged" + (date?.let { " · $it" } ?: "") + links
        }
        if (!consent.recorded) return "On by default$links"
        val head = if (consent.granted) "Agreed" else "Declined"
        return head + (date?.let { " on $it" } ?: "") + links
    }
}
