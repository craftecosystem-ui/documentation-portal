package com.fieldrepository.app.fieldvisitreport.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.archive.data.ArchiveCitation
import com.fieldrepository.app.archive.data.ArchiveText
import com.fieldrepository.app.fieldvisitreport.data.CoverageInterview
import com.fieldrepository.app.fieldvisitreport.data.CoverageSection
import com.fieldrepository.app.fieldvisitreport.data.ReportCell
import com.fieldrepository.app.fieldvisitreport.data.ReportConsent
import com.fieldrepository.app.fieldvisitreport.data.ReportCoverage
import com.fieldrepository.app.fieldvisitreport.data.ReportSection
import com.fieldrepository.app.ui.Text
import com.fieldrepository.app.ui.field

@Composable
internal fun ReportBlock(title: String, content: @Composable () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HorizontalDivider(color = MaterialTheme.field.hairline)
        Text(
            title,
            display = true,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        content()
    }
}

@Composable
internal fun Quiet(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.field.muted)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Glance(coverage: ReportCoverage) {
    val reached = coverage.sections.count { it.interviews > 0 }
    val metrics = listOf(
        ReportCopy.INTERVIEWS to coverage.interviews.size.toString(),
        ReportCopy.INTERVIEWEES to coverage.interviewees.size.toString(),
        ReportCopy.SECTIONS_REACHED to if (coverage.sections.isEmpty()) "0" else "$reached/${coverage.sections.size}",
        ReportCopy.PHOTOS to coverage.photos.toString(),
    )
    ReportBlock(ReportCopy.GLANCE) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            maxItemsInEachRow = 4,
        ) {
            metrics.forEach { (label, value) ->
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .widthIn(min = 120.dp)
                        .background(MaterialTheme.field.surface100, RoundedCornerShape(12.dp))
                        .padding(12.dp)
                        .semantics(mergeDescendants = true) {},
                ) {
                    Text(value, display = true, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
                    Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
                }
            }
        }
    }
}

