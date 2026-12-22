package com.fieldrepository.app.ui

import com.fieldrepository.app.data.USAGE_BASIS_CHOSEN_AT_SIGN_IN
import com.fieldrepository.app.data.USAGE_BASIS_OFFERED_IN_SETTINGS
import com.fieldrepository.app.data.USAGE_BASIS_PRETICKED_UNCHANGED
import com.fieldrepository.app.data.USAGE_BASIS_REQUIRED_AT_SIGN_IN
import com.fieldrepository.app.data.USAGE_BASIS_UNANSWERED_DEFAULT
import com.fieldrepository.app.data.USAGE_CONSENT_GRANTED
import com.fieldrepository.app.data.USAGE_CONSENT_NOT_RECORDED
import com.fieldrepository.app.data.USAGE_CONSENT_REFUSED
import com.fieldrepository.app.data.UsageConsentDecisionDto
import com.fieldrepository.app.data.UsageConsentRecordDto
import com.fieldrepository.app.data.usageMoment

sealed interface UsageReadState {

    data object Loading : UsageReadState

    data object Failed : UsageReadState

    data class Answered(val count: Int) : UsageReadState
}

internal fun usageLoadingLine(noun: String): String = "Looking for your $noun…"

internal fun usageOfflineLine(noun: String): String =
    "Offline — the $noun aren't kept on this phone, so there's nothing to show until it connects."

internal fun usageCouldNotReadLine(noun: String): String =
    "Couldn't load the $noun. Try again; nothing is lost."

internal fun usageReadNotice(
    state: UsageReadState,
    noun: String,
    online: Boolean,
    emptyLine: String,
): String? = when (state) {
    UsageReadState.Loading -> usageLoadingLine(noun)
    UsageReadState.Failed -> if (online) usageCouldNotReadLine(noun) else usageOfflineLine(noun)
    is UsageReadState.Answered -> if (state.count == 0) emptyLine else null
}

internal const val USAGE_AGREE_LABEL: String = "I agree to usage recording"

internal const val USAGE_TERMS_LINK: String = "Terms and conditions"

internal const val USAGE_DOOR_LINE: String =
    "The box starts ticked. Untick it to decline; you can sign in either way. Withdraw any time in Settings."

internal const val USAGE_GATE_LINE: String =
    "The box starts ticked. Untick it to decline; you continue either way. Withdraw any time in Settings."

internal const val USAGE_NOTICE_NOT_FILED_LINE: String =
    "Notice unavailable, so this answer is not filed yet. You'll be asked again after signing in."

internal fun usageUnsavedLine(required: Boolean): String =
    if (required) {
        "Your answer could not be saved. You are signed in. You'll be asked again, and Settings can answer it at any time."
    } else {
        "Your answer could not be saved. You are signed in. Settings can answer it at any time."
    }

internal fun usageDoorHint(noticeReady: Boolean, stillFetching: Boolean): String =
    if (noticeReady || stillFetching) USAGE_DOOR_LINE else USAGE_NOTICE_NOT_FILED_LINE

internal fun usageGateButtonLabel(agreed: Boolean, sending: Boolean): String = when {
    sending -> "Recording your answer…"
    agreed -> "Agree and continue"
    else -> "Decline and continue"
}

internal const val USAGE_NOTICE_EXPANDER: String = "What is recorded, and what is not"

internal fun usageBasisLabel(basis: String?): String? = when (basis) {
    USAGE_BASIS_REQUIRED_AT_SIGN_IN -> "Required at sign-in"
    USAGE_BASIS_PRETICKED_UNCHANGED -> "Left ticked at sign-in"
    USAGE_BASIS_CHOSEN_AT_SIGN_IN -> "Chosen at sign-in"
    USAGE_BASIS_OFFERED_IN_SETTINGS -> "Chosen in Settings"
    USAGE_BASIS_UNANSWERED_DEFAULT -> "Not answered, counted as agreeing"
    else -> null
}

internal fun usageAgreesNow(state: String): Boolean =
    state == USAGE_CONSENT_GRANTED || state == USAGE_CONSENT_NOT_RECORDED

internal fun usageConsentHeading(state: String): String = when (state) {
    USAGE_CONSENT_GRANTED -> "You have agreed to this being recorded"
    USAGE_CONSENT_REFUSED -> "You declined; nothing is recorded"
    else -> "Not answered, counted as agreeing"
}

internal fun usageConsentDetail(record: UsageConsentRecordDto): String? {
    val moment = usageMoment(record.at) ?: return null
    val parts = listOfNotNull(
        "Recorded $moment",
        usageBasisLabel(record.basis),
        record.version?.takeIf { it.isNotBlank() }?.let { "notice $it" },
    )
    return parts.joinToString(" · ")
}

internal fun usageDecisionLine(row: UsageConsentDecisionDto): String {
    val answer = when (row.decision) {
        USAGE_CONSENT_GRANTED -> "Agreed"
        USAGE_CONSENT_REFUSED -> "Declined"
        USAGE_CONSENT_NOT_RECORDED -> "Not recorded"
        else -> row.decision.ifBlank { "Recorded" }
    }
    val ticked = usageMoment(row.recordedAt)
    val heard = usageMoment(row.createdAt)
    val moment = when {
        ticked != null && heard != null && ticked != heard -> "$ticked (received $heard)"
        else -> ticked ?: heard
    }
    return listOfNotNull(
        answer,
        usageBasisLabel(row.basis),
        moment,
        row.noticeVersion?.takeIf { it.isNotBlank() }?.let { "notice $it" },
    ).joinToString(" · ")
}

internal const val USAGE_NO_DECISIONS_LINE: String =
    "No answers yet. Each answer and its date appears here."

internal const val USAGE_WITHDRAW_LABEL: String = "Withdraw and delete what is stored"

internal const val USAGE_WITHDRAW_CONFIRM: String =
    "Stops recording now and deletes what's stored. It does not sign you out and nothing else changes."

internal const val USAGE_REGRANT_LABEL: String = "Agree again"
