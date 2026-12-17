package dev.hermeskotlin.android.voice

import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.view.KeyEvent
import dev.hermeskotlin.ui.voice.VoiceButton
import dev.hermeskotlin.ui.voice.VoiceKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** The earphones' and the car's buttons that work the voice ([VoiceButton]); any other key isn't one. */
internal fun voiceKey(keyCode: Int): VoiceKey? = when (keyCode) {
    KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> VoiceKey.PlayPause
    KeyEvent.KEYCODE_MEDIA_NEXT -> VoiceKey.Next
    KeyEvent.KEYCODE_MEDIA_STOP -> VoiceKey.Stop
    else -> null
}

/**
 * One key event to [VoiceButton]: true when the chat's voice took it. Known by its device and the time its press went
 * down, so the same press told again (down, up, repeats, or by both the activity and the session) counts once.
 * [inFront]: from the activity, which may start voice; the session's presses only work a voice already on.
 */
internal fun voiceKeyEvent(
    event: KeyEvent,
    inFront: Boolean,
    press: (VoiceKey, Boolean, Int, Long, Int, Boolean) -> Boolean = VoiceButton::press,
): Boolean {
    val key = voiceKey(event.keyCode) ?: return false
    if (event.action != KeyEvent.ACTION_DOWN && event.action != KeyEvent.ACTION_UP) return false
    val downTime = event.downTime.takeIf { it > 0 } ?: event.eventTime
    return press(key, event.action == KeyEvent.ACTION_DOWN, event.repeatCount, downTime, event.deviceId, inFront)
}

/**
 * Holds the earphones' and the car's media buttons while the chat's voice is on, so Play/Pause still talks, sends or
 * skips with Herald out of sight or the phone locked. Android sends the buttons to the app that last played media,
 * and the voice plays as media outside call routing, so they come here rather than to the music app. Inactive while
 * no voice is on, so Read aloud's session and music apps keep the buttons as before. With Herald in front, the
 * activity gets the key first (its onKeyDown and onKeyUp).
 */
class VoiceMediaSession(context: Context, scope: CoroutineScope) : AutoCloseable {
    private val session = MediaSession(context.applicationContext, "Herald voice").apply {
        setCallback(object : MediaSession.Callback() {
            override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                val key = mediaButtonIntent.keyEvent() ?: return false
                return voiceKeyEvent(key, inFront = false) || super.onMediaButtonEvent(mediaButtonIntent)
            }
        })
        // What a car's screen shows for it.
        setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "Hermes voice chat").build())
    }

    private val following = scope.launch {
        VoiceButton.voiceOn.distinctUntilChanged().collect { on ->
            session.setPlaybackState(
                PlaybackState.Builder()
                    .setActions(
                        PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_STOP,
                    )
                    .setState(if (on) PlaybackState.STATE_PLAYING else PlaybackState.STATE_STOPPED, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                    .build(),
            )
            session.isActive = on
        }
    }

    override fun close() {
        following.cancel()
        session.isActive = false
        session.release()
    }
}

@Suppress("DEPRECATION")
private fun Intent.keyEvent(): KeyEvent? =
    if (Build.VERSION.SDK_INT >= 33) getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java) else getParcelableExtra(Intent.EXTRA_KEY_EVENT)
