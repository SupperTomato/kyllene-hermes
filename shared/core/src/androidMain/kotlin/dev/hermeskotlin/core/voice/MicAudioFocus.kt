package dev.hermeskotlin.core.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager

/**
 * The phone's audio focus for as long as a microphone is open, so whatever was playing (music, a podcast, a video)
 * pauses rather than bleeding into what's said, and starts again by itself once every holder has let go. One for the
 * app: a voice chat holds it from its first listen to its end, so the music doesn't come back between turns, and each
 * recording or recognizer holds it too while it listens.
 *
 * Herald's own voice plays as media without asking for focus, so holding it never silences the replies.
 */
internal object MicAudioFocus {
    private val lock = Any()
    private var holders = 0
    private var manager: AudioManager? = null

    private val request: AudioFocusRequest by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            // Nothing to do when another app takes it back: the microphone listens on regardless.
            .setOnAudioFocusChangeListener { }
            .build()
    }

    /** Takes the focus (the first holder asks for it); the returned action lets go, once, whatever it's called. */
    fun take(context: Context?): () -> Unit {
        val audio = context?.getSystemService(AudioManager::class.java) ?: return {}
        synchronized(lock) {
            if (holders++ == 0) {
                manager = audio
                runCatching { audio.requestAudioFocus(request) }
            }
        }
        var released = false
        return {
            synchronized(lock) {
                if (!released) {
                    released = true
                    if (--holders == 0) {
                        runCatching { manager?.abandonAudioFocusRequest(request) }
                        manager = null
                    }
                }
            }
        }
    }
}
