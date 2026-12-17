package dev.hermeskotlin.ui.files

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import dev.hermeskotlin.core.chat.OutgoingAttachment
import dev.hermeskotlin.core.chat.streamedSource
import dev.hermeskotlin.ui.chat.fromDialog
import dev.hermeskotlin.ui.chat.openFiles
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import java.nio.file.Files
import kotlin.random.Random

@Composable
actual fun rememberFilesUploadPicker(onPicked: (List<OutgoingAttachment>) -> Unit, onError: (String) -> Unit): FilesUploadPicker {
    val scope = rememberCoroutineScope()
    val picked by rememberUpdatedState(onPicked)
    val failed by rememberUpdatedState(onError)
    return remember {
        object : FilesUploadPicker {
            override fun pick() {
                scope.launch {
                    val title = getString(Res.string.files3_upload)
                    fromDialog { openFiles(title, multiple = true) }
                        .onSuccess { files ->
                            val read = files.filter { it.isFile }.map { file ->
                                val mime = runCatching { Files.probeContentType(file.toPath()) }.getOrNull() ?: "application/octet-stream"
                                OutgoingAttachment(
                                    "up-${Random.nextLong().toULong().toString(16)}", file.name, mime, ByteArray(0),
                                    source = streamedSource(file.length()) { file.inputStream() },
                                )
                            }
                            if (read.isNotEmpty()) picked(read)
                        }
                        .onFailure { failed(getString(Res.string.desktop_file_dialog_failed)) }
                }
            }
        }
    }
}
