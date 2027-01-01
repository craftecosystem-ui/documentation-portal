package com.fieldrepository.app.analytics

import com.fieldrepository.app.AdminHubEntry
import com.fieldrepository.app.EntryMode
import com.fieldrepository.app.Screen
import com.fieldrepository.app.questionnaire.ui.QRoute
import com.fieldrepository.app.questionnaire.ui.QuestionnaireTab

internal enum class Door { SIGN_IN, TWO_STEP, FORGOT_PASSWORD, SET_PASSWORD_LINK, USAGE_CONSENT, PASSWORD_CHANGE }

internal object ScreenNames {
    fun of(screen: Screen): ScreenId = when (screen) {
        Screen.Dashboard -> ScreenId.DASHBOARD
        is Screen.Create -> created(screen.mode)
        is Screen.Browse -> browsed(screen.mode)
        is Screen.View -> viewed(screen.mode)
        is Screen.Edit -> edited(screen.mode)
        Screen.MyActivity -> ScreenId.MY_ACTIVITY
        Screen.ToolAssign -> ScreenId.TOOL_ASSIGN
        Screen.Feedback -> ScreenId.FEEDBACK
        Screen.Notifications -> ScreenId.NOTIFICATIONS
        Screen.Settings -> ScreenId.SETTINGS
        Screen.Appearance -> ScreenId.SETTINGS_APPEARANCE
        Screen.MyAiKeys -> ScreenId.SETTINGS_MY_AI_KEYS
        Screen.TwoStepVerification -> ScreenId.SETTINGS_TWO_STEP
        Screen.DataBrowser -> ScreenId.DATA_EXPLORER
        is Screen.AdminHub -> screen.section?.let { of(it) } ?: ScreenId.ADMIN_HUB
        is Screen.RemoteRecord -> ScreenId.REMOTE_RECORD
        is Screen.Recordings, is Screen.Recording -> ScreenId.RECORDINGS
        is Screen.WorkshopReport -> ScreenId.WORKSHOP_REPORT
        Screen.UsageRecording -> ScreenId.SETTINGS_USAGE_RECORDING
        Screen.ReviewQueue -> ScreenId.REVIEW_QUEUE
        Screen.Ask -> ScreenId.ASK_LIST
        is Screen.AskAnswer -> ScreenId.ASK_ANSWER
        Screen.WorkshopSetup -> ScreenId.WORKSHOP_SETUP
        Screen.Themes -> ScreenId.THEME_CODEBOOKS
        is Screen.ThemeCodebook -> ScreenId.THEME_CODEBOOK
        is Screen.ThemeMatrix -> ScreenId.THEME_MATRIX
    }

    fun of(entry: AdminHubEntry): ScreenId = when (entry) {
        AdminHubEntry.REVIEWS -> ScreenId.REVIEW_QUEUE
        AdminHubEntry.RECOVERED -> ScreenId.ADMIN_RECOVERED_RECORDINGS
        AdminHubEntry.FEEDBACK -> ScreenId.ADMIN_FEEDBACK
        AdminHubEntry.TOOLS -> ScreenId.TOOL_ASSIGN
        AdminHubEntry.TASKS -> ScreenId.ADMIN_TASK_ASSIGNMENT
        AdminHubEntry.WORKSHOPS -> ScreenId.ADMIN_WORKSHOP_ASSIGNMENTS
        AdminHubEntry.ACCESS_REQUESTS -> ScreenId.WORKSHOP_ACCESS_MANAGE
        AdminHubEntry.ACCESS_ROSTER -> ScreenId.ACCESS_ROSTER
        AdminHubEntry.API_KEYS -> ScreenId.ADMIN_API_KEYS
        AdminHubEntry.USAGE -> ScreenId.ADMIN_USAGE
        AdminHubEntry.SETTINGS -> ScreenId.ADMIN_TRANSCRIPTION_SETTINGS
    }

    fun of(door: Door): ScreenId = when (door) {
        Door.SIGN_IN -> ScreenId.SIGN_IN
        Door.TWO_STEP -> ScreenId.SIGN_IN_TWO_STEP
        Door.FORGOT_PASSWORD -> ScreenId.PASSWORD_FORGOT
        Door.SET_PASSWORD_LINK -> ScreenId.PASSWORD_SET_LINK
        Door.USAGE_CONSENT -> ScreenId.USAGE_CONSENT_GATE
        Door.PASSWORD_CHANGE -> ScreenId.PASSWORD_CHANGE_REQUIRED
    }

    fun of(route: QRoute, tab: QuestionnaireTab): ScreenId = when (route) {
        QRoute.List -> if (tab == QuestionnaireTab.FORMS) ScreenId.QUESTIONNAIRE_FORMS else ScreenId.QUESTIONNAIRE_SESSIONS
        is QRoute.Workspace -> ScreenId.QUESTIONNAIRE_SESSION
        is QRoute.ReadView -> ScreenId.QUESTIONNAIRE_SESSION_VIEW
        QRoute.Inbox -> ScreenId.QUESTIONNAIRE_INBOX
        QRoute.Join -> ScreenId.QUESTIONNAIRE_JOIN
        QRoute.Coverage -> ScreenId.QUESTIONNAIRE_COVERAGE
        is QRoute.Recordings -> ScreenId.QUESTIONNAIRE_RECORDINGS
    }

