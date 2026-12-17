package dev.hermeskotlin.android.phone

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A photo, a video or a recording a phone tool makes, in the phone's own media (Pictures, Movies or Recordings, in a
 * Kyllene folder) so the user finds it in the gallery. Written through [descriptor], hidden from other apps until
 * [publish]. Before Android 10 a shared folder needs a storage permission Kyllene doesn't ask for: it goes in
 * Kyllene's own folder on the phone's storage then.
 */
internal class PhoneMediaFile private constructor(val uri: Uri, val name: String, val descriptor: ParcelFileDescriptor, private val file: File?) {

    /** Done writing: other apps may see it. Its size in bytes. */
    fun publish(context: Context): Long {
        runCatching { descriptor.close() }
        if (file != null) return file.length()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        }
        return context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst()) it.getLong(0) else 0L
        } ?: 0L
    }

    fun discard(context: Context) {
        runCatching { descriptor.close() }
        if (file != null) file.delete() else runCatching { context.contentResolver.delete(uri, null, null) }
    }

    /** Where the user finds it, as the gallery or the Files app names the folder. */
    val shownAt: String get() = folderOf(uri, file) + "/" + name

    enum class Kind(val prefix: String, val extension: String) {
        Photo("IMG", "jpg"), Video("VID", "mp4"), Recording("REC", "m4a"),
    }

    companion object {
        fun create(context: Context, kind: Kind, mime: String): PhoneMediaFile {
            val name = "Kyllene_${kind.prefix}_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date()) + "." + kind.extension
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                val base = context.getExternalFilesDir(environmentFolder(kind)) ?: File(context.filesDir, environmentFolder(kind))
                val dir = File(base, "Kyllene").apply { mkdirs() }
                val file = File(dir, name)
                val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_WRITE_ONLY)
                return PhoneMediaFile(Uri.fromFile(file), name, descriptor, file)
            }
            val collection = when (kind) {
                Kind.Photo -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                Kind.Video -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                Kind.Recording -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, environmentFolder(kind) + "/Kyllene")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(collection, values) ?: error("The phone didn't make a media entry.")
            val descriptor = context.contentResolver.openFileDescriptor(uri, "w") ?: run {
                context.contentResolver.delete(uri, null, null)
                error("The phone didn't open the media entry.")
            }
            return PhoneMediaFile(uri, name, descriptor, null)
        }

        private fun environmentFolder(kind: Kind): String = when (kind) {
            Kind.Photo -> Environment.DIRECTORY_PICTURES
            Kind.Video -> Environment.DIRECTORY_MOVIES
            Kind.Recording -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Environment.DIRECTORY_RECORDINGS else Environment.DIRECTORY_MUSIC
        }

        private fun folderOf(uri: Uri, file: File?): String = file?.parentFile?.absolutePath ?: when {
            uri.toString().contains("images") -> Environment.DIRECTORY_PICTURES + "/Kyllene"
            uri.toString().contains("video") -> Environment.DIRECTORY_MOVIES + "/Kyllene"
            else -> (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Environment.DIRECTORY_RECORDINGS else Environment.DIRECTORY_MUSIC) + "/Kyllene"
        }
    }
}
