package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.voice.AudioApi
import dev.hermeskotlin.core.voice.LiveAnswer
import dev.hermeskotlin.core.voice.LiveCall
import dev.hermeskotlin.core.voice.LiveFragment
import dev.hermeskotlin.core.voice.LiveHistoryMessage
import dev.hermeskotlin.core.voice.Recording
import dev.hermeskotlin.core.voice.VoiceActivity
import dev.hermeskotlin.core.voice.VoiceRecorder
import dev.hermeskotlin.ui.resources.Res
import dev.hermeskotlin.ui.resources.port2_live_notes_call_reconnecting
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import org.jetbrains.compose.resources.getString

/*
 * A live call that survives a network drop (Wi-Fi to mobile data, a car handoff). GPT-Live takes no new offer on a call
 * it answered, and the gateway can't resume a GPT-Live session (`resume_handle` on /api/audio/voice-live/session is
 * Gemini Live's alone), so the same call goes on as a new session given the call so far as its history, as Hermes
 * Conduit does (GPTLiveConversationController: connectionDropped, reconnect, recapTurns, rejoinNote,
 * maximumReconnectAttempts; GPTLiveSession.reconnectGrace). What's said while it's down is recorded on the device and
 * handed to the new session as words (Conduit's LiveCallGap). A gateway that refuses the new session (no credential any
 * more, a quota, signed out) ends the call as before.
 */

/** How a live call whose connection was lost is dialled again; see [LiveConversation]. */
internal class LiveRedial(
    /** A new call, not connected yet; null when none can be made, which ends the call. */
    val newCall: () -> LiveCall?,
    /**
     * The gateway's answer to a new session's [offerSdp], opened with [history]. Throws [LiveRedialRefused] when another
     * try can't do better (the gateway refused it), anything else to try again.
     */
    val answer: suspend (offerSdp: String, history: List<LiveHistoryMessage>) -> LiveAnswer,
    /** The new call takes over: the system call's routing applies to it, the panel's audio output is its own. */
    val onNewCall: (LiveCall) -> Unit = {},
    /** The session that dropped, replaced: it's let go (a session billed on Nous credits stops being billed). */
    val onReplaced: (LiveAnswer?) -> Unit = {},
    /** Keeps what's said while the call is down; null keeps nothing, and the voice is told words may be lost. */
    val gap: LiveCallGap? = null,
    /** New sessions tried after a drop before the call ends: at most 1 + [retries] in a row. */
    val retries: Int = LIVE_REDIAL_RETRIES,
    /** How long WebRTC may report the link disconnected before the call is taken as dropped. */
    val graceMs: Long = LIVE_REDIAL_GRACE_MS,
    /** The wait before try [attempt] (0 for the first). */
    val delayMs: (attempt: Int) -> Long = ::liveRedialDelayMs,
)

/** The gateway refused a new session for the call: trying again won't help. */
internal class LiveRedialRefused(message: String) : Exception(message)

/**
 * What a call keeps of what's said while it's down: the microphone is free then (the call that had it is closed), so
 * it's recorded, and transcribed once the call is back.
 */
internal interface LiveCallGap {
    /** Starts keeping what the microphone hears, in [scope]. One already going goes on. */
    fun begin(scope: CoroutineScope)

    /** Lets go of the microphone, which the new call takes, keeping what was heard. */
    suspend fun pause()

    /** What was said meanwhile, as words; null for nothing said, or nothing that could be written down. Once. */
    suspend fun words(): String?

    /** Forgets it all and lets go of the microphone. */
    fun cancel()

    /** The microphone's level while it records, 0..1: a call on standby wakes on it. */
    fun level(): Float = 0f
}

/** The first new session goes at once; the next ones wait 2, 4, 8 s, for a phone moving between networks. */
internal fun liveRedialDelayMs(attempt: Int): Long = if (attempt <= 0) 0 else 1_000L shl attempt

internal const val LIVE_REDIAL_RETRIES = 3
internal const val LIVE_REDIAL_GRACE_MS = 6_000L

/** The call's transcript so far as turns, oldest first: one speaker's pieces in a row are one turn. */
internal fun liveRecapTurns(fragments: List<LiveFragment>): List<Pair<LiveFragment.Speaker, String>> {
    val turns = mutableListOf<Pair<LiveFragment.Speaker, StringBuilder>>()
    for (fragment in fragments) {
        val last = turns.lastOrNull()
        if (last != null && last.first == fragment.speaker) last.second.append(fragment.text)
        else turns += fragment.speaker to StringBuilder(fragment.text)
    }
    return turns.mapNotNull { (speaker, text) ->
        text.toString().replace(WHITESPACE, " ").trim().takeIf { it.isNotEmpty() }?.let { speaker to it }
    }
}

/** Told to the new session once it's up. Written for the model, so not translated (Conduit's rejoinNote). */
internal fun liveRejoinNote(words: String?): String {
    val head = "[The call's connection to you broke and this is a new session for the same call; the conversation so far, " +
        "or as much of it as fits, is in your history."
    if (words.isNullOrBlank()) {
        return "$head Anything the user said while the connection was down wasn't heard. Say in a few words that " +
            "you're back. If your last answer was cut off, or the user's last question got no answer, give it now.]"
    }
    val quoted = words.trim().take(GAP_QUOTED_CHARS)
        .replace('"', '\'')
        // Square brackets would close the note early.
        .replace('[', '(').replace(']', ')')
    return "$head Say in a few words that you're back, then go on.] [While the connection was down, the user said this, " +
        "as transcribed (it may have small mistakes): \"$quoted\". You didn't hear it before. If it needs an answer, " +
        "answer it now; don't repeat it back.]"
}

