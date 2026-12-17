package dev.hermeskotlin.core.voice

import kotlinx.coroutines.flow.StateFlow

/**
 * Keeps a voice chat going while Herald is out of sight (the screen off, another app in front), the way a
 * phone call does. On Android, a microphone foreground service with an ongoing notification.
 */
interface VoiceKeepAlive {
    /**
     * Holds the voice chat up until [release]. [onEnd] runs when the person ends it from outside the app (the
     * notification's End). False when the platform refused at once, and [onLost] runs when it refuses later;
     * either way the chat should end when the app goes away.
     */
    fun hold(onEnd: () -> Unit, onLost: () -> Unit = {}): Boolean

    /**
     * Registers a live call with the platform's call controls (Android Telecom: headset buttons, Wear OS, Android
     * Auto), named [name]; null where there are none, the setting is off, or the platform refused. [onMute] hears the
     * platform's mute; [onEnd] its hang-up.
     */
    suspend fun registerLiveCall(name: String, onMute: (Boolean) -> Unit, onEnd: () -> Unit): LiveSystemCall? = null

    /** The id of the incoming system call registered now, while it can be answered or attached. */
    val incomingLiveCall: StateFlow<String?>? get() = null

    /** Takes over the answered incoming system call [id] for a live call; null when it's gone. */
    suspend fun attachIncomingLiveCall(id: String, onMute: (Boolean) -> Unit, onEnd: () -> Unit): LiveSystemCall? = null

    /** Ends the answered incoming system call [id] so the chat goes on in the app (the chained voice); false if gone. */
    suspend fun handOffIncomingCallToApp(id: String): Boolean = false

    /** Why the incoming system call [id] ended before the voice was ready; null for a hang-up, which needs none. */
    fun incomingCallFailure(id: String): IncomingSystemCallFailure? = null

    /** Whether this device can register calls with the platform's call controls at all. */
    fun supportsCallControls(): Boolean = false

    fun release()

    /**
     * What the call's notification's own controls do while it's held: [onMute] when its Mute or Unmute is tapped, with
     * the state wanted; [onOpen] when the call itself is tapped, so the screen comes back to it.
     */
    fun controls(onMute: (Boolean) -> Unit, onOpen: () -> Unit) {}

    /** Whether a notification shows the call ([show]): only then is its notice worded as the chat goes. */
    val showsNotices: Boolean get() = false

    /** What the call's ongoing notification says now; called as the chat changes, at most every couple of seconds. */
    fun show(notice: VoiceCallNotice) {}
}

enum class IncomingSystemCallFailure { ActivationRejected, PickupTimedOut }

/** A live call as the platform's call controls know it. */
interface LiveSystemCall {
    /** The platform's routes for the call (Telecom's endpoints), replacing the call's own picker. */
    val audioOutput: LiveAudioOutput? get() = null

    /** Makes the registered call active. Throws when the platform refuses. */
    suspend fun activate()

    fun close()
}
