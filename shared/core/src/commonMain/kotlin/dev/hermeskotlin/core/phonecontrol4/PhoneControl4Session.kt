package dev.hermeskotlin.core.phonecontrol4

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Which way to the screen a session uses. */
enum class ControlWay { Accessibility, Shizuku }

/** Why a control session ended. */
enum class ControlEnd { Stopped, Locked, TimeUp, Agent, SwitchedOff, OtherChat }

/** One approved control session: for one chat, until [endsAt], through [way]. */
data class ControlSession(
    val id: Long,
    val chat: String,
    val way: ControlWay,
    val startedAt: Long,
    val endsAt: Long,
    val steps: Int = 0,
)

/**
 * The control sessions (one at a time). A session starts only after the user allowed it on the phone, lasts at most
 * the minutes Settings gives, and ends on Stop, on a screen lock, when its time is up, when the agent says so, or when
 * screen control is switched off. A call from another chat never uses it: that chat asks for its own.
 */
class PhoneControl4Sessions(private val now: () -> Long) {
    private val _active = MutableStateFlow<ControlSession?>(null)

    /** The session running now, for the notification, the settings page and the faster look for calls. */
    val active: StateFlow<ControlSession?> = _active.asStateFlow()

    private val _ended = MutableStateFlow<ControlEnd?>(null)

    /** How the last session ended. */
    val ended: StateFlow<ControlEnd?> = _ended.asStateFlow()

    private var ids = 0L

    /** The session [chat] may use now, or null: none, another chat's, or one whose time is up (which ends it). */
    fun current(chat: String): ControlSession? {
        val session = _active.value ?: return null
        if (now() >= session.endsAt) {
            end(ControlEnd.TimeUp)
            return null
        }
        return session.takeIf { it.chat == chat }
    }

    /** Starts a session for [chat] after the user allowed it; another chat's ends first. */
    fun start(chat: String, way: ControlWay, minutes: Int): ControlSession {
        _active.value?.let { if (it.chat != chat) end(ControlEnd.OtherChat) }
        val at = now()
        val session = ControlSession(++ids, chat, way, at, at + minutes.coerceAtLeast(1) * 60_000L)
        _active.value = session
        _ended.value = null
        return session
    }

    /** Counts a step done in [session], if it's still the one running. */
    fun stepped(session: ControlSession) {
        val current = _active.value ?: return
        if (current.id == session.id) _active.value = current.copy(steps = current.steps + 1)
    }

    /** Ends the session running, if any; [onlyId] ends it only if it's that one. */
    fun end(reason: ControlEnd, onlyId: Long? = null) {
        val current = _active.value ?: return
        if (onlyId != null && current.id != onlyId) return
        _active.value = null
        _ended.value = reason
    }

    /** Milliseconds left in the session running, 0 when none. */
    fun remainingMs(): Long = _active.value?.let { (it.endsAt - now()).coerceAtLeast(0) } ?: 0
}

/** Whether a control session runs anywhere in the app: the phone then looks for the agent's calls more often. */
object PhoneControl4Live {
    val active = MutableStateFlow(false)

    /** How often the phone looks for waiting calls while a session runs (else every 15 s). */
    const val POLL_MS = 1_500L
}

/** Where Shizuku stands on this phone. */
enum class ShizukuState { NotInBuild, NotInstalled, NotRunning, TooOld, NeedsPermission, Ready }

/**
 * What the settings page needs of the phone for screen control (registered by the Android app; absent on the desktop
 * and in previews).
 */
interface PhoneControl4Device {
    /** Whether Luna's control service is turned on in Android's Accessibility settings and running. */
    fun serviceOn(): Boolean

    /** Opens Android's Accessibility settings, where the user turns the service on or off. */
    fun openAccessibilitySettings()

    fun shizukuState(): ShizukuState

    /** Asks Shizuku to let Luna use it (Shizuku shows its own prompt). */
    fun requestShizuku()

    /** Opens the Shizuku app, or its page in a store, when it isn't running or installed. */
    fun openShizuku()

    val sessions: PhoneControl4Sessions

    /** Ends the session running now. */
    fun stop()

    /** The apps a person can open, as (package, name), by name. */
    suspend fun apps(): List<Pair<String, String>>
}
