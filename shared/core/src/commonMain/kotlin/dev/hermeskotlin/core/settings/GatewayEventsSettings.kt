package dev.hermeskotlin.core.settings

import kotlinx.serialization.Serializable

/**
 * Settings › Chat, gateway and turn status (round 3, gateway-events): one value at the end of [AppSettings]
 * (`gatewayEvents`). What only shows in the chat is on; what sends anything by itself is off until turned on.
 */
@Serializable
data class GatewayEventsSettings(
    /** Seconds a running turn may send nothing (no tool at work) before the chat says it may be stuck; 0 never. */
    val stallSeconds: Int = GATEWAY_EVENTS_STALL_DEFAULT,
    /**
     * When a reply stops on a usage limit that says when it lifts, ask the same question again a minute after, while the
     * chat stays open. Off by default: it starts a paid turn nobody sent. On, the chat says what goes and when, with Cancel.
     */
    val askAgainOnLimit: Boolean = false,
    /** A warning in the chat when the gateway's computer runs low on memory or disk, or restarted out of memory. */
    val hostPressureBanner: Boolean = true,
    /** Live output of the agent's background processes as cards in the chat. */
    val processOutputCards: Boolean = true,
)

const val GATEWAY_EVENTS_STALL_DEFAULT = 90

/** The stalled-turn thresholds Settings offers, in seconds; 0 is off. */
val GATEWAY_EVENTS_STALL_CHOICES = listOf(0, 60, 90, 180, 300)