/** Whether a failed session request is worth trying again: a network failure or a 5xx is; a refusal isn't. */
internal fun liveRedialRetries(result: ApiResult<*>): Boolean = when (result) {
    is ApiResult.Unavailable -> true
    is ApiResult.Failed -> result.status == 408 || result.status >= 500 && result.status != 503
    else -> false
}

/**
 * [event] with its `delegation_id` taken off when it names a request handed over on a session that's gone: the new
 * session never saw it, so what's said for it goes as the call's own commentary.
 */
internal fun withoutStaleDelegation(event: String, stale: Set<String>): String {
    if (stale.isEmpty()) return event
    val parsed = runCatching { redialJson.parseToJsonElement(event).jsonObject }.getOrNull() ?: return event
    val id = (parsed["delegation_id"] as? JsonPrimitive)?.contentOrNull ?: return event
    if (id !in stale) return event
    return JsonObject(parsed + ("delegation_id" to JsonNull)).toString()
}

/** What the panel says while the call reconnects; English where the catalogue can't be read (host tests). */
internal suspend fun liveReconnectingText(): String =
    runCatching { getString(Res.string.port2_live_notes_call_reconnecting) }.getOrNull() ?: RECONNECTING

/**
 * [LiveCallGap] on the device's microphone: one recording from the drop until the new call is answered (at most a
 * minute, the start of what was said kept), then the gateway's speech-to-text writes it down, waited on for a while.
 */
internal class RecorderLiveCallGap(
    private val recorder: VoiceRecorder,
    private val transcribe: suspend (Recording) -> String?,
    private val transcribeWaitMs: Long = GAP_TRANSCRIBE_WAIT_MS,
) : LiveCallGap {
    private var job: Job? = null
    private var kept: Recording? = null
    @kotlin.concurrent.Volatile private var heardLevel = 0f

    override fun level(): Float = if (job?.isActive == true) heardLevel else 0f

    override fun begin(scope: CoroutineScope) {
        if (job?.isActive == true) return
        heardLevel = 0f
        letGo = false
        job = scope.launch {
            // A stretch with nothing said starts again (a call on standby can wait a long time), until it's let go.
            for (stretch in 0 until GAP_MAX_STRETCHES) {
                val heard = try {
                    // Until it's let go: no pause ends it, and nothing said isn't a reason to stop.
                    recorder.record(VoiceActivity(silenceMs = GAP_MAX_MS, idleMs = 0, maxMs = GAP_MAX_MS), onLevel = { heardLevel = it })
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // The microphone couldn't record: the call still comes back, and the voice hears words may be lost.
                    null
                }
                if (heard != null && heard.heardSpeech) kept = heard
                if (heard == null || heard.heardSpeech || letGo) break
            }
        }
    }

    /** Told to let go: the stretch being recorded is the last. */
    @kotlin.concurrent.Volatile private var letGo = false

    override suspend fun pause() {
        val recording = job ?: return
        letGo = true
        recorder.finish()
        // A recorder that hadn't started when it was told to finish would keep the microphone: it's stopped instead.
        if (withTimeoutOrNull(PAUSE_WAIT_MS) { recording.join() } == null) recording.cancel()
        job = null
    }

    override suspend fun words(): String? {
        pause()
        val recording = kept ?: return null
        kept = null
        return runCatching { withTimeoutOrNull(transcribeWaitMs) { transcribe(recording) } }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
    }

    override fun cancel() {
        letGo = true
        job?.let {
            recorder.finish()
            it.cancel()
        }
        job = null
        kept = null
    }

    private companion object {
        const val PAUSE_WAIT_MS = 1_500L
    }
}

/**
 * The [LiveRedial] a phone or desktop call uses: new calls from [newCall], answered by the gateway's
 * `/api/audio/voice-live/session` with the call so far, what's said meanwhile recorded with [recorder] and transcribed
 * by the gateway. [authority]: the sign-in the call's history was read for, as the first session's.
 */
internal fun gatewayLiveRedial(
    newCall: () -> LiveCall?,
    audio: AudioApi,
    recorder: VoiceRecorder?,
    gateway: GatewayUrl,
    profile: String?,
    authority: Long?,
    scope: CoroutineScope,
    onNewCall: (LiveCall) -> Unit,
): LiveRedial = LiveRedial(
    newCall = newCall,
    answer = { offer, history ->
        when (val result = audio.startVoiceLive(gateway, offer, history, profile, authority = authority)) {
            is ApiResult.Success -> result.value.takeIf { it.sdp.isNotBlank() } ?: error("No answer from GPT-Live.")
            else -> if (liveRedialRetries(result)) error("The new session couldn't start.") else throw LiveRedialRefused(liveRedialRefusal(result))
        }
    },
    onNewCall = onNewCall,
    onReplaced = { old -> releaseLiveSession(audio, scope, gateway, profile, old) },
    gap = recorder?.let { r ->
        RecorderLiveCallGap(r, transcribe = { heard -> (audio.transcribe(gateway, heard.bytes, heard.mimeType, profile) as? ApiResult.Success)?.value })
    },
)

private fun liveRedialRefusal(result: ApiResult<*>): String = when (result) {
    is ApiResult.Failed -> result.message
    is ApiResult.Unavailable -> result.message
    else -> "The gateway refused a new session."
}

private val redialJson = Json { ignoreUnknownKeys = true }
private val WHITESPACE = Regex("""\s+""")
private const val RECONNECTING = "Connection lost. Reconnecting the call…"
private const val GAP_QUOTED_CHARS = 1_200
/** About what the tries can take; older audio past it is kept, the rest not recorded. */
private const val GAP_MAX_MS = 60_000L
/** Stretches of [GAP_MAX_MS] a gap or a standby records at most: half an hour. */
private const val GAP_MAX_STRETCHES = 30
private const val GAP_TRANSCRIBE_WAIT_MS = 8_000L
