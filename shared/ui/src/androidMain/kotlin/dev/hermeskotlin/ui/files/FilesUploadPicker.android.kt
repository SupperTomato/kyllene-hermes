package dev.hermeskotlin.ui.files

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import dev.hermeskotlin.core.chat.OutgoingAttachment
import dev.hermeskotlin.core.chat.streamedSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

@Composable
actual fun rememberFilesUploadPicker(onPicked: (List<OutgoingAttachment>) -> Unit, onError: (String) -> Unit): FilesUploadPicker {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val picked by rememberUpdatedState(onPicked)
    val failed by rememberUpdatedState(onError)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val read = withContext(Dispatchers.IO) { uris.map { uri -> runCatching { filesUploadOf(context.contentResolver, uri) } } }
            read.firstNotNullOfOrNull { it.exceptionOrNull() }?.let { failed(it.message ?: it::class.simpleName.orEmpty()) }
            read.mapNotNull { it.getOrNull() }.takeIf { it.isNotEmpty() }?.let(picked)
        }
    }
    return remember { object : FilesUploadPicker { override fun pick() = launcher.launch(arrayOf("*/*")) } }
}

/** One picked document, read as it uploads; one whose provider gives no size is read here, up to the upload cap. */
private fun filesUploadOf(resolver: ContentResolver, uri: Uri): OutgoingAttachment {
    var name: String? = null
    var size: Long? = null
    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
            name = cursor.getString(0)
            size = if (cursor.isNull(1)) null else cursor.getLong(1)
        }
    }
    val shownName = name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"
    val mime = resolver.getType(uri) ?: "application/octet-stream"
    val id = "up-${Random.nextLong().toULong().toString(16)}"
    val known = size
    if (known != null && known >= 0) {
        return OutgoingAttachment(id, shownName, mime, ByteArray(0), source = streamedSource(known) {
            resolver.openInputStream(uri) ?: error("Couldn't read $shownName.")
        })
    }
    val bytes = resolver.openInputStream(uri)?.use { input ->
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            if (out.size() + n > OutgoingAttachment.MAX_BYTES) error("$shownName is too large to upload.")
            out.write(buffer, 0, n)
        }
        out.toByteArray()
    } ?: error("Couldn't read $shownName.")
    return OutgoingAttachment(id, shownName, mime, bytes)
}
