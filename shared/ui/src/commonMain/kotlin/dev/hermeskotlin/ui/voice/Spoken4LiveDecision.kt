package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.voice.GoAheadCheck
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Holds one live hand-off. Only a fresh, settled user utterance after the spoken cue can answer it by voice. */
internal class Spoken4LiveDecision(
    private val state: MutableStateFlow<VoiceChatState>,
    private val enabled: () -> Boolean,
    private val locked: () -> Boolean,
) {
    private var waiting: Spoken4Decision? = null
    private var job: Job? = null
    private val cue = StringBuilder()
    private var cueHeard = false
    private var confirmedText: String? = null
    private var answeredTurn = -1
    private var heldText: String? = null
    private var heldTurn = -1
    var hasHeldRequest = false
        private set

    fun hold(scope: CoroutineScope, original: String, request: String, turn: Int, flagged: Boolean, speak: (String) -> Unit, send: () -> Unit): Boolean {
        if (waiting != null) return true
        if (!enabled() || (!flagged && GoAheadCheck.effect(request) == null)) return false
        val decision = Spoken4Decision(request)
        waiting = decision
        heldText = original.trim()
        heldTurn = turn
        hasHeldRequest = true
        cue.clear()
        cueHeard = false
        state.spoken4Show(decision)
        job = scope.launch {
            try {
                if (withTimeoutOrNull(SPOKEN4_CONFIRM_MS) {
                    speak(spoken4ConfirmPrompt())
                    decision.result.await()
                } == true && enabled() && !locked()) send()
            } finally {
                if (waiting === decision) {
                    waiting = null
                    state.spoken4Show(null)
                }
            }
        }
        return true
    }

    fun spokenByAssistant(text: String) {
        if (waiting == null || cueHeard) return
        cue.append(text)
        if (cue.length > 400) cue.deleteRange(0, cue.length - 400)
        val line = cue.toString().lowercase()
        cueHeard = CUES.any { (yes, no) -> line.contains(yes) && line.contains(no) }
    }

    fun wordsWereStarted() = waiting != null && cueHeard

    private companion object {
        val CUES = listOf("yes" to "no", "oui" to "non", "sí" to "no", "ja" to "nein", "sim" to "não", "igen" to "nem", "是" to "不")
    }

    /** A pending request consumes this utterance, even when it's not a clear answer. */
    fun heard(text: String, fresh: Boolean, turn: Int): Boolean {
        val decision = waiting ?: return false
        confirmedText = text.trim()
        answeredTurn = turn
        if (fresh && !locked()) spoken4VoiceDecision(text)?.let(decision::answer)
        return true
    }

    fun alreadyHandled(text: String, turn: Int): Boolean =
        (heldTurn == turn && heldText == text.trim()) || (answeredTurn == turn && confirmedText == text.trim())

    fun cancel() {
        waiting?.answer(false)
        waiting = null
        job?.cancel()
        job = null
        confirmedText = null
        state.spoken4Show(null)
    }
}
