package dev.hermeskotlin.core.settings

import kotlinx.serialization.Serializable

/**
 * Round 3's dictation and voice capture settings, kept together in [AppSettings.dictation3] so they take one field
 * there: dictation that carries on when the chat is left.
 */
@Serializable
data class Dictation3Settings(
    /**
     * A dictation started in a chat keeps going when another chat or page opens, shown on a floating pill, and its
     * words go into that chat's draft. Off: leaving the chat stops it, as before.
     */
    val carryOn: Boolean = true,
    /**
     * A finished composer dictation is sent as soon as its words land, with no tap on Send, unless files wait in the
     * tray or an edit is open. Off: it waits in the draft.
     */
    val autoSend: Boolean = false,
)
