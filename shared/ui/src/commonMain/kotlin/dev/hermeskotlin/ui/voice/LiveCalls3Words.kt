package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.voice.LiveCallEndReason
import dev.hermeskotlin.ui.resources.Res
import dev.hermeskotlin.ui.resources.lc3_cap_ended
import dev.hermeskotlin.ui.resources.lc3_preflight_agent
import dev.hermeskotlin.ui.resources.lc3_preflight_stt
import dev.hermeskotlin.ui.resources.lc3_preflight_tts
import dev.hermeskotlin.ui.resources.lc3_steer_refused
import dev.hermeskotlin.ui.resources.lc3_summary_reason_cap
import dev.hermeskotlin.ui.resources.lc3_summary_reason_dropped
import dev.hermeskotlin.ui.resources.lc3_summary_reason_ended
import dev.hermeskotlin.ui.resources.lc3_summary_reason_goodbye
import dev.hermeskotlin.ui.resources.lc3_summary_reason_idle
import dev.hermeskotlin.ui.resources.lc3_summary_reason_you
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString

/*
 * The words round 3's live call code says outside composition. Android host tests have no resources: each falls back
 * to English, as the rest of the voice code does.
 */

internal suspend fun liveCapReason(minutes: Int): String =
    runCatching { getString(Res.string.lc3_cap_ended, minutes) }.getOrNull() ?: "The live call reached its $minutes-minute limit."

internal suspend fun liveSteerRefusedText(): String =
    runCatching { getString(Res.string.lc3_steer_refused) }.getOrNull() ?: "Hermes couldn't add that to the running task."

/** Why a call ended, as its summary says it. */
internal fun liveEndReasonText(reason: LiveCallEndReason): StringResource = when (reason) {
    LiveCallEndReason.You -> Res.string.lc3_summary_reason_you
    LiveCallEndReason.Goodbye -> Res.string.lc3_summary_reason_goodbye
    LiveCallEndReason.Idle -> Res.string.lc3_summary_reason_idle
    LiveCallEndReason.Cap -> Res.string.lc3_summary_reason_cap
    LiveCallEndReason.Dropped -> Res.string.lc3_summary_reason_dropped
    LiveCallEndReason.Ended -> Res.string.lc3_summary_reason_ended
}

/** Which part of a chained voice chat failed its check before listening (VoicePreflight). */
internal enum class VoicePreflightPart { Agent, SpeechToText, TextToSpeech }

internal suspend fun voicePreflightText(part: VoicePreflightPart, server: String): String {
    val (key, english) = when (part) {
        VoicePreflightPart.Agent -> Res.string.lc3_preflight_agent to "Can’t reach Hermes on $server."
        VoicePreflightPart.SpeechToText -> Res.string.lc3_preflight_stt to "Can’t reach speech-to-text on $server."
        VoicePreflightPart.TextToSpeech -> Res.string.lc3_preflight_tts to "Can’t reach text-to-speech on $server."
    }
    return runCatching { getString(key, server) }.getOrNull() ?: english
}
