package dev.hermeskotlin.ui.memorybots

import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import dev.hermeskotlin.ui.chat.readAtMost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal actual fun rememberBotArchiveSaver(bytes: () -> ByteArray?, onEnded: (saved: Boolean) -> Unit): (name: String) -> Unit {
    val resolver = LocalContext.current.applicationContext.contentResolver
    val scope = rememberCoroutineScope()
    val contents by rememberUpdatedState(bytes)
    val ended by rememberUpdatedState(onEnded)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/gzip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult ended(false)
        val data = contents()
        scope.launch {
            val written = data != null && withContext(Dispatchers.IO) {
                runCatching { checkNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(data) } }.isSuccess
            }
            // The picker already made the document; an empty one left behind would look like a bot.
            if (!written) withContext(Dispatchers.IO) { runCatching { DocumentsContract.deleteDocument(resolver, uri) } }
            ended(written)
        }
    }
    return remember(launcher) {
        { name ->
            try {
                launcher.launch(name)
            } catch (_: ActivityNotFoundException) {
                ended(false)
            }
        }
    }
}

@Composable
internal actual fun rememberBotArchivePicker(onPicked: (ByteArray) -> Unit, onError: (tooLarge: Boolean) -> Unit): () -> Unit {
    val resolver = LocalContext.current.applicationContext.contentResolver
    val scope = rememberCoroutineScope()
    val picked by rememberUpdatedState(onPicked)
    val failed by rememberUpdatedState(onError)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val read = withContext(Dispatchers.IO) { runCatching { resolver.readArchive(uri) } }
            read.onSuccess { bytes -> if (bytes != null) picked(bytes) else failed(true) }.onFailure { failed(false) }
        }
    }
    return remember(launcher) {
        {
            try {
                // Any type: providers label a .tar.gz in several ways.
                launcher.launch(arrayOf("*/*"))
            } catch (_: ActivityNotFoundException) {
                failed(false)
            }
        }
    }
}

private fun ContentResolver.readArchive(uri: Uri): ByteArray? {
    val size = query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
    }
    if (size != null && size > BOT_ARCHIVE_MAX_BYTES) return null
    return checkNotNull(openInputStream(uri)).use { it.readAtMost(BOT_ARCHIVE_MAX_BYTES) }
}
