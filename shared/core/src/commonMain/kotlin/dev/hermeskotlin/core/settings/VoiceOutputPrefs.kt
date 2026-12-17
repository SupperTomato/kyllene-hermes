package dev.hermeskotlin.core.settings

import dev.hermeskotlin.core.voice.DeviceSpeechTuning
import dev.hermeskotlin.core.voice.VOICE_MOOD_HINT

/**
 * The instruction a new chat starts with: what Settings has ([instruction], trimmed), then the mood-tag hint while
 * [moodTags] is on; null when there's neither.
 */
fun withVoiceMoodHint(instruction: String, moodTags: Boolean): String? =
    listOfNotNull(instruction.trim().takeIf { it.isNotEmpty() }, VOICE_MOOD_HINT.takeIf { moodTags }).joinToString("\n\n").takeIf { it.isNotEmpty() }

/** How the phone's own voice speaks, from Settings › Voice. */
val AppSettings.deviceSpeechTuning: DeviceSpeechTuning
    get() = DeviceSpeechTuning(
        engine = deviceSpeechEngine.takeIf { it.isNotBlank() },
        rate = deviceSpeechRate.coerceIn(DeviceSpeechTuning.MIN, DeviceSpeechTuning.MAX),
        pitch = deviceSpeechPitch.coerceIn(DeviceSpeechTuning.MIN, DeviceSpeechTuning.MAX),
    )
