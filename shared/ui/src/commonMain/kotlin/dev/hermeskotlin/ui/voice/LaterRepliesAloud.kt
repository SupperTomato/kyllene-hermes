package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatSession
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.TranscriptEvent
import dev.hermeskotlin.core.chat.TurnOutcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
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
 * Read background results aloud (Settings › Voice, off by default; upstream PR #643). After a spoken request in a chat
 * (a voice chat in it, or dictated words sent there), what comes later in that chat is read aloud once, as Read aloud
 * reads a reply, until text is typed and sent anywhere in the app, or a request is spoken in another chat:
 * - a turn nobody on this phone asked for (a background process or a delegation finishing);
 * - a scheduled job's result the gateway writes into the chat as a note;
 * - the reply to a request said in a voice chat that had ended before the reply came, so no voice is left to read it.
 * A reply a voice chat reads is left to it, and the reply to dictated words to Read replies to dictated messages.
 * Prompts another device sends into the chat are that device's. Only the chat the app has open is followed (the one a
 * running turn keeps the app up for); another chat opened ends it. Each reading goes to the device the request was
 * spoken to ([SpokenReplyDevices]); on the phone, one already sounding when text is sent keeps playing, with its own
 * controls, and only what still waits is dropped.
 */

/** The last input that counts: a spoken request armed [chat]; typed text sent anywhere disarms. */
object LaterRepliesInput {
    private val _armed = MutableStateFlow<ChatSession?>(null)

    /** The chat a spoken request went to last, while no text has been sent since. */
    val armed: StateFlow<ChatSession?> = _armed.asStateFlow()

    private val _typed = MutableStateFlow(0L)

    /** How many times text was sent since the app started, so a disarm by typing can be told from the others. */
    internal val typedCount: StateFlow<Long> = _typed.asStateFlow()

    /** A request was spoken in [chat] on [device]: its later turns are read aloud (with the setting on), there. */
    fun spoken(chat: ChatSession, device: SpokenDevice = SpokenDevice.Phone) {
        SpokenReplyDevices.spokenOn(device)
        _armed.value = chat
    }

    /** Text was typed and sent: nothing more is read until the next spoken request. */
    fun typed() {
        _typed.value++
        _armed.value = null
    }

    /** Sent from the composer: [spoken] when it is what dictation put there, unedited. */
    fun sent(chat: ChatSession, spoken: Boolean) = if (spoken) spoken(chat) else typed()
}

/** One thing to read: the reply or note [key], its words [text]; [reply] when it's an assistant's reply. */
internal data class LaterReading(val key: String, val text: String, val reply: ChatMessage.Assistant? = null)

/**
 * Tells which finished replies and notes in one chat are to be read. Fed every state of the chat from the moment it is
 * armed; nothing that was there then is read.
 */
internal class LaterTurns(start: ChatState) {
    private val known = start.readableKeys().toMutableSet()
    private var idleUsers = start.userCount()
    private var wasRunning = start.running
    private var askedHere = false
    /** The turn under way was asked for in a voice chat, which reads its reply unless it ends first. */
    private var askedByVoice = false

    /** The replies [state] newly finished in a turn no prompt started, oldest first. */
    fun next(state: ChatState): List<ChatMessage.Assistant> = nextReadings(state).mapNotNull { it.reply }

    /**
     * What [state] newly finished that is to be read, oldest first: replies and scheduled jobs' notes. [voiceOn]: a voice
     * chat is on now; the reply to a request asked in one is read only when that chat ended before it came.
     */
    fun nextReadings(state: ChatState, voiceOn: Boolean = false): List<LaterReading> {
        val users = state.userCount()
        // A turn that began with a prompt (from here or another device) is that prompt's: its answer is the asker's.
        if (state.running && !wasRunning) {
            askedHere = users > idleUsers
            askedByVoice = askedHere && voiceOn
        }
        if (users > idleUsers && !askedHere) {
            askedHere = true
            askedByVoice = voiceOn
        }
        wasRunning = state.running
        if (state.running) return emptyList()
        val fresh = state.messages.filter { it.key !in known && it.readable() }
        known += fresh.map { it.key }
        // The voice that asked has gone: nothing else will read its reply.
        val unvoiced = askedHere && askedByVoice && !voiceOn
        val later = if (askedHere && !unvoiced) emptyList() else fresh.mapNotNull { it.reading() }
        idleUsers = users
        askedHere = false
        askedByVoice = false
        return later
    }

