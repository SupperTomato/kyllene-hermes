package dev.hermeskotlin.android.sensitivecontrol

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import dev.hermeskotlin.android.HeraldActivity
import dev.hermeskotlin.android.notify.AppVisibility
import dev.hermeskotlin.core.chat.AppLink
import dev.hermeskotlin.core.chat.ChatLinks
import dev.hermeskotlin.core.settings.SensitiveControlSettings
import dev.hermeskotlin.core.settings.SensitiveTalkKeyButton
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.ui.sensitivecontrol.SensitiveKeyDecision
import dev.hermeskotlin.ui.sensitivecontrol.SensitiveKeyStep
import dev.hermeskotlin.ui.sensitivecontrol.SensitiveTalkKeyGesture
import dev.hermeskotlin.ui.sensitivecontrol.sensitiveTalkKeyCode
import dev.hermeskotlin.ui.voice.Wear3PttRemote
import dev.hermeskotlin.wearlink.Wear3PttPhase
import org.koin.core.context.GlobalContext

/**
 * The talk key (R3-20-2, after hrideshmg/iris' KeySnifferService; reimplemented, it has no licence): a volume key held,
 * or pressed twice, in any app works the phone's voice chat as the watch's push-to-talk remote does ([Wear3PttRemote]):
 * down starts talking, up sends. It records nothing itself. A short press still changes the volume (the service takes
 * the press and then changes the volume as it would have), phone calls keep their keys, and every other key passes.
 *
 * Its own accessibility service, separate from the screen reader: it can only filter key events, and asks for no window
 * content and no events. Its component is disabled until Settings › Phone › Sensitive powers › Talk key is on, so it
 * isn't even listed in Accessibility before that; Android then asks the person to turn it on there.
 */
class SensitiveTalkKeyService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var gesture: SensitiveTalkKeyGesture? = null
    private var shape: SensitiveControlSettings? = null
    private val timer = Runnable { apply(gesture?.onTimer(SystemClock.uptimeMillis()) ?: return@Runnable) }

    private val settings: SensitiveControlSettings?
        get() = runCatching { GlobalContext.getOrNull()?.getOrNull<SettingsStore>()?.settings?.value?.sensitiveControl }.getOrNull()

    // Deliberately empty: the service asks for no events and reads nothing on screen.
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = reset()

    override fun onUnbind(intent: Intent?): Boolean {
        reset()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        reset()
        super.onDestroy()
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val own = settings
        if (own == null || !own.talkKey) {
            reset()
            return false
        }
        if (event.keyCode != sensitiveTalkKeyCode(own.talkKeyButton)) return false
        if (event.action != KeyEvent.ACTION_DOWN && event.action != KeyEvent.ACTION_UP) return false
        val current = gestureFor(own)
        // A phone call (or one ringing) keeps its volume keys, unless talking is under way and this is its end.
        if (phoneCall() && !current.talking) return false
        val decision = current.onKey(event.action == KeyEvent.ACTION_DOWN, event.repeatCount, event.eventTime)
        apply(decision)
        return decision.consume
    }

    /** The gesture for [own]'s key and kind, made again when either changes (ending any talking first). */
    private fun gestureFor(own: SensitiveControlSettings): SensitiveTalkKeyGesture {
        val now = gesture
        if (now != null && shape?.talkKeyButton == own.talkKeyButton && shape?.talkKeyGesture == own.talkKeyGesture) return now
        reset()
        shape = own
        return SensitiveTalkKeyGesture(own.talkKeyGesture).also { gesture = it }
    }

    private fun apply(decision: SensitiveKeyDecision) {
        handler.removeCallbacks(timer)
        decision.timerAtMs?.let { handler.postAtTime(timer, it) }
        for (step in decision.steps) step(step)
    }

    private fun step(step: SensitiveKeyStep) {
        when (step) {
            SensitiveKeyStep.TalkDown -> press(down = true)
            SensitiveKeyStep.TalkUp -> press(down = false)
            SensitiveKeyStep.Volume -> volume()
        }
    }

    /** Works the voice chat as the watch's remote does; with none open and Kyllene out of sight, opens one. */
    private fun press(down: Boolean) {
        buzz()
        val koin = GlobalContext.getOrNull() ?: return
        val visible = runCatching { koin.get<AppVisibility>().visible.value }.getOrDefault(false)
        val links = koin.getOrNull<ChatLinks>()
        val phase = runCatching {
            Wear3PttRemote.press(down, canStart = visible) { links?.follow(AppLink.VoiceChat) }
        }.getOrDefault(Wear3PttPhase.Idle)
        // No voice chat on the phone: open Kyllene's (an accessibility service may bring an app forward).
        if (down && phase == Wear3PttPhase.NoVoiceChat) openVoiceChat()
    }

    private fun openVoiceChat() {
        runCatching {
            startActivity(
                Intent(this, HeraldActivity::class.java)
                    .setAction(Intent.ACTION_VIEW)
                    .setData(Uri.parse("${AppLink.SCHEME}://voice-chat"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }
    }

    /** The short press it took: the volume changes as that press would have, with the system's volume panel. */
    private fun volume() {
        val audio = getSystemService(AudioManager::class.java) ?: return
        val up = shape?.talkKeyButton == SensitiveTalkKeyButton.VolumeUp
        runCatching {
            audio.adjustSuggestedStreamVolume(
                if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
                AudioManager.USE_DEFAULT_STREAM_TYPE,
                AudioManager.FLAG_SHOW_UI,
            )
        }
    }

    private fun phoneCall(): Boolean {
        val mode = runCatching { getSystemService(AudioManager::class.java)?.mode }.getOrNull() ?: return false
        return mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_RINGTONE ||
            (Build.VERSION.SDK_INT >= 30 && mode == AudioManager.MODE_CALL_SCREENING)
    }

    private fun buzz() {
        runCatching {
            val vibrator = getSystemService(Vibrator::class.java) ?: return
            if (vibrator.hasVibrator()) vibrator.vibrate(VibrationEffect.createOneShot(40, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    /** Stopped, interrupted or turned off: talking under way ends (and sends), nothing waits. */
    private fun reset() {
        handler.removeCallbacks(timer)
        val steps = gesture?.reset().orEmpty()
        gesture = null
        shape = null
        for (step in steps) step(step)
    }
}
