package dev.hermeskotlin.ui.chat

import dev.hermeskotlin.core.chat.ApprovalChoice
import dev.hermeskotlin.core.chat.ChatSession
import dev.hermeskotlin.core.chat.InputAnswers
import dev.hermeskotlin.core.chat.InputRequest
import dev.hermeskotlin.core.settings.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject

/**
 * What goes before a one-way voice note's words: the person sent it and walked off, so nothing is to be asked of them.
 * Iris's idea in our words: what can be undone is done at once with sensible defaults, what can't is noted as a task for
 * later instead, and the reply is short.
 */
internal const val DICT3_ONE_WAY_DIRECTIVE =
    "[One-way voice note: I can't see or answer follow-up questions, so don't ask any and don't wait for a reply. " +
        "Do what can be undone straight away (notes, reminders, calendar entries, lookups), choosing sensible defaults " +
        "rather than asking. Don't do anything that can't be undone (sending messages or email, deleting, paying, " +
        "sharing, overwriting): write it down as a task for me to review later instead, and say so. Keep the reply short.]"

/** [text] as a one-way voice note sends it. */
internal fun dictation3OneWayText(text: String): String = "$DICT3_ONE_WAY_DIRECTIVE\n\n$text"

/** How a one-way note's turn answers what it asks: approvals denied, questions skipped; anything else waits. */
internal fun dictation3OneWayAnswer(request: InputRequest): JsonObject? = when (request) {
    is InputRequest.Approval -> InputAnswers.approval(ApprovalChoice.Deny)
    is InputRequest.Clarify -> InputAnswers.clarifyCancel
    else -> null
}

/**
 * One-way voice notes (Settings › Voice): a spoken message, dictated and sent as it was written down or carrying a
 * voice memo, goes with [DICT3_ONE_WAY_DIRECTIVE], and its turn's approvals and questions are answered for the person
 * ([watch]). The composer's chip turns it off (or back on) for the message being written ([toggle]).
 */
class Dictation3OneWay internal constructor(private val scope: CoroutineScope, private val prefs: () -> AppSettings) {
    private val _choice = MutableStateFlow<Boolean?>(null)

    /** The chip's choice for the message being written; null: Settings'. */
    val choice: StateFlow<Boolean?> = _choice.asStateFlow()

    /** Whether the setting is on, so a spoken draft offers the chip. */
    val offered: Boolean get() = prefs().dictation3.oneWay

    /** Whether the message being written goes one-way when it's spoken. */
    fun on(): Boolean = _choice.value ?: offered

    fun toggle() {
        _choice.value = !on()
    }

    /** Back to Settings' choice (another chat's message). */
    internal fun reset() {
        _choice.value = null
    }

    /** The message is going now: one-way when it's [spoken] and on. The chip's choice goes with it. */
    internal fun take(spoken: Boolean): Boolean {
        val oneWay = spoken && offered && on()
        _choice.value = null
        return oneWay
    }

    /**
     * Answers [chat]'s approvals and questions for the person until its turn is over (or [WATCH_MS] passed): nobody is
     * there to.
     */
    internal fun watch(chat: ChatSession) {
        scope.launch {
            val answered = mutableSetOf<String>()
            var started = false
            withTimeoutOrNull(WATCH_MS) {
                chat.state
                    .takeWhile { state -> (state.running || !started).also { if (state.running) started = true } }
                    .collect { state ->
                        for (request in state.inputRequests) {
                            if (!answered.add(request.id)) continue
                            dictation3OneWayAnswer(request)?.let { chat.answer(request, it) }
                        }
                    }
            }
        }
    }

    private companion object {
        /** A one-way turn longer than this is left to answer by hand. */
        const val WATCH_MS = 30 * 60_000L
    }
}
