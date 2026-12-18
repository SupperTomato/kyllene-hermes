package dev.hermeskotlin.core.browser4

import kotlinx.serialization.Serializable

/**
 * The agent's browser docked beside the chat (ui/browser4): one value at the end of `AppSettings` (`browserDock`),
 * this device's only.
 *
 * The pane shows the bot's own screen on the gateway (the Bot Desktop, where Hermes's local browser runs), through the
 * bot's-screen viewer (core/botscreen). Watching is read-only; the user's taps reach the browser only after Take over,
 * as on the bot's screen itself.
 */
@Serializable
data class BrowserDockSettings(
    /**
     * The pane opens by itself while Hermes uses its browser in the open chat (a `browser_*` tool in the current turn),
     * and goes again when a later turn doesn't. On a phone it opens folded to its bar, with no picture until tapped.
     * On, as the work file asked; off, it opens only from the globe.
     */
    val autoOpen: Boolean = true,
    /** The docked pane's width on a desktop or a wide window, in dp, as last dragged; null for the default. */
    val paneWidthDp: Int? = null,
)
