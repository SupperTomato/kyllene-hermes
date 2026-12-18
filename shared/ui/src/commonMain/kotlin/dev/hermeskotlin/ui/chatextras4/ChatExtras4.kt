package dev.hermeskotlin.ui.chatextras4

import androidx.compose.foundation.text.input.TextFieldState
import dev.hermeskotlin.core.chat.ChatSession
import dev.hermeskotlin.core.chat.SessionRefusal
import dev.hermeskotlin.core.chat.TakeoverOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The chat's round-4 extras that need the open chat (chatextras4): pulling a chat to this device. One object per
 * ChatViewModel ([dev.hermeskotlin.ui.chat.ChatActions.chatextras4]); the screen draws from its state.
 */
class ChatExtras4(
    private val scope: CoroutineScope,
    private val chat: () -> ChatSession?,
    private val composer: TextFieldState,
    /** Sends the composer as Send does. */
    private val send: () -> Unit,
) {
    private val _pull = MutableStateFlow<PullState>(PullState.Idle)

    /** Where pulling the open chat to this device stands, while it's refused as open on another device. */
    val pull: StateFlow<PullState> = _pull.asStateFlow()

    private var pullJob: Job? = null

    /**
     * Asks the gateway whether the open chat can be pulled here (a dry run; nothing moves). Called when a send was
     * refused as open on another device; a chat no longer refused goes back to idle.
     */
    fun checkPull(refused: SessionRefusal?) {
        if (refused != SessionRefusal.OpenElsewhere) {
            if (_pull.value !is PullState.Pulling) _pull.value = PullState.Idle
            return
        }
        if (_pull.value !is PullState.Idle) return
        val session = chat() ?: return
        _pull.value = PullState.Checking
        pullJob?.cancel()
        pullJob = scope.launch {
            _pull.value = when (val outcome = ask(session, dryRun = true)) {
                is TakeoverOutcome.Available -> if (outcome.busy) PullState.Busy(outcome.from) else PullState.Offer(outcome.from)
                is TakeoverOutcome.Pulled -> PullState.Idle
                null -> PullState.Idle
                else -> outcome.asState()
            }
        }
    }

    /** Pulls the chat here (asked first, by the screen), then sends what the composer holds, as the refused send. */
    fun pullHere() {
        val session = chat() ?: return
        if (_pull.value is PullState.Pulling) return
        _pull.value = PullState.Pulling
        pullJob?.cancel()
        pullJob = scope.launch {
            when (val outcome = ask(session, dryRun = false)) {
                is TakeoverOutcome.Pulled -> {
                    _pull.value = PullState.Pulled(outcome.from)
                    if (composer.text.isNotBlank()) send()
                }
                null -> _pull.value = PullState.Failed(null)
                else -> _pull.value = outcome.asState()
            }
        }
    }

    /** Closes the pull's note. */
    fun dismissPull() {
        pullJob?.cancel()
        _pull.value = PullState.Idle
    }

    private suspend fun ask(session: ChatSession, dryRun: Boolean): TakeoverOutcome? = try {
        session.takeOver(dryRun)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        TakeoverOutcome.Failed(e.message ?: "")
    }
}

/** What the pull offer shows. */
sealed interface PullState {
    data object Idle : PullState
    data object Checking : PullState

    /** It can be pulled from [from] (a gateway surface such as "desktop"). */
    data class Offer(val from: String?) : PullState

    /** [from] is running a turn: stop it there first. */
    data class Busy(val from: String?) : PullState
    data object Pulling : PullState
    data class Pulled(val from: String?) : PullState

    /** The other client started a turn meanwhile. */
    data object Raced : PullState
    data object AtCapacity : PullState

    /** Held by another Hermes process that can't hand it over (a terminal). */
    data class Elsewhere(val from: String?) : PullState

    /** The gateway lacks `session.takeover`. */
    data object Unsupported : PullState
    data class Failed(val message: String?) : PullState
}

internal fun TakeoverOutcome.asState(): PullState = when (this) {
    is TakeoverOutcome.Available -> if (busy) PullState.Busy(from) else PullState.Offer(from)
    is TakeoverOutcome.Pulled -> PullState.Pulled(from)
    is TakeoverOutcome.Busy -> PullState.Busy(from)
    TakeoverOutcome.Raced -> PullState.Raced
    TakeoverOutcome.AtCapacity -> PullState.AtCapacity
    is TakeoverOutcome.Elsewhere -> PullState.Elsewhere(from)
    TakeoverOutcome.Unsupported -> PullState.Unsupported
    is TakeoverOutcome.Failed -> PullState.Failed(message.takeIf { it.isNotBlank() })
}

