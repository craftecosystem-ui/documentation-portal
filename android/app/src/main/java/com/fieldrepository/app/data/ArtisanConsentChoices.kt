package com.fieldrepository.app.data

import kotlinx.serialization.Serializable

@Serializable
data class ArtisanConsentAnswer(
    val purpose: String,
    val state: String,
    val basis: String,
)

data class ConsentChoice(val on: Boolean = true, val touched: Boolean = false) {
    fun chosen(next: Boolean): ConsentChoice = ConsentChoice(on = next, touched = true)
}

fun consentEntry(purpose: ConsentPurpose, choice: ConsentChoice): ArtisanConsentAnswer =
    ArtisanConsentAnswer(
        purpose = purpose.wire,
        state = (if (choice.on) ConsentState.GRANTED else ConsentState.REFUSED).wire,
        basis = (if (choice.touched) ConsentBasis.VERBAL_RECORDED else ConsentBasis.PRETICKED_UNCHANGED).wire,
    )

fun artisanConsentEntries(transcribe: ConsentChoice, share: ConsentChoice?): List<ArtisanConsentAnswer> =
    listOfNotNull(
        consentEntry(ConsentPurpose.EXTERNAL_PROCESSING, transcribe),
        share?.let { consentEntry(ConsentPurpose.CROSS_PORTAL_SHARING, it) },
    )
