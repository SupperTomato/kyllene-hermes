package dev.hermeskotlin.ui.chat

import dev.hermeskotlin.ui.voice.VoiceMemoTray
import dev.hermeskotlin.ui.voice.VoiceMemos

/**
 * Round 3's dictation and voice capture in a chat's composer ([ChatActions.dictation3]): what the composer's mic and
 * Send need beyond dictating. [cancelDictation] throws the dictation going on away, its words so far with it (a hold
 * on the mic slid to the ✕). [memos] records voice memos from a held Send, which wait in [memoTray]. [oneWay] sends a
 * spoken message as a one-way voice note; [spokenDraft] says whether the composer's [text] is as dictation left it.
 */
class Dictation3Chat internal constructor(
    private val cancel: () -> Unit,
    val memos: VoiceMemos? = null,
    val memoTray: VoiceMemoTray? = null,
    val oneWay: Dictation3OneWay? = null,
    private val spoken: (String) -> Boolean = { false },
) {
    fun cancelDictation() = cancel()

    /** Whether [text] (the composer's) is what dictation left there, or a memo waits with it: a spoken message. */
    fun spokenDraft(text: String): Boolean = spoken(text) || memoTray?.staged?.value?.isNotEmpty() == true

    /**
     * Another chat takes the composer: a memo still recording (locked) is let go, as its tray goes with the chat, and
     * the one-way chip's choice was for this chat's message.
     */
    internal fun leaving() {
        memos?.cancel()
        memoTray?.clear()
        oneWay?.reset()
    }
}
