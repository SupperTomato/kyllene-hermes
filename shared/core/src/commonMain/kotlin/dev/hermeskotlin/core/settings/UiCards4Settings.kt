package dev.hermeskotlin.core.settings

import kotlinx.serialization.Serializable

/**
 * Generative cards in replies (round 4, uicards4), kept together in [AppSettings.uiCards4]. Both only change how a
 * reply is drawn: a block the app can't read stays as written, and a card's buttons send only on the user's tap.
 */
@Serializable
data class UiCards4Settings(
    /** A ```ui block (a JSON card the agent writes) drawn as a card instead of code. */
    val uiFences: Boolean = false,
    /** Draw native OpenUI Lang cards and offer to load documents from the gateway plugin. */
    val openUiCards: Boolean = false,
)
