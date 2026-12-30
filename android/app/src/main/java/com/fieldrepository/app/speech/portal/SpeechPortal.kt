package com.fieldrepository.app.speech.portal

import android.net.Uri
import androidx.compose.runtime.Composable
import com.fieldrepository.app.ui.MediaDownloadButton
import java.io.File

@Composable
fun SaveRecording(recording: File, name: String) {
    MediaDownloadButton(source = Uri.fromFile(recording), name = name, mimeType = "audio/wav")
}
