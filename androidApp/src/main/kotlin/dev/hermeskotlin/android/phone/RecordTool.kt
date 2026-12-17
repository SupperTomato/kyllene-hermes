package dev.hermeskotlin.android.phone

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.RecordRequest
import dev.hermeskotlin.core.phone.parseRecordArgs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * `phone_record_audio`: start, stop or ask about a recording from the phone's microphone. Starting is asked first
 * while approval is on, and runs from the user's tap or with Kyllene in front, as Android wants for the microphone; a
 * notification with Stop stays up the whole time. Stop hands the file over: saved in the phone's Recordings/Kyllene,
 * and (unless send is false) put on the gateway for the agent to transcribe.
 */
internal class RecordTool(
    private val context: Context,
    private val confirmations: PhoneConfirmations,
    private val uploads: PhoneToolUploads?,
) {
    suspend fun run(args: JsonObject): JsonObject {
        val request = parseRecordArgs(args)
        return when (request.action) {
            RecordRequest.Action.Start -> start(request)
            RecordRequest.Action.Stop -> stop(request.send)
            RecordRequest.Action.Status -> status()
        }
    }

    private suspend fun start(request: RecordRequest): JsonObject {
        if (PhoneRecordings.state.value is PhoneRecordings.State.Recording) throw PhoneToolException("A recording is already running; stop it first.")
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            throw PhoneToolException("Kyllene may not use the microphone; the user can allow it in Settings › Phone tools.")
        }
        // A recording handed over to no one yet goes, as a new one starts.
        PhoneRecordings.take()
        PhoneRecordings.set(PhoneRecordings.State.Idle)
        val minutes = (request.maxSeconds + 59) / 60
        confirmations.confirm(
            PhoneTool.Record,
            confirmations.text(R.string.pt2_record_question, minutes),
            confirmations.text(R.string.pt2_record_question_title),
            needsActivity = true,
        ) { from -> PhoneRecordingService.start(from, request.maxSeconds) }
        val state = withTimeoutOrNull(START_MS) {
            PhoneRecordings.state.first { it is PhoneRecordings.State.Recording || it is PhoneRecordings.State.Failed }
        } ?: throw PhoneToolException("The recording didn't start.")
        if (state is PhoneRecordings.State.Failed) throw PhoneToolException(state.why)
        return buildJsonObject {
            put("recording", true)
            put("max_seconds", request.maxSeconds)
            put("note", "Recording. Call again with action=stop to end it and get the file; it stops by itself at max_seconds.")
        }
    }

    private suspend fun stop(send: Boolean): JsonObject {
        if (PhoneRecordings.state.value is PhoneRecordings.State.Recording) {
            PhoneRecordingService.stop(context)
            withTimeoutOrNull(START_MS) { PhoneRecordings.state.first { it !is PhoneRecordings.State.Recording } }
                ?: throw PhoneToolException("The recording didn't stop.")
        }
        (PhoneRecordings.state.value as? PhoneRecordings.State.Failed)?.let {
            PhoneRecordings.set(PhoneRecordings.State.Idle)
            throw PhoneToolException(it.why)
        }
        val done = PhoneRecordings.take() ?: throw PhoneToolException("No recording is running or waiting.")
        val path = if (send) uploads?.upload(done.uri, done.name, PhoneRecordingService.MIME) else null
        return buildJsonObject {
            put("recording", false)
            put("duration_seconds", done.durationMs / 1000)
            put("size_bytes", done.sizeBytes)
            put("mime", PhoneRecordingService.MIME)
            put("saved_on_phone", done.shownAt)
            if (path != null) {
                put("path", path)
                put("note", "The file is on the gateway at path; transcribe or read it from there.")
            } else {
                put("note", "Kept on the phone only.")
            }
        }
    }

    private fun status(): JsonObject = buildJsonObject {
        when (val state = PhoneRecordings.state.value) {
            is PhoneRecordings.State.Recording -> {
                put("recording", true)
                put("seconds_so_far", (SystemClock.elapsedRealtime() - state.startedAtElapsed) / 1000)
                put("max_seconds", state.maxSeconds)
            }
            is PhoneRecordings.State.Done -> {
                put("recording", false)
                put("waiting", true)
                put("note", "A recording ended and waits: action=stop hands it over.")
            }
            else -> put("recording", false)
        }
    }

    private companion object {
        /** The service starts or stops within a few seconds, or something stopped it. */
        const val START_MS = 8_000L
    }
}
