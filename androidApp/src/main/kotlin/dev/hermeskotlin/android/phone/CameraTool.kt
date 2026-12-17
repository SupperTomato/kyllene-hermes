package dev.hermeskotlin.android.phone

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.phone.CameraRequest
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.parseCameraArgs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID

/**
 * `phone_camera`: a photo or a short video with the back or front camera. Asked first while approval is on; either
 * way it opens Kyllene's capture screen, which counts down in large numbers with Cancel before anything is taken, as
 * Android only lets an app in front use the camera. Saved to the gallery; only its details go back to the agent,
 * unless it asked to `send` it, when it's put on the gateway for the agent to look at.
 */
internal class CameraTool(
    private val context: Context,
    private val confirmations: PhoneConfirmations,
    private val uploads: PhoneToolUploads?,
) {
    suspend fun run(args: JsonObject): JsonObject {
        val request = parseCameraArgs(args)
        if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) throw PhoneToolException("The phone has no camera.")
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            throw PhoneToolException("Kyllene may not use the camera; the user can allow it in Settings › Phone tools.")
        }
        val key = UUID.randomUUID().toString()
        val outcome = CompletableDeferred<CameraOutcome>()
        PhoneCameraActivity.waiting[key] = outcome
        try {
            val question = confirmations.text(
                when {
                    request.video && request.front -> R.string.pt2_camera_question_video_front
                    request.video -> R.string.pt2_camera_question_video
                    request.front -> R.string.pt2_camera_question_photo_front
                    else -> R.string.pt2_camera_question_photo
                },
            ) + if (request.send) "\n" + confirmations.text(R.string.pt2_camera_question_send) else ""
            confirmations.confirm(PhoneTool.Camera, question, confirmations.text(R.string.pt2_camera_title), needsActivity = true) { from ->
                from.startActivity(PhoneCameraActivity.intent(from, key, request.video, request.front, request.countdownSeconds, request.videoSeconds))
            }
            val waitMs = (request.countdownSeconds + (if (request.video) request.videoSeconds else 0) + SETTLE_S) * 1000L
            val result = withTimeoutOrNull(waitMs) { outcome.await() } ?: throw PhoneToolException("The capture screen didn't finish in time.")
            return answer(result, request)
        } finally {
            PhoneCameraActivity.waiting.remove(key)
        }
    }

    private suspend fun answer(result: CameraOutcome, request: CameraRequest): JsonObject = when (result) {
        CameraOutcome.Cancelled -> throw PhoneToolException("The user cancelled it on the phone.")
        is CameraOutcome.Failed -> throw PhoneToolException(result.why)
        is CameraOutcome.Saved -> {
            val path = if (request.send) uploads?.upload(result.uri, result.shownAt.substringAfterLast('/'), result.mime) else null
            buildJsonObject {
                put("taken", if (request.video) "video" else "photo")
                put("camera", if (request.front) "front" else "back")
                put("width", result.width)
                put("height", result.height)
                put("size_bytes", result.sizeBytes)
                put("mime", result.mime)
                result.durationMs?.let { put("duration_seconds", it / 1000) }
                put("saved_on_phone", result.shownAt)
                if (path != null) {
                    put("path", path)
                    put("note", "The file is on the gateway at path; look at it from there.")
                } else {
                    put("note", "Saved in the phone's gallery only; send=true puts a copy on the gateway.")
                }
            }
        }
    }

    private companion object {
        /** The camera opening and the file being written, on top of the countdown and the video. */
        const val SETTLE_S = 20
    }
}
