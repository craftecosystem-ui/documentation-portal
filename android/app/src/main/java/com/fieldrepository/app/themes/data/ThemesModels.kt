package com.fieldrepository.app.themes.data

import kotlinx.serialization.Serializable

@Serializable
data class CodebookCreateBody(
    val title: String,
    val description: String? = null,
    val scope: String,
    val scopeId: String? = null,
    val seedQuestionnaireId: String? = null,
)

@Serializable
data class CodebookPatchBody(
    val title: String? = null,
    val description: String? = null,
    val archived: Boolean? = null,
    val version: Int,
)

@Serializable
data class ThemeCreateBody(
    val name: String,
    val description: String? = null,
    val colour: String? = null,
    val parentId: String? = null,
)

@Serializable
data class PassageTagBody(
    val themeId: String,
    val mediaId: String,
    val startTurnId: String,
    val endTurnId: String,
    val note: String? = null,
)

@Serializable
data class AnswerTagBody(
    val themeId: String,
    val answerId: String,
    val note: String? = null,
)

@Serializable
data class TagDecisionBody(
    val decision: String,
    val note: String? = null,
)

@Serializable
data class SuggestionCreateBody(
    val mediaIds: List<String>,
    val clientKey: String? = null,
)

@Serializable
data class ThemePerson(val id: String = "", val name: String = "")

@Serializable
data class ThemeScopeKind(val kind: String = "", val label: String = "")

@Serializable
data class SeedQuestionnaire(val id: String = "", val title: String = "")

@Serializable
data class CodebookOut(
    val id: String = "",
    val title: String = "",
    val description: String? = null,
    val scope: String = "",
    val scopeId: String? = null,
    val scopeLabel: String = "",
    val seedQuestionnaire: SeedQuestionnaire? = null,
    val archived: Boolean = false,
    val version: Int = 0,
    val createdBy: ThemePerson? = null,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val canEdit: Boolean = false,
    val themeCount: Int = 0,
)

@Serializable
data class CodebookList(
    val items: List<CodebookOut> = emptyList(),
    val nextCursor: String? = null,
    val scopes: List<ThemeScopeKind> = emptyList(),
)

@Serializable
data class ThemeCounts(val accepted: Int = 0, val suggested: Int = 0)

@Serializable
data class ThemeOut(
    val id: String = "",
    val codebookId: String = "",
    val parentId: String? = null,
    val name: String = "",
    val description: String? = null,
    val colour: String = "",
    val sortOrder: Int = 0,
    val sourceSectionId: String? = null,
    val retired: Boolean = false,
    val counts: ThemeCounts = ThemeCounts(),
)

@Serializable
data class SuggestionRun(
    val id: String = "",
    val codebookId: String = "",
    val status: String = "",
    val suggested: Int = 0,
    val withheld: Int = 0,
    val skipped: Int = 0,
    val error: String? = null,
    val mediaIds: List<String> = emptyList(),
    val createdAt: String? = null,
    val finishedAt: String? = null,
)

@Serializable
data class CodebookDetail(
    val id: String = "",
    val title: String = "",
    val description: String? = null,
    val scope: String = "",
    val scopeId: String? = null,
    val scopeLabel: String = "",
    val seedQuestionnaire: SeedQuestionnaire? = null,
    val archived: Boolean = false,
    val version: Int = 0,
    val createdBy: ThemePerson? = null,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val canEdit: Boolean = false,
    val themeCount: Int = 0,
    val themes: List<ThemeOut> = emptyList(),
    val palette: List<String> = emptyList(),
    val suggestionsEnabled: Boolean = false,
    val recentRuns: List<SuggestionRun> = emptyList(),
)

@Serializable
data class ThemeOption(val id: String = "", val label: String = "", val sub: String? = null)

@Serializable
data class ThemeOptionList(val items: List<ThemeOption> = emptyList())

@Serializable
data class TagTheme(
    val id: String = "",
    val name: String = "",
    val colour: String = "",
    val codebookId: String = "",
    val codebookTitle: String? = null,
)

@Serializable
data class ThemeRecording(
    val mediaId: String = "",
    val title: String = "",
    val recordedAt: String? = null,
    val mediaType: String? = null,
    val interviewId: String? = null,
    val interviewTitle: String? = null,
    val artisans: List<String> = emptyList(),
    val counts: ThemeCounts = ThemeCounts(),
)

@Serializable
data class TagOut(
    val id: String = "",
    val themeId: String = "",
    val theme: TagTheme = TagTheme(),
    val origin: String = "",
    val status: String = "",
    val target: String = "",
    val mediaId: String? = null,
    val versionId: String? = null,
    val startTurnId: String? = null,
    val endTurnId: String? = null,
    val startMs: Long? = null,
    val endMs: Long? = null,
    val quote: String? = null,
    val transcriptChanged: Boolean = false,
    val recording: ThemeRecording? = null,
    val answerId: String? = null,
    val answerRevisionId: String? = null,
    val answer: ThemeAnswer? = null,
    val answerChanged: Boolean = false,
    val confidence: Double? = null,
    val rationale: String? = null,
    val note: String? = null,
    val createdBy: ThemePerson? = null,
    val decidedBy: ThemePerson? = null,
    val decidedAt: String? = null,
    val createdAt: String? = null,
    val canDelete: Boolean = false,
)

@Serializable
data class ThemeAnswer(
    val answerId: String = "",
    val revisionId: String? = null,
    val text: String = "",
    val question: String = "",
    val questionCode: String? = null,
    val sectionId: String? = null,
    val sectionTitle: String? = null,
    val interviewId: String = "",
    val interviewTitle: String = "",
    val interviewDate: String? = null,
    val who: String? = null,
    val tags: List<TagOut> = emptyList(),
)

@Serializable
data class TagPage(val items: List<TagOut> = emptyList(), val nextCursor: String? = null)

@Serializable
data class ThemeRecordingPage(val items: List<ThemeRecording> = emptyList(), val nextCursor: String? = null)

@Serializable
data class ThemeAnswerPage(val items: List<ThemeAnswer> = emptyList(), val nextCursor: String? = null)

@Serializable
data class MatrixTheme(
    val id: String = "",
    val name: String = "",
    val colour: String = "",
    val parentId: String? = null,
    val total: Int = 0,
)

@Serializable
data class MatrixQuote(
    val tagId: String = "",
    val quote: String = "",
    val startMs: Long? = null,
    val mediaId: String? = null,
    val mediaType: String? = null,
    val answerId: String? = null,
)

@Serializable
data class MatrixCell(val accepted: Int = 0, val quotes: List<MatrixQuote> = emptyList())

@Serializable
data class MatrixRow(
    val key: String = "",
    val interviewId: String? = null,
    val mediaId: String? = null,
    val title: String = "",
    val date: String? = null,
    val artisans: List<String> = emptyList(),
    val cells: Map<String, MatrixCell> = emptyMap(),
)

@Serializable
data class ThemeMatrix(
    val themes: List<MatrixTheme> = emptyList(),
    val rows: List<MatrixRow> = emptyList(),
    val rowCount: Int = 0,
    val nextCursor: String? = null,
)

@Serializable
data class MatrixCellQuotes(val quotes: List<MatrixQuote> = emptyList())
