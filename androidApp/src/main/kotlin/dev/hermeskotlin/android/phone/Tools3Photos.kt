package dev.hermeskotlin.android.phone

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.tools3.parsePhotosArgs
import dev.hermeskotlin.core.phone.tools3.photoPreviewSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.time.Instant

/**
 * `phone_photos`: the gallery's newest photos and screenshots (name, when, size, dimensions, album), so the agent can
 * find "the screenshot I just took"; with `send`, up to three of them go to the gateway as 800-pixel JPEG previews it can
 * look at. Asked first while the tool's approval is on (it is by default), and the chat's phone-data guard turns on.
 * Needs the photos permission, asked for when the tool is turned on; with only some photos allowed (Android 14), only
 * those are seen. Behaviour after hermes-droid's getRecentPhotos (no licence: reimplemented).
 */
internal class Tools3Photos(
    private val context: Context,
    private val confirmations: PhoneConfirmations,
    private val uploads: PhoneToolUploads?,
) {
    private class Photo(val id: Long, val name: String, val taken: Long, val size: Long, val width: Int, val height: Int, val mime: String, val album: String?)

    suspend fun run(args: JsonObject): JsonObject {
        val request = parsePhotosArgs(args)
        if (!allowed()) throw PhoneToolException("Kyllene may not see the photos; the user can allow it in Settings › Phone tools › Photos.")
        val question = confirmations.text(
            if (request.screenshots) R.string.pt3_photos_question_screenshots else R.string.pt3_photos_question, request.count,
        ) + if (request.send > 0) "\n" + confirmations.text(R.string.pt3_photos_question_send, request.send) else ""
        confirmations.confirm(PhoneTool.Photos, question, confirmations.text(R.string.pt3_photos_title)) { }
        val photos = withContext(Dispatchers.IO) { newest(request.count, request.screenshots) }
        val sent = mutableMapOf<Long, String>()
        if (request.send > 0) {
            val to = uploads ?: throw PhoneToolException("The phone can't send files to the gateway right now.")
            for (photo in photos.take(request.send)) preview(photo)?.let { file ->
                try {
                    sent[photo.id] = to.upload(Uri.fromFile(file), "preview-" + photo.name.substringBeforeLast('.') + ".jpg", "image/jpeg")
                } finally {
                    file.delete()
                }
            }
        }
        return buildJsonObject {
            put("photos", JsonArray(photos.map { p ->
                buildJsonObject {
                    put("id", p.id.toString())
                    put("name", p.name)
                    put("taken", Instant.ofEpochMilli(p.taken).toString())
                    put("size_bytes", p.size)
                    if (p.width > 0) put("width", p.width)
                    if (p.height > 0) put("height", p.height)
                    put("mime", p.mime)
                    p.album?.let { put("album", it) }
                    put("screenshot", isScreenshot(p.album, p.name))
                    sent[p.id]?.let { put("preview_path", it) }
                }
            }))
            if (photos.isEmpty()) put("note", "No photos found that Kyllene may see.")
            if (sent.isNotEmpty()) put("note", "Previews are on the gateway at preview_path; look at them from there.")
        }
    }

    private fun allowed(): Boolean {
        fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
                granted(Manifest.permission.READ_MEDIA_IMAGES) || granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> granted(Manifest.permission.READ_MEDIA_IMAGES)
            else -> granted(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    private fun newest(count: Int, screenshots: Boolean): List<Photo> {
        val columns = arrayOf(
            MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME, MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.Images.Media.DATE_ADDED, MediaStore.Images.Media.SIZE, MediaStore.Images.Media.WIDTH,
            MediaStore.Images.Media.HEIGHT, MediaStore.Images.Media.MIME_TYPE, MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
        )
        val out = mutableListOf<Photo>()
        context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, columns, null, null, "${MediaStore.Images.Media.DATE_ADDED} DESC",
        )?.use { c ->
            while (c.moveToNext() && out.size < count) {
                val name = c.getString(1) ?: continue
                val album = c.getString(8)
                if (screenshots && !isScreenshot(album, name)) continue
                val taken = c.getLong(2).takeIf { it > 0 } ?: (c.getLong(3) * 1000)
                out += Photo(c.getLong(0), name, taken, c.getLong(4), c.getInt(5), c.getInt(6), c.getString(7) ?: "image/*", album)
            }
        }
        return out
    }

    private fun isScreenshot(album: String?, name: String): Boolean =
        album?.contains("screenshot", ignoreCase = true) == true || name.startsWith("Screenshot", ignoreCase = true)

    /** An 800-pixel JPEG of [photo] in the cache, or null when it can't be read. */
    private suspend fun preview(photo: Photo): File? = withContext(Dispatchers.IO) {
        val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, photo.id)
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val (w, h) = photoPreviewSize(bounds.outWidth, bounds.outHeight)
            if (w == 0) return@runCatching null
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= w && bounds.outHeight / (sample * 2) >= h) sample *= 2
            val decoded = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: return@runCatching null
            val scaled = Bitmap.createScaledBitmap(decoded, w, h, true)
            val file = File.createTempFile("pt3-preview", ".jpg", context.cacheDir)
            file.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 80, it) }
            if (scaled !== decoded) scaled.recycle()
            decoded.recycle()
            file
        }.getOrNull()
    }
}
