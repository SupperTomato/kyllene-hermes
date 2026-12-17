package dev.hermeskotlin.ui.memorybots

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import dev.hermeskotlin.ui.chat.fromDialog
import dev.hermeskotlin.ui.chat.openFiles
import dev.hermeskotlin.ui.chat.saveFile
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString

@Composable
internal actual fun rememberBotArchiveSaver(bytes: () -> ByteArray?, onEnded: (saved: Boolean) -> Unit): (name: String) -> Unit {
    val contents = rememberUpdatedState(bytes)
    val ended = rememberUpdatedState(onEnded)
    val scope = rememberCoroutineScope()
    return remember {
        { name ->
            scope.launch {
                val file = fromDialog { saveFile(getString(Res.string.mbots_transfer_save_title), name) }.getOrNull()
                val data = contents.value()
                if (file == null || data == null) return@launch ended.value(false)
                ended.value(withContext(Dispatchers.IO) { runCatching { file.writeBytes(data) }.isSuccess })
            }
        }
    }
}

@Composable
internal actual fun rememberBotArchivePicker(onPicked: (ByteArray) -> Unit, onError: (tooLarge: Boolean) -> Unit): () -> Unit {
    val picked = rememberUpdatedState(onPicked)
    val failed = rememberUpdatedState(onError)
    val scope = rememberCoroutineScope()
    return remember {
        {
            scope.launch {
                val file = fromDialog { openFiles(getString(Res.string.mbots_transfer_open_title), multiple = false, setOf("gz", "tgz")) }
                    .getOrElse { return@launch failed.value(false) }
                    .firstOrNull() ?: return@launch
                if (file.length() > BOT_ARCHIVE_MAX_BYTES) return@launch failed.value(true)
                withContext(Dispatchers.IO) { runCatching { file.readBytes() } }
                    .onSuccess { picked.value(it) }
                    .onFailure { failed.value(false) }
            }
        }
    }
}
