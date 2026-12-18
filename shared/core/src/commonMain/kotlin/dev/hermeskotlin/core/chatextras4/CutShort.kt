package dev.hermeskotlin.core.chatextras4

import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.TurnOutcome

/**
 * A turn that ended before its work did, which Continue can pick up in the same chat (chatextras4). After Wing's
 * TurnFailure (tarkilhk/Wing lib/core/models/turn_failure.dart, `canContinue`; MIT): the reply hit the model's output
 * length limit (`truncated`), or the agent used up its steps without a summary (`max_iterations_no_summary`).
 */
enum class CutShort { Truncated, OutOfSteps }

object CutShorts {
    /**
     * Why [reply] was cut short, or null. By the gateway's `error_surface.code` when the turn carried one, else by
     * Hermes's own wording of the two cases (agent/turn_failure_copy.py), which a reply read back from the transcript
     * still has. A reply still being written, stopped by the user or refused never counts.
     */
    fun of(reply: ChatMessage.Assistant): CutShort? {
        if (reply.streaming || reply.outcome == TurnOutcome.Interrupted) return null
        when (reply.failureCode) {
            "truncated" -> return CutShort.Truncated
            "max_iterations_no_summary" -> return CutShort.OutOfSteps
        }
        val said = listOfNotNull(reply.error, reply.text).joinToString("\n")
        return when {
            OUT_OF_STEPS.containsMatchIn(said) -> CutShort.OutOfSteps
            reply.outcome == TurnOutcome.Error && TRUNCATED.containsMatchIn(said) -> CutShort.Truncated
            else -> null
        }
    }

    /** What Continue sends: the word Hermes's own copy asks for. */
    const val CONTINUE_PROMPT = "continue"

    private val OUT_OF_STEPS = Regex("""^I ran out of steps for this turn \(\d+ tool calls\) before finishing""", RegexOption.MULTILINE)
    private val TRUNCATED = Regex("""The model's reply was cut off before it finished|hit its output length limit""")
}
