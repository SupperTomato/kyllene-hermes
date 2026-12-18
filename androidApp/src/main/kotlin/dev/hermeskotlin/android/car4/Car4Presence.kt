package dev.hermeskotlin.android.car4

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/*
 * Android Auto (car4): whether the phone is projecting to a car now, and whether Luna's car screens are in use. Set by
 * the `full` flavour (Car4Platform.kt watches Android Auto's connection; AutoCallService's session says when its screens
 * are open); `foss` has no Android Auto, so both stay false there and nothing of the car changes the phone.
 */
object Car4Presence {
    private val _projecting = MutableStateFlow(false)

    /** Android Auto shows this phone on a car's screen now: reply notifications are made for the car then (Car4Notices). */
    val projecting: StateFlow<Boolean> = _projecting.asStateFlow()

    private val _screens = MutableStateFlow(0)

    /** Luna's screens are open on the car (a session of AutoCallService), counted: a new session can start before the old ends. */
    val screensOpen: Flow<Boolean> = _screens.map { it > 0 }

    private val _asking = MutableStateFlow(false)

    /** A request made in the car is being answered or read aloud (the car's relay is busy). */
    val asking: StateFlow<Boolean> = _asking.asStateFlow()

    fun projecting(on: Boolean) {
        _projecting.value = on
    }

    fun screenOpened() {
        _screens.value += 1
    }

    fun screenClosed() {
        _screens.value = (_screens.value - 1).coerceAtLeast(0)
    }

    fun asking(on: Boolean) {
        _asking.value = on
    }

    /**
     * [watch] (the watch relay's busy) or the car using the gateway: its screens open or a request of its own running.
     * The app keeps its socket awake meanwhile, as it does for a watch's turn (HermesApplication's heartbeat).
     */
    fun orBusy(watch: Flow<Boolean>): Flow<Boolean> =
        combine(watch, screensOpen, _asking) { watchBusy, open, asking -> watchBusy || open || asking }

    /** For tests: nothing projecting, nothing open. */
    internal fun reset() {
        _projecting.value = false
        _screens.value = 0
        _asking.value = false
    }
}