    private fun ChatState.userCount() = messages.count { it is ChatMessage.User }

    private fun ChatState.readableKeys() = messages.filter { it.readable() }.map { it.key }

    private fun ChatMessage.readable(): Boolean = when (this) {
        is ChatMessage.Assistant -> !streaming
        is ChatMessage.Event -> (event as? TranscriptEvent.Routine)?.result == true
        else -> false
    }

    private fun ChatMessage.reading(): LaterReading? = when (this) {
        is ChatMessage.Assistant ->
            LaterReading(key, text, this).takeIf { text.isNotBlank() && outcome != TurnOutcome.Error && outcome != TurnOutcome.Interrupted }
        // A scheduled job's result written in as a note; one that failed is the chat's to show, not to read out.
        is ChatMessage.Event -> (event as? TranscriptEvent.Routine)?.takeIf { it.result && !it.failed && it.body.isNotBlank() }
            ?.let { LaterReading(key, it.body) }
        else -> null
    }
}

/**
 * Follows the app's open chat ([host]) while it is the one a spoken request armed and [enabled] is on, and reads what
 * comes later aloud with [voice] (its own controller: no screen needed), one after another, once no voice chat or other
 * reading holds the speaker.
 */
class LaterRepliesAloud(
    private val host: ChatHost,
    private val voice: VoiceController,
    private val enabled: StateFlow<Boolean>,
    private val scope: CoroutineScope,
    private val input: StateFlow<ChatSession?> = LaterRepliesInput.armed,
    /** A voice chat is on anywhere in the app. */
    private val voiceOn: Flow<Boolean> = VoiceChatsOn.flow,
    /** The chat followed; the app's open one by default, the watch's for a request spoken there (talkwatch4). */
    private val open: Flow<ChatSession?>? = null,
) {
    fun start() {
        // Text sent from anywhere (the assistant panel, a notification's reply, a room) disarms, as the composer's does.
        val typed = TypedInputs.listen { LaterRepliesInput.typed() }
        scope.coroutineContext[Job]?.invokeOnCompletion { typed() }
        scope.launch {
            var typedBefore = LaterRepliesInput.typedCount.value
            combine(open ?: host.session, input, enabled) { open, armed, on -> open.takeIf { on && it != null && it === armed } }
                .distinctUntilChanged()
                .collectLatest { chat ->
                    if (chat == null) {
                        // Typed text drops what still waits, and a reading already sounding plays on; the setting turned
                        // off, or the chat closed, stops that too.
                        val byTyping = LaterRepliesInput.typedCount.value != typedBefore
                        typedBefore = LaterRepliesInput.typedCount.value
                        if (!byTyping) voice.stopReading(user = false)
                        return@collectLatest
                    }
                    typedBefore = LaterRepliesInput.typedCount.value
                    follow(chat)
                }
        }
    }

    private suspend fun follow(chat: ChatSession) {
        val turns = LaterTurns(chat.state.value)
        combine(chat.state, voiceOn) { state, call -> state to call }.collect { (state, call) ->
            for (reading in turns.nextReadings(state, call)) {
                // Not over a voice chat; a reading under way finishes first (each is read whole, in order).
                withTimeoutOrNull(BUSY_WAIT_MS) {
                    combine(voice.reading, voiceOn) { now, on -> now.key == null && !on }.first { it }
                } ?: continue
                SpokenReplyDevices.read(chat, reading.key, reading.text) {
                    voice.readLaterReply(reading.key, reading.text, chat.gateway, chat.profile)
                    // Begun (or turned down: nothing to say, the microphone taken meanwhile) before the next one waits.
                    withTimeoutOrNull(START_WAIT_MS) { voice.reading.first { it.key == reading.key || it.error != null } }
                }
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