@Composable
private fun ConsentChip(state: String) {
    val (ground, ink) = when (state) {
        ReportConsent.GRANTED -> MaterialTheme.field.successContainer to MaterialTheme.field.onSuccessContainer
        ReportConsent.REFUSED -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.field.warningContainer to MaterialTheme.field.onWarningContainer
    }
    Text(
        ReportCopy.consentLabel(state),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Medium,
        color = ink,
        modifier = Modifier.background(ground, RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
internal fun People(coverage: ReportCoverage) {
    ReportBlock(ReportCopy.PEOPLE) {
        if (coverage.interviewees.isEmpty()) {
            Quiet(ReportCopy.NO_INTERVIEWS)
            return@ReportBlock
        }
        coverage.interviewees.forEach { person ->
            key(person.artisanId) {
                Row(
                    modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        val local = person.localName.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                        Text("${person.name}$local", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                        val where = listOf(person.place, person.craft).filter { it.isNotBlank() }.joinToString(" · ")
                        if (where.isNotEmpty()) Text(where, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
                    }
                    ConsentChip(person.consent)
                }
            }
        }
    }
}

private fun stateCodes(interview: CoverageInterview, codes: Map<String, String>, state: String): String =
    interview.cells.filter { it.state == state }.mapNotNull { cell ->
        val code = codes[cell.sectionId]?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        if (state == ReportCell.PARTIAL) "$code (${cell.answered}/${cell.total})" else code
    }.joinToString(", ")

@Composable
internal fun Coverage(coverage: ReportCoverage) {
    ReportBlock(ReportCopy.COVERAGE) {
        if (coverage.sections.isEmpty()) {
            Quiet(ReportCopy.NO_QUESTIONNAIRE)
            return@ReportBlock
        }
        coverage.sections.forEach { section ->
            key(section.sectionId) {
                Column(
                    modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(ReportCopy.sectionLabel(section.code, section.title), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                    Text(ReportCopy.coverageLine(section), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
                }
            }
        }
        if (coverage.interviews.isNotEmpty()) {
            val codes = coverage.sections.associate { it.sectionId to (it.code?.takeIf { c -> c.isNotBlank() } ?: it.title) }
            Text(ReportCopy.BY_INTERVIEW, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.field.body, modifier = Modifier.padding(top = 6.dp))
            coverage.interviews.forEach { interview ->
                key(interview.id) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.field.surface100, RoundedCornerShape(12.dp))
                            .padding(12.dp)
                            .semantics(mergeDescendants = true) {},
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        val title = listOf(interview.title, interview.date).filter { it.isNotBlank() }.joinToString(" · ")
                        Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                        val answered = stateCodes(interview, codes, ReportCell.ANSWERED)
                        val partly = stateCodes(interview, codes, ReportCell.PARTIAL)
                        if (answered.isNotEmpty()) Text("${ReportCopy.ANSWERED}: $answered", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.body)
                        if (partly.isNotEmpty()) Text("${ReportCopy.PARTLY}: $partly", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.body)
                        if (answered.isEmpty() && partly.isEmpty()) Text(ReportCopy.NOT_ASKED, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
                    }
                }
            }
        }
    }
}

@Composable
private fun QuoteRow(citation: ArchiveCitation, onPlay: () -> Unit) {
    val source = listOfNotNull(
        citation.recording.title?.takeIf { it.isNotBlank() },
        citation.recording.recorded?.takeIf { it.isNotBlank() },
        ArchiveText.clock(citation.startMs),
    ).joinToString(" · ")
    Surface(
        onClick = onPlay,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("“${citation.quote}”", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(source, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
            }
        }
    }
}

@Composable
private fun Finding(row: CoverageSection, entry: ReportSection?, pending: Boolean, onPlay: (ArchiveCitation) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            ReportCopy.sectionLabel(row.code, row.title),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        when {
            entry == null -> Quiet(if (pending && row.recordings > 0) ReportCopy.PENDING_SUMMARY else ReportCopy.filed(row.recordings))
            entry.archiveAnswerId == null -> Quiet(ReportCopy.NO_RECORDINGS)
            entry.covered && entry.answer.isNotBlank() -> {
                entry.answer.split(Regex("\n{2,}")).map { it.trim() }.filter { it.isNotEmpty() }.forEach { part ->
                    Text(part, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                }
                entry.citations.forEachIndexed { index, citation ->
                    key(citation.turnId ?: "${citation.mediaId}:$index") {
                        QuoteRow(citation = citation, onPlay = { onPlay(citation) })
                    }
                }
            }
            else -> Quiet(ReportCopy.NOT_COVERED)
        }
        val withheld = entry?.withheld ?: row.withheld
        if (withheld > 0) Text(ReportCopy.withheld(withheld), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
    }
}

@Composable
internal fun Findings(coverage: ReportCoverage, sections: List<ReportSection>, onPlay: (ArchiveCitation) -> Unit) {
    if (coverage.sections.isEmpty()) return
    val bySection = sections.associateBy { it.sectionId }
    ReportBlock(ReportCopy.FINDINGS) {
        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            coverage.sections.forEach { row ->
                key(row.sectionId) {
                    Finding(row = row, entry = bySection[row.sectionId], pending = coverage.summariesPending, onPlay = onPlay)
                }
            }
        }
    }
}

@Composable
internal fun FollowUps(coverage: ReportCoverage) {
    ReportBlock(ReportCopy.FOLLOW_UPS) {
        if (coverage.followUps.isEmpty()) {
            Quiet(ReportCopy.NOTHING_OUTSTANDING)
            return@ReportBlock
        }
        coverage.followUps.forEach { person ->
            key(person.artisanId) {
                Column(modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(person.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                    person.items.forEach { item ->
                        Text(
                            "• ${ReportCopy.sectionLabel(item.code, item.title)}: ${ReportCopy.followUpLine(item)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.field.body,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun Consent(coverage: ReportCoverage) {
    val refused = coverage.interviewees.filter { it.consent == ReportConsent.REFUSED }.map { it.name }
    val unasked = coverage.interviewees.filter { it.consent == ReportConsent.NOT_ASKED }.map { it.name }
    val withheld = coverage.consents.withheldRecordings
    ReportBlock(ReportCopy.CONSENT) {
        if (refused.isEmpty() && unasked.isEmpty() && withheld <= 0) {
            Quiet(ReportCopy.EVERYONE_CONSENTED)
            return@ReportBlock
        }
        if (refused.isNotEmpty()) Text("${ReportCopy.REFUSED}: ${refused.joinToString(", ")}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.field.body)
        if (unasked.isNotEmpty()) Text("${ReportCopy.UNASKED}: ${unasked.joinToString(", ")}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.field.body)
        if (withheld > 0) Text(ReportCopy.withheld(withheld), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
    }
}
