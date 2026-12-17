package dev.hermeskotlin.ui.chat

import dev.hermeskotlin.ui.voice.VoiceMemoTray
import dev.hermeskotlin.ui.voice.VoiceMemos

/**
 * Round 3's dictation and voice capture in a chat's composer ([ChatActions.dictation3]): what the composer's mic and
 * Send need beyond dictating. [cancelDictation] throws the dictation going on away, its words so far with it (a hold
 * on the mic slid to the ✕). [memos] records voice memos from a held Send, which wait in [memoTray].
 */
class Dictation3Chat internal constructor(
    private val cancel: () -> Unit,
    val memos: VoiceMemos? = null,
    val memoTray: VoiceMemoTray? = null,
) {
    fun cancelDictation() = cancel()

    /**
     * Another chat takes the composer: a memo still recording (locked) is let go, as its tray goes with the chat; one
     * kept goes on being written down for its own chat's draft only if it's still open.
     */
    internal fun leaving() {
        memos?.cancel()
        memoTray?.clear()
    }
}
