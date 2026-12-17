package dev.hermeskotlin.android.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat
import dev.hermeskotlin.core.voice.GapFocusMode
import dev.hermeskotlin.core.voice.GapMusicFocus
import dev.hermeskotlin.ui.voice.LiveCalls3Platform
import dev.hermeskotlin.ui.voice.LiveProximityLock

/*
 * Android's parts for live calls, round 3 (LiveCalls3Platform): the audio focus that lets music play in a call's gaps
 * (R3-13-1), the proximity wake lock that turns the screen off at the ear (R3-13-9), and the audio mode that says a
 * phone call is ringing or on (R3-13-5). After Hermes Live's AndroidCallAudio and Earcons (MIT, mattstyles333 @2c5f4ef).
 */
object LiveCalls3Android {
    private const val TAG = "LiveCalls3"

    fun install(context: Context) {
        val app = context.applicationContext
        LiveCalls3Platform.gapFocus = AndroidGapMusicFocus(app)
        LiveCalls3Platform.proximity = AndroidProximityLock(app)
        watchOtherCalls(app)
    }

    /** A cellular call ringing, on, screened or redirected; a live call's own IN_COMMUNICATION isn't one. */
    internal fun isOtherCall(mode: Int): Boolean = mode == AudioManager.MODE_RINGTONE ||
        mode == AudioManager.MODE_IN_CALL ||
        mode == MODE_CALL_SCREENING ||
        mode == MODE_CALL_REDIRECT ||
        mode == MODE_COMMUNICATION_REDIRECT

    // AudioManager's API 30-33 values, written out for older SDK stubs.
    private const val MODE_CALL_SCREENING = 4
    private const val MODE_CALL_REDIRECT = 5
    private const val MODE_COMMUNICATION_REDIRECT = 6

    /** The audio mode, followed from Android 12 on (OnModeChangedListener); before that, nothing pauses. */
    private fun watchOtherCalls(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        runCatching {
            audio.addOnModeChangedListener(ContextCompat.getMainExecutor(context)) { mode ->
                LiveCalls3Platform.setOtherCall(isOtherCall(mode))
            }
            LiveCalls3Platform.setOtherCall(isOtherCall(audio.mode))
        }.onFailure { Log.w(TAG, "Couldn't follow the audio mode", it) }
    }
}

/** Audio focus for a live call's gaps: held (others pause), ducked, or let go. */
private class AndroidGapMusicFocus(context: Context) : GapMusicFocus {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var current = GapFocusMode.Release
    private var request: AudioFocusRequest? = null

    @Synchronized
    override fun set(mode: GapFocusMode) {
        val manager = audio ?: return
        if (mode == current) return
        when (mode) {
            GapFocusMode.Release -> abandon(manager)
            GapFocusMode.Hold, GapFocusMode.Duck -> {
                // Hold → Duck: the player gets focus back first (it resumes), then a may-duck focus lowers it.
                if (current == GapFocusMode.Hold && mode == GapFocusMode.Duck) abandon(manager)
                val gain = if (mode == GapFocusMode.Hold) AudioManager.AUDIOFOCUS_GAIN_TRANSIENT else AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
                val next = AudioFocusRequest.Builder(gain)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build(),
                    )
                    .setOnAudioFocusChangeListener({ }, main)
                    .setWillPauseWhenDucked(false)
                    .build()
                runCatching { manager.requestAudioFocus(next) }
                request?.takeIf { it !== next && current == GapFocusMode.Duck && mode == GapFocusMode.Hold }?.let { old ->
                    runCatching { manager.abandonAudioFocusRequest(old) }
                }
                request = next
            }
        }
        current = mode
    }

    private fun abandon(manager: AudioManager) {
        request?.let { runCatching { manager.abandonAudioFocusRequest(it) } }
        request = null
    }
}

/** PROXIMITY_SCREEN_OFF_WAKE_LOCK while the call is on the earpiece; let go once nothing is near, so it never flashes. */
private class AndroidProximityLock(context: Context) : LiveProximityLock {
    private val power = context.getSystemService(PowerManager::class.java)
    private var lock: PowerManager.WakeLock? = null

    @Synchronized
    override fun acquire() {
        val manager = power ?: return
        if (lock?.isHeld == true) return
        if (!manager.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) return
        lock = runCatching {
            manager.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "Kyllene:proximity").apply {
                setReferenceCounted(false)
                // Never held past a call that forgot it.
                acquire(MAX_HOLD_MS)
            }
        }.getOrNull()
    }

    @Synchronized
    override fun release() {
        lock?.let { runCatching { if (it.isHeld) it.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY) } }
        lock = null
    }

    private companion object {
        const val MAX_HOLD_MS = 4 * 60 * 60 * 1000L
    }
}
