package dev.hermeskotlin.ui.chat

/**
 * Round 3's dictation and voice capture in a chat's composer ([ChatActions.dictation3]): what the composer's mic and
 * Send need beyond dictating. [cancelDictation] throws the dictation going on away, its words so far with it (a hold
 * on the mic slid to the ✕).
 */
class Dictation3Chat internal constructor(
    private val cancel: () -> Unit,
) {
    fun cancelDictation() = cancel()
}
