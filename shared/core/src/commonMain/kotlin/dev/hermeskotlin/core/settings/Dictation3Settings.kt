package dev.hermeskotlin.core.settings

import dev.hermeskotlin.core.voice.ChineseScript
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
    /** Holding the composer's Send records a voice memo, sent as an audio file; a tap still sends. */
    val holdSendMemo: Boolean = true,
    /** A voice memo's words are written down (by the gateway) into the message beside it, to look over before Send. */
    val memoWords: Boolean = true,
    /** A voice memo is sent as soon as the finger lets go (once its words are in); off, it waits in the tray. */
    val memoSendOnRelease: Boolean = false,
    /**
     * The script Chinese dictation is written in: Mandarin is asked for as zh-CN or zh-TW to match, and the words are
     * converted with ICU. Cantonese stays as spoken.
     */
    val chineseScript: ChineseScript = ChineseScript.AsSpoken,
    /**
     * A spoken message (sent as dictation left it, or with a voice memo) goes as a one-way voice note: the agent is told
     * nobody will answer follow-up questions, and the turn's approvals are denied and questions skipped for the person.
     */
    val oneWay: Boolean = false,
    /** Gateway dictations are kept with their recordings on the device for seven days, to play back and correct. */
    val keepForReview: Boolean = false,
)
