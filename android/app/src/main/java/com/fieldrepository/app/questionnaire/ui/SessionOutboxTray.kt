package com.fieldrepository.app.questionnaire.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.questionnaire.data.QuestionnaireCopy
import com.fieldrepository.app.ui.field

@Composable
internal fun OutboxTray(
    rows: List<TrayRow>,
    onSendAgain: (TrayRow) -> Unit,
    onDiscard: (TrayRow) -> Unit,
    onKeepTheirs: (TrayRow) -> Unit,
    onKeepMine: (TrayRow) -> Unit,
    onSendWithoutConflicts: (stepId: String) -> Unit = {},
    onEdit: (TrayRow) -> Unit = {}
) {
    Surface(color = MaterialTheme.field.surface100, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(QuestionnaireCopy.s("tray.title") + " (${rows.size})", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
            rows.forEach { row ->
                Text(row.title, style = MaterialTheme.typography.bodyMedium)
                if (row.conflict != null || row.choice) {
                    Text(QuestionnaireCopy.s("p9.title"), style = MaterialTheme.typography.labelLarge)
                    Text(QuestionnaireCopy.s("tray.theirs") + ": " + row.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.body)
                    row.mine?.let { Text(QuestionnaireCopy.s("tray.mine") + ": " + it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.body) }
                    PromptButtons(listOf(
                        PromptButton(QuestionnaireCopy.s("p9.theirs")) { onKeepTheirs(row) },
                        PromptButton(QuestionnaireCopy.s("p9.mine"), primary = true) { onKeepMine(row) }
                    ))
                } else {
                    Text(row.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
                    PromptButtons(listOfNotNull(
                        if (row.discard) PromptButton(QuestionnaireCopy.s("tray.discard")) { onDiscard(row) } else null,
                        if (row.sendAgain) PromptButton(QuestionnaireCopy.s("tray.sendAgain"), primary = true) { onSendAgain(row) } else null,
                        if (row.edit) PromptButton(QuestionnaireCopy.s("tray.edit"), primary = true) { onEdit(row) } else null
                    ))
                }
                HorizontalDivider(color = MaterialTheme.field.hairline)
            }
            OutboxTrayModel.conflictSteps(rows).forEach { stepId ->
                PromptButtons(listOf(PromptButton(QuestionnaireCopy.s("tray.sendWithout")) { onSendWithoutConflicts(stepId) }))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OutboxTraySheet(
    pill: SavePillState,
    rows: List<TrayRow>,
    onDismiss: () -> Unit,
    onSendAgain: (TrayRow) -> Unit,
    onDiscard: (TrayRow) -> Unit,
    onKeepTheirs: (TrayRow) -> Unit,
    onKeepMine: (TrayRow) -> Unit,
    onSendWithoutConflicts: (stepId: String) -> Unit,
    onEdit: (TrayRow) -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 24.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(QuestionnaireCopy.t("openUploads"), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
            SavePill(pill, onOpen = {}, onRetry = { rows.filter { it.sendAgain }.forEach(onSendAgain) })
            if (rows.isNotEmpty()) OutboxTray(rows, onSendAgain, onDiscard, onKeepTheirs, onKeepMine, onSendWithoutConflicts, onEdit)
        }
    }
}
