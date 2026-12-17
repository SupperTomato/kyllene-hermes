package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatSession
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.TurnOutcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/*
 * Read background results aloud (Settings › Voice, off by default). After a spoken request in a chat (a voice chat in
 * it, or dictated words sent there), later turns in that chat that nobody on this phone asked for (a background process
 * or a delegation finishing, a scheduled job's note) are read aloud once, as Read aloud reads a reply, until text is
 * typed and sent, or a request is spoken in another chat. The answer to the spoken request itself is left to the voice
 * that asked (the call, the assistant panel). Only the chat the app has open is followed (the one a running turn keeps
 * the app up for); another chat opened ends it.
 */

/** The last input that counts: a spoken request armed [chat]; typed text sent anywhere disarms. */
object LaterRepliesInput {
    private val _armed = MutableStateFlow<ChatSession?>(null)

    /** The chat a spoken request went to last, while no text has been sent since. */
    val armed: StateFlow<ChatSession?> = _armed.asStateFlow()

    /** A request was spoken in [chat]: its later turns are read aloud (with the setting on). */
    fun spoken(chat: ChatSession) {
        _armed.value = chat
    }

    /** Text was typed and sent: nothing more is read until the next spoken request. */
    fun typed() {
        _armed.value = null
    }

    /** Sent from the composer: [spoken] when it is what dictation put there, unedited. */
    fun sent(chat: ChatSession, spoken: Boolean) = if (spoken) spoken(chat) else typed()
}

/**
 * Tells which finished replies in one chat came from turns nobody here asked for. Fed every state of the chat from
 * the moment it is armed; [seen] what was there then, so nothing from before is read.
 */
internal class LaterTurns(start: ChatState) {
    private val known = start.assistantKeys().toMutableSet()
    private var idleUsers = start.userCount()
    private var wasRunning = start.running
    private var askedHere = false

    /** The replies [state] newly finished in a turn no prompt started, oldest first. */
    fun next(state: ChatState): List<ChatMessage.Assistant> {
        val users = state.userCount()
        // A turn that began with a prompt (from here or another device) is that prompt's: its answer is the asker's.
        if (state.running && !wasRunning) askedHere = users > idleUsers
        if (users > idleUsers) askedHere = true
        wasRunning = state.running
        if (state.running) return emptyList()
        val fresh = state.messages.filterIsInstance<ChatMessage.Assistant>().filter { !it.streaming && it.key !in known }
        known += fresh.map { it.key }
        val later = if (askedHere) emptyList() else fresh.filter { it.text.isNotBlank() && it.outcome != TurnOutcome.Error && it.outcome != TurnOutcome.Interrupted }
        idleUsers = users
        askedHere = false
        return later
    }

    private fun ChatState.userCount() = messages.count { it is ChatMessage.User }

    private fun ChatState.assistantKeys() = messages.filterIsInstance<ChatMessage.Assistant>().map { it.key }
}

/**
 * Follows the app's open chat ([host]) while it is the one a spoken request armed and [enabled] is on, and reads its
 * later turns aloud with [voice] (its own controller: no screen needed), one after another, once no voice chat or other
 * reading holds the speaker.
 */
class LaterRepliesAloud(
    private val host: ChatHost,
    private val voice: VoiceController,
    private val enabled: StateFlow<Boolean>,
    private val scope: CoroutineScope,
    private val input: StateFlow<ChatSession?> = LaterRepliesInput.armed,
) {
    fun start() {
        scope.launch {
            combine(host.session, input, enabled) { open, armed, on -> open.takeIf { on && it != null && it === armed } }
                .distinctUntilChanged()
                .collectLatest { chat ->
                    if (chat == null) {
                        voice.stopReading()
                        return@collectLatest
                    }
                    follow(chat)
                }
        }
    }

    private suspend fun follow(chat: ChatSession) {
        val turns = LaterTurns(chat.state.value)
        chat.state.collect { state ->
            for (reply in turns.next(state)) {
                // Not over a voice chat; a reading under way finishes first (each reply is read whole, in order).
                withTimeoutOrNull(BUSY_WAIT_MS) {
                    combine(voice.reading, VoiceChatsOn.flow) { reading, call -> reading.key == null && !call }.first { it }
                } ?: continue
                voice.readAloud(reply.key, reply.text, chat.gateway, chat.profile)
                // Begun (or turned down: nothing to say, the microphone taken meanwhile) before the next one waits its turn.
                withTimeoutOrNull(START_WAIT_MS) { voice.reading.first { it.key == reply.key || it.error != null } }
            }
        }
    }

    private companion object {
        /** How long a due reply waits for the speaker before it's let go unread. */
        const val BUSY_WAIT_MS = 5 * 60_000L

        /** How long a reading may take to begin. */
        const val START_WAIT_MS = 10_000L
    }
}

/** Whether a voice chat is on anywhere in the app, as a flow ([VoiceChats.on], polled: it has no flow of its own). */
internal object VoiceChatsOn {
    val flow = kotlinx.coroutines.flow.flow {
        while (true) {
            emit(VoiceChats.on)
            kotlinx.coroutines.delay(POLL_MS)
        }
    }.distinctUntilChanged()

    private const val POLL_MS = 1_000L
}
