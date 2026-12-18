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
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import dev.hermeskotlin.core.slash.SlashCatalog
import dev.hermeskotlin.core.slash.SlashCommand
import dev.hermeskotlin.core.slash.SlashRoute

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
    /** The open chat's command catalogue (`commands.catalog`), fetched once per chat by the view model. */
    private val catalog: suspend () -> SlashCatalog? = { null },
) {
    private val _commands = MutableStateFlow<SlashCatalog?>(null)

    /** The chat's commands once read: replies link them, the composer marks them. */
    val commands: StateFlow<SlashCatalog?> = _commands.asStateFlow()

    /** The catalogue's command and skill names, lower-case without the slash. */
    val commandNames: Set<String> get() = _commands.value?.let(::commandNamesOf).orEmpty()

    private val _commandAsk = MutableStateFlow<CommandAsk?>(null)

    /** A question a tapped command raised (replace the draft, can't run here, restart the gateway). */
    val commandAsk: StateFlow<CommandAsk?> = _commandAsk.asStateFlow()

    private val _restart = MutableStateFlow<RestartWatch?>(null)

    /** After `/restart`: the gateway going down and coming back. */
    val restart: StateFlow<RestartWatch?> = _restart.asStateFlow()

    /** Reads the catalogue for the open chat (once connected); a failure leaves commands unlinked. */
    fun loadCommands() {
        scope.launch {
            val read = try {
                catalog()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (read != null) _commands.value = read
        }
    }

    /**
     * Whether a typed `/name` runs as a command: always while the catalogue isn't read (as before), else when this
     * app or the gateway knows it. An unknown word goes to Hermes as plain text.
     */
    fun runsAsCommand(name: String): Boolean {
        val read = _commands.value ?: return true
        if (read.suggestions.isEmpty()) return true
        return isKnownCommand(name, read)
    }

    /** A command tapped in a reply: into an empty draft, or a question first. Never sent by the tap. */
    fun tapCommand(line: String) {
        val command = SlashCommand.parse(line) ?: return
        val route = SlashRoute.of(command.name, _commands.value)
        _commandAsk.value = when {
            route is SlashRoute.Unavailable -> CommandAsk.Unavailable(line, route.message)
            _commands.value?.canonical(command.name) == "restart" || command.name == "restart" -> CommandAsk.Restart
            composer.text.isBlank() -> {
                composer.setTextAndPlaceCursorAtEnd(line)
                null
            }
            else -> CommandAsk.ReplaceDraft(line)
        }
    }

    /** Answers [commandAsk]: [yes] replaces the draft, or restarts the gateway. */
    fun answerCommand(yes: Boolean) {
        val ask = _commandAsk.value ?: return
        _commandAsk.value = null
        if (!yes) return
        when (ask) {
            is CommandAsk.ReplaceDraft -> composer.setTextAndPlaceCursorAtEnd(ask.line)
            CommandAsk.Restart -> {
                // Run as a typed `/restart` would, keeping what the user was writing.
                val draft = composer.text.toString()
                composer.setTextAndPlaceCursorAtEnd("/restart")
                send()
                if (draft.isNotEmpty()) composer.setTextAndPlaceCursorAtEnd(draft)
                _restart.value = RestartWatch(sawDown = false, back = false)
            }
            is CommandAsk.Unavailable -> Unit
        }
    }

    /** Follows the connection after `/restart`: down, then back. */
    fun onConnection(connected: Boolean) {
        val watch = _restart.value ?: return
        _restart.value = when {
            !connected && !watch.sawDown -> watch.copy(sawDown = true)
            connected && watch.sawDown && !watch.back -> watch.copy(back = true)
            else -> return
        }
    }

    fun dismissRestart() {
        _restart.value = null
    }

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

/** What a tapped command asks before it goes into the composer. */
sealed interface CommandAsk {
    data class ReplaceDraft(val line: String) : CommandAsk
    data class Unavailable(val line: String, val message: String) : CommandAsk
    data object Restart : CommandAsk
}

/** `/restart` sent: [sawDown] once the connection dropped, [back] once it returned. */
data class RestartWatch(val sawDown: Boolean, val back: Boolean)

/** The catalogue's command and skill names, lower-case, without the slash. */
fun commandNamesOf(catalog: SlashCatalog): Set<String> = buildSet {
    for (s in catalog.suggestions) {
        val name = s.text.trim().removePrefix("/").takeWhile { !it.isWhitespace() }.lowercase()
        if (name.isNotEmpty() && '/' !in name) add(name)
    }
    for (key in catalog.canon.keys + catalog.surfaces.keys) {
        val name = key.removePrefix("/").lowercase()
        if (name.isNotEmpty() && '/' !in name && ' ' !in name) add(name)
    }
}

/** This app answers [name] itself, or the gateway's catalogue has it. */
fun isKnownCommand(name: String, catalog: SlashCatalog?): Boolean {
    val lower = name.lowercase()
    if (SlashRoute.of(lower, null) != SlashRoute.Gateway) return true
    return catalog != null && lower in commandNamesOf(catalog)
}
