package dev.hermeskotlin.ui.voice

import androidx.compose.runtime.Composable
import dev.hermeskotlin.core.chat.OutgoingAttachment
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.phone.CallClock
import dev.hermeskotlin.core.phone.PreparedOpener
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.voice.AudioApi
import dev.hermeskotlin.core.voice.IncomingSystemCallFailure
import dev.hermeskotlin.core.voice.LiveAnswer
import dev.hermeskotlin.core.voice.LiveAuthFallbackNotice
import dev.hermeskotlin.core.voice.LiveTranscripts
import dev.hermeskotlin.ui.resources.live_calls_transcript_tail_unsaved
import dev.hermeskotlin.ui.resources.live_calls_transcript_unreadable
import dev.hermeskotlin.core.voice.VoiceKeepAlive
import dev.hermeskotlin.core.voice.VoiceLiveStatus
import dev.hermeskotlin.core.voice.liveAuthFallbackNotice
import dev.hermeskotlin.core.voice.liveEngineName
import dev.hermeskotlin.core.voice.liveEngineSignIn
import dev.hermeskotlin.core.voice.liveEngineVendor
import dev.hermeskotlin.ui.resources.Res
import dev.hermeskotlin.ui.resources.live_calls_auth_fallback_quota
import dev.hermeskotlin.ui.resources.live_calls_auth_fallback_refused
import dev.hermeskotlin.ui.resources.live_calls_auth_fallback_to_nous_from_key
import dev.hermeskotlin.ui.resources.live_calls_auth_fallback_to_nous_from_plan
import dev.hermeskotlin.ui.resources.live_calls_muted_by_android
import dev.hermeskotlin.ui.resources.live_calls_muted_in_app
import dev.hermeskotlin.ui.resources.live_calls_system_activation
import dev.hermeskotlin.ui.resources.live_calls_system_pickup_timeout
import dev.hermeskotlin.ui.resources.voice_mute
import dev.hermeskotlin.ui.resources.voice_unmute
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import kotlin.time.TimeSource

/**
 * What a voice chat that may become a live call needs besides its chat: the settings read as it starts, and what a call
 * the agent placed brings along. One value, so the callers' `startChat` lines stay short.
 */
data class LiveCallExtras(
    /** A live call hangs up after this many seconds of silence on both sides; null never. */
    val silenceSeconds: Int? = null,
    /** The call's transcript is kept, and the chat's earlier calls open it (Settings › Voice › Live call memory). */
    val memory: Boolean = true,
    /** What Android's call controls name the call: the bot, or the chat's title. */
    val callName: String? = null,
    /** The Telecom call that rang for this one and was answered (a headset, the watch, Android Auto, the screen). */
    val incomingSystemCallId: String? = null,
    /** The call that rang is through: the agent hears it was answered. */
    val onIncomingReady: () -> Unit = {},
    /** A call the agent placed: its opening, made while the phone rang. */
    val prepared: PreparedOpener? = null,
    /** A call the agent placed: where its time from the answer to the first words goes. */
    val clock: CallClock? = null,
    /** Round 3's live call settings, read as it starts; null: as before (LiveCalls3Settings). */
    val calls3: dev.hermeskotlin.core.settings.LiveCalls3Settings? = null,
)

/**
 * Voice mode with the camera: photos taken while talking wait in the chat's composer tray, and the next thing said takes
 * them along ([take]); one that couldn't be sent puts them back ([restore]).
 */
interface VoicePhotos {
    fun take(): List<OutgoingAttachment>

    fun restore(photos: List<OutgoingAttachment>)

    /** What goes with [transcript]: the photos taken, else one from the camera when the words ask (Wear3Vision). */
    suspend fun forWords(transcript: String): List<OutgoingAttachment> = take()

    object None : VoicePhotos {
        override fun take(): List<OutgoingAttachment> = emptyList()

        override fun restore(photos: List<OutgoingAttachment>) = Unit
    }
}

/** What a call started now takes from [this]: its silence, memory and call controls. */
fun AppSettings.liveCallExtras(callName: String? = null): LiveCallExtras = LiveCallExtras(
    silenceSeconds = liveCallSilenceSeconds.takeIf { it > 0 },
    memory = liveCallMemory,
    callName = callName,
    calls3 = liveCalls3,
)

/** A live call's memory: where its transcript is kept, the earlier calls it opens with, and what the panel says. */
internal class LiveCallMemory(
    val recording: LiveTranscripts.Recording?,
    val earlier: List<LiveTranscripts.EarlierCall>,
    val notice: String?,
)

/**
 * Starts keeping a call held by [device] in [gateway]'s chat [sessionId], and finds that session's earlier calls,
 * the ones read for the same sign-in as this recording. Some that can't be read stay on disk, and [LiveCallMemory.notice]
 * says so. [transcripts] null (memory off, or a platform without it): nothing.
 */
internal suspend fun liveCallMemory(transcripts: LiveTranscripts?, gateway: GatewayUrl, sessionId: String?, device: LiveTranscripts.Device): LiveCallMemory {
    if (transcripts == null) return LiveCallMemory(null, emptyList(), null)
    val earlier = transcripts.earlier(gateway, sessionId)
    val recording = transcripts.begin(gateway, sessionId, device)
    val notice = if (earlier.unreadable > 0 || earlier.failed) {
        runCatching { getString(Res.string.live_calls_transcript_unreadable) }.getOrNull() ?: TRANSCRIPT_UNREADABLE
    } else null
    return LiveCallMemory(recording, recording.opening(earlier), notice)
}

