package dev.hermeskotlin.core.wear

import dev.hermeskotlin.core.gateway.SavedGateway
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * A gateway picked on the watch ([WatchRelay.switchGateway]), handed to the app's screens while they're up, so they
 * move there as their own gateways sheet would (route, connection and all). With no screens up, the relay moves the
 * phone itself, and the screens find it there when they open.
 */
object WatchGatewaySwitch {
    private val screens = MutableStateFlow<(suspend (SavedGateway) -> Unit)?>(null)

    /** Opens what the watch picks through [open] for as long as the caller runs (the app's view model scope). */
    suspend fun follow(open: suspend (SavedGateway) -> Unit): Nothing {
        screens.value = open
        try {
            awaitCancellation()
        } finally {
            screens.compareAndSet(open, null)
        }
    }

    /** Hands [gateway] to the screens; false when none are up to take it. */
    internal suspend fun handOver(gateway: SavedGateway): Boolean {
        val open = screens.value ?: return false
        open(gateway)
        return true
    }
}
