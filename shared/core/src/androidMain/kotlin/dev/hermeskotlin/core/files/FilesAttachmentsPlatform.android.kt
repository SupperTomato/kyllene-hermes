package dev.hermeskotlin.core.files

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.Module
import org.koin.dsl.module
import java.io.File

actual val filesAttachmentsPlatformModule: Module = module {
    single<FilesPartFiles> {
        val context = androidContext()
        FilesDiskParts(File(context.filesDir, "downloads-partial")) { file, name -> filesPublishToDownloads(context, file, name) }
    }
}

/** Copies [file] into Downloads/Kyllene through MediaStore (Android 10 and later); the folder it went to. */
private suspend fun filesPublishToDownloads(context: Context, file: File, name: String): String = withContext(Dispatchers.IO) {
    check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) { "Saving to Downloads needs Android 10 or later" }
    val safe = filesSafeFileName(name)
    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(safe.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"
    val folder = Environment.DIRECTORY_DOWNLOADS + "/Kyllene"
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, safe)
        put(MediaStore.MediaColumns.MIME_TYPE, mime)
        put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val resolver = context.contentResolver
    val uri = resolver.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
        ?: error("Couldn't save $safe to Downloads")
    try {
        resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } } ?: error("Couldn't save $safe to Downloads")
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
    } catch (e: Exception) {
        resolver.delete(uri, null, null)
        throw e
    }
    "$folder/$safe"
}