/** What a call's end says when its last transcript pieces couldn't be saved. */
internal suspend fun transcriptTailUnsaved(): String =
    runCatching { getString(Res.string.live_calls_transcript_tail_unsaved) }.getOrNull() ?: TRANSCRIPT_TAIL_UNSAVED

/** The words where the catalogue can't be read (host tests); the app says them in its language. */
private const val TRANSCRIPT_UNREADABLE = "Some earlier live call transcript in this chat couldn't be read. It's kept on this device as it was."
private const val TRANSCRIPT_TAIL_UNSAVED = "The end of this call's transcript couldn't be saved on this device."

/** A monotonic clock in milliseconds from now, for [dev.hermeskotlin.wearlink.LiveSilence]. */
internal fun monotonicMillis(): () -> Long {
    val origin = TimeSource.Monotonic.markNow()
    return { origin.elapsedNow().inWholeMilliseconds }
}

/** The one-time notice for a call the gateway moved off a credential that couldn't take it; null for none. */
internal suspend fun liveAuthFallbackText(answer: LiveAnswer): String? {
    val fallback = answer.authFallback ?: return null
    val kind = liveAuthFallbackNotice(fallback, answer.engine) ?: return null
    val engine = liveEngineName(answer.engine)
    val plan = liveEngineSignIn(answer.engine).orEmpty()
    val vendor = liveEngineVendor(answer.engine)
    return runCatching {
        when (kind) {
            LiveAuthFallbackNotice.Quota -> getString(Res.string.live_calls_auth_fallback_quota, engine, plan, vendor)
            LiveAuthFallbackNotice.Refused -> getString(Res.string.live_calls_auth_fallback_refused, engine, plan, vendor)
            LiveAuthFallbackNotice.ToNousFromKey -> getString(Res.string.live_calls_auth_fallback_to_nous_from_key, engine, vendor)
            LiveAuthFallbackNotice.ToNousFromPlan -> getString(Res.string.live_calls_auth_fallback_to_nous_from_plan, engine, plan)
        }
    }.getOrNull()
}

/**
 * Ends the gateway session a hung-up call was billed on (`release_id`: GPT-Live on Nous credits), off the call's own
 * scope so the hang-up never waits on it. Nothing for a call whose answer named none.
 */
internal fun releaseLiveSession(audio: AudioApi, scope: CoroutineScope, gateway: GatewayUrl, profile: String?, answer: LiveAnswer?) {
    val id = answer?.releaseId ?: return
    scope.launch { runCatching { audio.releaseVoiceLive(gateway, answer.engine, id, profile) } }
}

/** The status a call the agent placed brought from its ringing, when it's for this gateway and profile. */
internal fun LiveCallExtras.ringStatus(gateway: GatewayUrl, profile: String?): VoiceLiveStatus? =
    prepared?.takeIf { it.gateway == gateway && it.profile == profile }?.status

/** Why an incoming system call ended before its voice was ready; null for a hang-up, which needs none. */
internal suspend fun VoiceKeepAlive?.incomingCallError(id: String?): String? =
    when (id?.let { this?.incomingCallFailure(it) }) {
        IncomingSystemCallFailure.ActivationRejected -> runCatching { getString(Res.string.live_calls_system_activation) }.getOrNull()
        IncomingSystemCallFailure.PickupTimedOut -> runCatching { getString(Res.string.live_calls_system_pickup_timeout) }.getOrNull()
        null -> null
    }

/** Runs [resolve], given up (null) when the Telecom call [callId] ends first; [callId] null: just runs it. */
internal suspend fun <T : Any> resolveWhileCallIsPresent(
    callId: String?,
    incoming: StateFlow<String?>?,
    resolve: suspend () -> T,
): T? {
    if (callId == null) return resolve()
    if (incoming == null || incoming.value != callId) return null
    val resolved = coroutineScope {
        val target = async { resolve() }
        val hangup = async { incoming.first { it != callId } }
        try {
            select<T?> {
                hangup.onAwait { null }
                target.onAwait { it }
            }
        } finally {
            target.cancel()
            hangup.cancel()
        }
    }
    // Cancelled children finish before coroutineScope returns: the call can end during that wait.
    return resolved.takeIf { incoming.value == callId }
}

/** What the panel says of the microphone in a system call: muted by Android (a headset, the watch), or here. */
internal fun muteStatus(state: VoiceChatState): StringResource? = when {
    state.mutedBySystem -> Res.string.live_calls_muted_by_android
    state.systemCall && state.muted -> Res.string.live_calls_muted_in_app
    else -> null
}

/** The Mute button's label: Android's mute can only be undone where it was set. */
@Composable
internal fun muteControlLabel(state: VoiceChatState): String = stringResource(
    when {
        state.mutedBySystem -> Res.string.live_calls_muted_by_android
        state.muted -> Res.string.voice_unmute
        else -> Res.string.voice_mute
    },
)
