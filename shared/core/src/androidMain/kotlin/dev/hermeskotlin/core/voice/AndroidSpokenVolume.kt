package dev.hermeskotlin.core.voice

import android.media.AudioManager
import android.os.Build

/**
 * The volume a spoken reply plays at, 0..1: the media volume ([spokenReplyAttributes]), or the call volume while a
 * chained chat holds call routing ([callAudio]). Null when it can't be read.
 */
internal fun spokenVolumeOf(audio: AudioManager, callAudio: Boolean): Float? = runCatching {
    val stream = spokenStream(callAudio)
    val max = audio.getStreamMaxVolume(stream)
    val min = streamMin(audio, stream)
    if (max <= min) null else (audio.getStreamVolume(stream) - min).toFloat() / (max - min)
}.getOrNull()

/**
 * Turns the spoken reply's volume up to a third of its range if it's under that, showing the system's volume panel so
 * the person sees it and can set it as they like.
 */
internal fun raiseSpokenVolumeOf(audio: AudioManager, callAudio: Boolean) {
    runCatching {
        val stream = spokenStream(callAudio)
        val max = audio.getStreamMaxVolume(stream)
        val min = streamMin(audio, stream)
        val wanted = min + (max - min + 2) / 3
        if (audio.getStreamVolume(stream) < wanted) {
            audio.setStreamVolume(stream, wanted, AudioManager.FLAG_SHOW_UI)
        } else {
            audio.adjustStreamVolume(stream, AudioManager.ADJUST_SAME, AudioManager.FLAG_SHOW_UI)
        }
    }
}

private fun spokenStream(callAudio: Boolean) = if (callAudio) AudioManager.STREAM_VOICE_CALL else AudioManager.STREAM_MUSIC

private fun streamMin(audio: AudioManager, stream: Int) = if (Build.VERSION.SDK_INT >= 28) audio.getStreamMinVolume(stream) else 0
