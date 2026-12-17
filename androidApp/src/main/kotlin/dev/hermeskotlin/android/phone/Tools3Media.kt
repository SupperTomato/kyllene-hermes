package dev.hermeskotlin.android.phone

import android.content.Context
import android.media.AudioManager
import android.view.KeyEvent
import dev.hermeskotlin.core.phone.tools3.PhoneMediaAction
import dev.hermeskotlin.core.phone.tools3.parseMediaArgs
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * `phone_media`: presses play, pause, play/pause, next, previous or stop for whatever plays now, through Android's
 * media keys ([pressMediaKey], as a headset's button does: any music or podcast app takes them), or says whether
 * something plays. Nothing to ask: the user hears it and can press it back. Behaviour after hermes-android's
 * `android_media` (SystemKeyExecutor.mediaControl, MIT), sent with AudioManager's own key dispatch.
 */
internal class Tools3Media(private val context: Context) {

    suspend fun run(args: JsonObject): JsonObject {
        val action = parseMediaArgs(args)
        val audio = context.getSystemService(AudioManager::class.java)
        val before = audio?.isMusicActive == true
        val key = keyFor(action)
        if (key != null) {
            pressMediaKey(context, key)
            // Players take a moment to start or stop: read the state again once they had it.
            delay(SETTLE_MS)
        }
        val after = audio?.isMusicActive == true
        return buildJsonObject {
            put("action", action.wire)
            put("was_playing", before)
            put("playing", after)
            if (key != null) put("note", "The key went to the app playing now, or the last one that played.")
        }
    }

    private fun keyFor(action: PhoneMediaAction): Int? = when (action) {
        PhoneMediaAction.Play -> KeyEvent.KEYCODE_MEDIA_PLAY
        PhoneMediaAction.Pause -> KeyEvent.KEYCODE_MEDIA_PAUSE
        PhoneMediaAction.Toggle -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        PhoneMediaAction.Next -> KeyEvent.KEYCODE_MEDIA_NEXT
        PhoneMediaAction.Previous -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
        PhoneMediaAction.Stop -> KeyEvent.KEYCODE_MEDIA_STOP
        PhoneMediaAction.Status -> null
    }

    private companion object {
        const val SETTLE_MS = 600L
    }
}
