package com.fieldrepository.app.data

import android.content.Context

fun OfflineOutbox.partResume(context: Context, entryId: String, media: PendingMedia): PartResume =
    PartResume(media.upload) { upload ->
        change(context, entryId) { entry ->
            entry.copy(media = entry.media.map { if (it.localPath == media.localPath) it.copy(upload = upload) else it })
        }
    }

suspend fun OfflineOutbox.heldUploadKeys(context: Context): Set<String> =
    all(context).flatMap { entry -> entry.media.mapNotNull { it.upload?.objectKey } }.toSet()

suspend fun OfflineOutbox.markMediaUploaded(context: Context, entryId: String, index: Int) =
    change(context, entryId) { entry ->
        if (index in entry.uploadedMedia) entry else entry.copy(uploadedMedia = (entry.uploadedMedia + index).sorted())
    }
