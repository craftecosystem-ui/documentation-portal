package com.fieldrepository.app.archive.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.fieldrepository.app.archive.data.ArchiveAnswer
import com.fieldrepository.app.archive.data.ArchiveRepository
import com.fieldrepository.app.archive.data.archiveFailure
import com.fieldrepository.app.data.attempt

@Stable
internal class ArchiveFeed(
    private val repository: ArchiveRepository,
    private val scopeKind: String?,
    private val scopeId: String?,
) {
    var items by mutableStateOf<List<ArchiveAnswer>>(emptyList())
        private set
    var loading by mutableStateOf(true)
        private set
    var loadingMore by mutableStateOf(false)
        private set
    var cached by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var cursor by mutableStateOf<String?>(null)

    val hasMore: Boolean get() = cursor != null

    suspend fun load() {
        loading = true
        error = null
        attempt { repository.page(scopeKind, scopeId) }
            .onSuccess { read ->
                items = read.value.items.distinctBy { it.id }
                cursor = read.value.nextCursor
                cached = read.cached
            }
            .onFailure { error = archiveFailure(it, ArchiveCopy.LIST_FAILED, ArchiveCopy.OFFLINE) }
        loading = false
    }

    suspend fun more() {
        val from = cursor ?: return
        if (loadingMore) return
        loadingMore = true
        error = null
        attempt { repository.page(scopeKind, scopeId, from) }
            .onSuccess { read ->
                items = (items + read.value.items).distinctBy { it.id }
                cursor = read.value.nextCursor
            }
            .onFailure { error = archiveFailure(it, ArchiveCopy.LIST_FAILED, ArchiveCopy.OFFLINE) }
        loadingMore = false
    }
}
