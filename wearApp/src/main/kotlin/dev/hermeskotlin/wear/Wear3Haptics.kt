package dev.hermeskotlin.wear

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import dev.hermeskotlin.wearlink.ReplyPhase
import dev.hermeskotlin.wearlink.Wear3PttPhase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * The watch's haptic language (R3-23-4, after Silexperience210/hermes-watch's Actions.Signal, MIT): one vibration per
 * event, so what happened is felt without looking. [timings] alternate off and on, in milliseconds, from an off.
 */
enum class WatchSignal(val timings: LongArray) {
    /** The microphone opened: one tick. */
    MicOpen(longArrayOf(0, 25)),
    /** What was said went: two light ticks. */
    Sent(longArrayOf(0, 15, 90, 15)),
    /** The answer is here: short, long, short. */
    Answered(longArrayOf(0, 40, 80, 90, 80, 40)),
    /** Hermes asks something (an approval or a question): three equal. */
    Question(longArrayOf(0, 70, 110, 70, 110, 70)),
    /** The phone dropped away during a turn: two long. */
    Urgent(longArrayOf(0, 380, 180, 380)),
    /** It didn't go: one long. */
    Failed(longArrayOf(0, 450)),
}

/** How strong each on-step of [signal] is, 1..255; the off-steps are 0. Subtle by default ([SUBTLE_AMPLITUDE]). */
internal fun wear3Amplitudes(signal: WatchSignal, strong: Boolean): IntArray =
    IntArray(signal.timings.size) { index -> if (index % 2 == 0) 0 else if (strong) 255 else SUBTLE_AMPLITUDE }

/** A subtle buzz: about a third of the motor's strength. */
internal const val SUBTLE_AMPLITUDE = 90

/** What a change of the turn on screen from [before] to [after] is felt as; null for nothing. */
internal fun wear3TurnSignal(before: WatchTurn?, after: WatchTurn?): WatchSignal? {
    if (after == null) return null
    val phase = after.update.phase
    if (before == null || before.askId != after.askId) {
        return when (phase) {
            ReplyPhase.Failed -> WatchSignal.Failed
            ReplyPhase.Done -> null
            else -> WatchSignal.Sent
        }
    }
    if (before.update.phase == phase) return null
    return when (phase) {
        ReplyPhase.WaitingOnPhone -> WatchSignal.Question
        ReplyPhase.Done -> WatchSignal.Answered
        ReplyPhase.Failed -> WatchSignal.Failed
        else -> null
    }
}

/** What a change of the watch's call from [before] to [after] is felt as; null for nothing. */
internal fun wear3CallSignal(before: WatchCallState?, after: WatchCallState?): WatchSignal? {
    if (after == null) return null
    val was = before?.takeIf { it.id == after.id }?.stage
    if (was == after.stage) return null
    return when (after.stage) {
        CallStage.Live -> WatchSignal.MicOpen
        CallStage.Ended -> if (after.error != null) WatchSignal.Failed else null
        else -> null
    }
}

/** The phone dropped away ([before] answered, [after] doesn't) while a turn ran: that's worth a buzz. */
internal fun wear3PhoneSignal(before: PhoneState, after: PhoneState, turnRunning: Boolean): WatchSignal? =
    if (turnRunning && before == PhoneState.Ready && (after == PhoneState.NotConnected || after == PhoneState.Unreachable)) WatchSignal.Urgent else null

/** What the phone did with a press of the Phone mic remote, as a buzz. */
internal fun wear3PttSignal(phase: Wear3PttPhase): WatchSignal? = when (phase) {
    Wear3PttPhase.Recording -> WatchSignal.MicOpen
    Wear3PttPhase.Sending -> WatchSignal.Sent
    Wear3PttPhase.NoVoiceChat, Wear3PttPhase.Busy -> WatchSignal.Failed
    Wear3PttPhase.Starting, Wear3PttPhase.Idle -> null
}

/** Plays [WatchSignal]s on the watch's motor, subtle unless strong haptics are on, nothing with haptics off. */
class Wear3Haptics private constructor(private val context: Context) {
    private val prefs = Wear3WatchPrefs.of(context)

    @Suppress("DEPRECATION")
    private val vibrator: Vibrator? by lazy {
        if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else context.getSystemService(Vibrator::class.java)
    }

    fun signal(signal: WatchSignal) {
        if (!prefs.haptics.value) return
        val motor = vibrator?.takeIf { it.hasVibrator() } ?: return
        val effect = if (motor.hasAmplitudeControl()) {
            VibrationEffect.createWaveform(signal.timings, wear3Amplitudes(signal, prefs.strongHaptics.value), -1)
        } else {
            VibrationEffect.createWaveform(signal.timings, -1)
        }
        runCatching { motor.vibrate(effect) }
    }

    fun forPtt(phase: Wear3PttPhase) {
        wear3PttSignal(phase)?.let(::signal)
    }

    /** Follows the turn, the call and the phone, buzzing at each change worth feeling. */
    internal fun follow(link: WatchLink, scope: CoroutineScope) {
        scope.launch {
            var before: WatchTurn? = link.turn.value
            link.turn.collect { after ->
                wear3TurnSignal(before, after)?.let(::signal)
                before = after
            }
        }
        scope.launch {
            var before: WatchCallState? = link.call.value
            link.call.collect { after ->
                wear3CallSignal(before, after)?.let(::signal)
                before = after
            }
        }
        scope.launch {
            var before = link.phone.value
            combine(link.phone, link.turn) { phone, turn -> phone to (turn?.running == true) }.collect { (after, running) ->
                wear3PhoneSignal(before, after, running)?.let(::signal)
                before = after
            }
        }
    }

    companion object {
        @Volatile private var instance: Wear3Haptics? = null

        fun of(context: Context): Wear3Haptics =
            instance ?: synchronized(this) { instance ?: Wear3Haptics(context.applicationContext).also { instance = it } }
    }
}
