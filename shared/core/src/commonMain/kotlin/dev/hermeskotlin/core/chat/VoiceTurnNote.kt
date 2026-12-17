package dev.hermeskotlin.core.chat

import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.put

/**
 * What the next spoken turn tells the agent about how its last spoken line played. [interrupted]: it wasn't heard to
 * its end, which every gateway in the supported window takes (`prompt.submit`'s `interrupted`: the turn's model
 * message gets Hermes's own note). [playback]: a fuller note, for a gateway that takes `voice_playback`
 * (`AudioApi.playbackFeedback`); others never get the field, which they'd refuse.
 */
data class VoiceTurnNote(val interrupted: Boolean = false, val playback: String? = null) {
    val isEmpty: Boolean get() = !interrupted && playback.isNullOrBlank()
}

/** Puts [note]'s fields on a `prompt.submit` of a spoken turn. */
internal fun JsonObjectBuilder.putVoiceTurnNote(note: VoiceTurnNote?) {
    if (note == null) return
    if (note.interrupted) put("interrupted", true)
    note.playback?.takeIf { it.isNotBlank() }?.let { put("voice_playback", it.take(VOICE_PLAYBACK_MAX)) }
}

private const val VOICE_PLAYBACK_MAX = 1_000
