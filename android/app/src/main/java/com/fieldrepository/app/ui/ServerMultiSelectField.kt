package com.fieldrepository.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
fun ServerMultiSelectField(
    label: String,
    known: List<SelectOption>,
    rows: List<SelectOption>,
    selected: Set<String>,
    loading: Boolean,
    onQuery: (String) -> Unit,
    modifier: Modifier = Modifier,
    emptyMessage: String = "No options available.",
    onSelectedChange: (Set<String>) -> Unit,
) {
    SearchableMultiSelectField(
        label = label,
        options = known,
        selected = selected,
        modifier = modifier,
        placeholder = label,
        emptyMessage = emptyMessage,
        server = ServerSearch(
            rows = rows,
            total = null,
            hasMore = false,
            loading = loading,
            note = null,
            onQuery = onQuery,
            onLoadMore = {},
        ),
        onSelectedChange = onSelectedChange,
    )
}
