package com.fieldrepository.app.analytics

private val ACTION_LABELS: Map<String, String> = mapOf(
    "save" to "Save",
    "submit" to "Submit",
    "upload" to "Upload",
    "approve" to "Approve",
    "reject" to "Reject",
    "send_back" to "Send back",
    "record" to "Record",
    "export" to "Export",
    "download" to "Download",
    "share" to "Share",
    "delete" to "Delete",
)

fun actionLabel(action: String): String = ACTION_LABELS[action] ?: action

fun timeOnScreenText(ms: Long?): String {
    if (ms == null) return "—"
    if (ms < 1000) return "under 1 s"
    val seconds = Math.round(ms / 1000.0)
    if (seconds < 60) return "$seconds s"
    val minutes = seconds / 60
    if (minutes < 60) return "$minutes min ${seconds % 60} s"
    return "${minutes / 60} h ${minutes % 60} min"
}