    private fun created(mode: EntryMode): ScreenId = when (mode) {
        EntryMode.ARTISAN -> ScreenId.ARTISAN_NEW
        EntryMode.PRODUCT -> ScreenId.PRODUCT_NEW
        EntryMode.PROCESS -> ScreenId.PROCESS_NEW
        EntryMode.TOOL -> ScreenId.TOOL_NEW
        EntryMode.QUESTIONNAIRE -> ScreenId.QUESTIONNAIRE_SESSIONS
        EntryMode.MEDIA -> ScreenId.MEDIA_UPLOAD
        EntryMode.VIEW_DATA -> ScreenId.RECORDS_BROWSE
        EntryMode.SEARCH -> ScreenId.SEARCH
        EntryMode.DATA_BROWSER -> ScreenId.DATA_EXPLORER_ENTRY
        EntryMode.MAP -> ScreenId.MAP
        EntryMode.CONSOLIDATED_QUESTIONNAIRE -> ScreenId.QUESTIONNAIRE_CONSOLIDATED
        EntryMode.TASKS -> ScreenId.TASKS
        EntryMode.SHARING -> ScreenId.SHARING
        EntryMode.WORKSHOP_ACCESS -> ScreenId.WORKSHOP_ACCESS
        EntryMode.USERS -> ScreenId.USERS
        EntryMode.CRAFT -> ScreenId.CRAFT_NEW
        EntryMode.WORKSHOP -> ScreenId.WORKSHOP_NEW
    }

    private fun browsed(mode: EntryMode): ScreenId = when (mode) {
        EntryMode.ARTISAN -> ScreenId.ARTISAN_LIST
        EntryMode.PRODUCT -> ScreenId.PRODUCT_LIST
        EntryMode.PROCESS -> ScreenId.PROCESS_LIST
        EntryMode.TOOL -> ScreenId.TOOL_LIST
        EntryMode.QUESTIONNAIRE -> ScreenId.QUESTIONNAIRE_INTERVIEWS
        EntryMode.MEDIA -> ScreenId.MEDIA_LIST
        EntryMode.VIEW_DATA -> ScreenId.RECORDS_BROWSE
        EntryMode.SEARCH -> ScreenId.SEARCH
        EntryMode.DATA_BROWSER -> ScreenId.DATA_EXPLORER_ENTRY
        EntryMode.MAP -> ScreenId.MAP
        EntryMode.CONSOLIDATED_QUESTIONNAIRE -> ScreenId.QUESTIONNAIRE_CONSOLIDATED
        EntryMode.TASKS -> ScreenId.TASKS
        EntryMode.SHARING -> ScreenId.SHARING
        EntryMode.WORKSHOP_ACCESS -> ScreenId.WORKSHOP_ACCESS
        EntryMode.USERS -> ScreenId.USERS
        EntryMode.CRAFT -> ScreenId.CRAFT_LIST
        EntryMode.WORKSHOP -> ScreenId.WORKSHOP_LIST
    }

    private fun viewed(mode: EntryMode): ScreenId = when (mode) {
        EntryMode.ARTISAN -> ScreenId.ARTISAN_VIEW
        EntryMode.PRODUCT -> ScreenId.PRODUCT_VIEW
        EntryMode.PROCESS -> ScreenId.PROCESS_VIEW
        EntryMode.TOOL -> ScreenId.TOOL_VIEW
        EntryMode.QUESTIONNAIRE -> ScreenId.QUESTIONNAIRE_INTERVIEW
        EntryMode.MEDIA -> ScreenId.MEDIA_VIEW
        EntryMode.VIEW_DATA -> ScreenId.RECORDS_BROWSE
        EntryMode.SEARCH -> ScreenId.SEARCH
        EntryMode.DATA_BROWSER -> ScreenId.DATA_EXPLORER_ENTRY
        EntryMode.MAP -> ScreenId.MAP
        EntryMode.CONSOLIDATED_QUESTIONNAIRE -> ScreenId.QUESTIONNAIRE_CONSOLIDATED
        EntryMode.TASKS -> ScreenId.TASKS
        EntryMode.SHARING -> ScreenId.SHARING
        EntryMode.WORKSHOP_ACCESS -> ScreenId.WORKSHOP_ACCESS
        EntryMode.USERS -> ScreenId.USERS
        EntryMode.CRAFT -> ScreenId.CRAFT_VIEW
        EntryMode.WORKSHOP -> ScreenId.WORKSHOP_VIEW
    }

    private fun edited(mode: EntryMode): ScreenId = when (mode) {
        EntryMode.ARTISAN -> ScreenId.ARTISAN_EDIT
        EntryMode.PRODUCT -> ScreenId.PRODUCT_EDIT
        EntryMode.PROCESS -> ScreenId.PROCESS_EDIT
        EntryMode.TOOL -> ScreenId.TOOL_EDIT
        EntryMode.QUESTIONNAIRE -> ScreenId.QUESTIONNAIRE_SESSION
        EntryMode.MEDIA -> ScreenId.MEDIA_EDIT
        EntryMode.VIEW_DATA -> ScreenId.RECORDS_BROWSE
        EntryMode.SEARCH -> ScreenId.SEARCH
        EntryMode.DATA_BROWSER -> ScreenId.DATA_EXPLORER_ENTRY
        EntryMode.MAP -> ScreenId.MAP
        EntryMode.CONSOLIDATED_QUESTIONNAIRE -> ScreenId.QUESTIONNAIRE_CONSOLIDATED
        EntryMode.TASKS -> ScreenId.TASKS
        EntryMode.SHARING -> ScreenId.SHARING
        EntryMode.WORKSHOP_ACCESS -> ScreenId.WORKSHOP_ACCESS
        EntryMode.USERS -> ScreenId.USERS
        EntryMode.CRAFT -> ScreenId.CRAFT_EDIT
        EntryMode.WORKSHOP -> ScreenId.WORKSHOP_EDIT
    }
}
