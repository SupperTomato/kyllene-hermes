package dev.hermeskotlin.android.car4

import dev.hermeskotlin.wearlink.HistoryRequest
import dev.hermeskotlin.wearlink.ReplyPhase
import dev.hermeskotlin.wearlink.ReplyUpdate
import dev.hermeskotlin.wearlink.WatchAsk
import dev.hermeskotlin.wearlink.WatchScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import java.util.UUID

/*
 * Android Auto (car4): what Luna's car screens show and do, apart from the Car App Library so it can be tested with
 * fakes. Asking goes through a relay of its own (the watch's WatchRelay, a second one, whose messages land in Car4Outbox):
 * the chat list, a chat's latest messages, a typed, dictated or recorded request and its reply, all over the app's own
 * gateway connection and sign-in. Replies are read aloud on the phone, whose sound Android Auto plays in the car, and kept
 * short (Car4Text.spoken). Scheduled jobs are only listed, unless the user taps Run now.
 *
 * Source: SnotacusNexus/hermes-android-conduit e19f985da (MIT): the Talk / Chats / Jobs car home and a chat as a
 * ConversationItem; reimplemented on Luna's relay, sign-in and voice.
 */

/** One chat in the car's list: a saved chat ([id]) or a bot's one conversation ([botProfile]). */
data class Car4Chat(val id: String?, val title: String, val botProfile: String? = null, val activityAt: Double? = null) {
    val key: String get() = botProfile?.let { "bot:$it" } ?: "chat:$id"
}

/** The car's chat list as read now: [loading] until the first answer, [error] when it couldn't be read. */
data class Car4Chats(
    val loading: Boolean = false,
    val chats: List<Car4Chat> = emptyList(),
    val error: String? = null,
    val scope: WatchScope? = null,
)

/** One message of a chat as the car shows it. */
data class Car4Line(val id: String, val fromUser: Boolean, val text: String)

/** A chat opened in the car: its latest messages, oldest first. */
data class Car4Thread(
    val chat: Car4Chat,
    val loading: Boolean = true,
    val lines: List<Car4Line> = emptyList(),
    val error: String? = null,
)

/** A request made in the car, as it goes: what was heard, the reply so far, and how it ended. */
data class Car4Turn(
    val askId: String,
    val phase: ReplyPhase,
    val heard: String? = null,
    val text: String = "",
    val activity: String? = null,
    val error: String? = null,
    val chatId: String? = null,
    val title: String? = null,
) {
    val finished: Boolean get() = phase == ReplyPhase.Done || phase == ReplyPhase.Failed
}

/** A scheduled job, read only. */
data class Car4Job(
    val id: String,
    val name: String,
    val schedule: String,
    val paused: Boolean,
    val enabled: Boolean,
    val nextRunAt: Double? = null,
    val lastRunAt: Double? = null,
    val lastStatus: String? = null,
    val lastError: String? = null,
    val profile: String? = null,
)

data class Car4Jobs(val loading: Boolean = false, val jobs: List<Car4Job> = emptyList(), val error: String? = null)

/** The relay the car asks through (WatchRelay for the car's node, Car4Module.kt); tests give a fake. */
interface Car4Relay {
    fun chats(requestId: String)
    fun history(request: HistoryRequest)
    fun ask(ask: WatchAsk, recording: ByteArray?)
    fun stop(askId: String)
    val busy: StateFlow<Boolean>
}

/** Reads a reply aloud on the phone (the car's speakers while Android Auto is on). */
interface Car4Speaker {
    fun speak(scope: WatchScope?, text: String)
    fun stop()
    val speaking: StateFlow<Boolean>
}

/** The gateway's scheduled jobs. */
interface Car4JobSource {
    /** The jobs, or the reason they couldn't be read. */
    suspend fun jobs(): Result<List<Car4Job>>

    /** Runs [job] now; true when the gateway took it. */
    suspend fun run(job: Car4Job): Boolean
}

class Car4Hermes(
    private val relay: Car4Relay,
    private val outbox: Car4Outbox,
    private val speaker: Car4Speaker,
    private val jobSource: Car4JobSource,
    private val scope: CoroutineScope,
    /** "The full reply is in the chat on your phone.", in the app's language. */
    private val moreInChat: () -> String,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    private val _chats = MutableStateFlow(Car4Chats())
    val chats: StateFlow<Car4Chats> = _chats.asStateFlow()

    private val _thread = MutableStateFlow<Car4Thread?>(null)
    val thread: StateFlow<Car4Thread?> = _thread.asStateFlow()

    private val _turn = MutableStateFlow<Car4Turn?>(null)
    val turn: StateFlow<Car4Turn?> = _turn.asStateFlow()

    private val _jobs = MutableStateFlow(Car4Jobs())
    val jobs: StateFlow<Car4Jobs> = _jobs.asStateFlow()

    /** A request or its reply's voice is under way. */
    val busy: kotlinx.coroutines.flow.Flow<Boolean> = combine(relay.busy, speaker.speaking) { asking, speaking -> asking || speaking }

    @Volatile private var chatsRequest: String? = null
    @Volatile private var historyRequest: String? = null
    @Volatile private var askId: String? = null
    @Volatile private var spokenFor: String? = null

    /** The gateway and profile the last list or reply was of: a chat's messages are read in it. */
    @Volatile private var lastScope: WatchScope? = null

    /** The chat the car talks in: the last request's, until New chat. Null: the next request starts one. */
    @Volatile var currentChat: Car4Chat? = null
        private set

    fun start() {
        scope.launch {
            outbox.chats.filterNotNull().collect { list ->
                if (list.requestId != chatsRequest) return@collect
                list.scope?.let { lastScope = it }
                val chats = list.chats.map { Car4Chat(it.id, it.title, activityAt = it.activityAt) } +
                    list.bots.map { Car4Chat(null, it.title, botProfile = it.profile, activityAt = it.activityAt) }
                _chats.value = Car4Chats(
                    loading = false,
                    chats = chats.sortedByDescending { it.activityAt ?: 0.0 },
                    error = list.error.takeIf { chats.isEmpty() },
                    scope = list.scope,
                )
            }
        }
        scope.launch {
            outbox.history.filterNotNull().collect { page ->
                if (page.request.requestId != historyRequest) return@collect
                val open = _thread.value ?: return@collect
                val lines = page.messages
                    .filter { it.role == "user" || it.role == "assistant" }
                    .mapNotNull { message -> Car4Text.shown(message.text)?.let { Car4Line(message.id, message.role == "user", it) } }
                    .takeLast(MAX_LINES)
                _thread.value = open.copy(loading = false, lines = lines, error = page.error.takeIf { lines.isEmpty() })
            }
        }
        scope.launch {
            outbox.reply.filterNotNull().collect(::onReply)
        }
        scope.launch {
            busy.collect { Car4Presence.asking(it) }
        }
    }

    fun refreshChats() {
        val id = newId()
        chatsRequest = id
        _chats.value = _chats.value.copy(loading = true)
        relay.chats(id)
    }

    /** Opens [chat]: its latest messages are read, and what's asked in it from the car goes there. */
    fun open(chat: Car4Chat) {
        currentChat = chat
        _thread.value = Car4Thread(chat, loading = true)
        readThread(chat)
    }

    /** The open chat's messages again (after a reply). */
    fun refreshThread() {
        _thread.value?.chat?.let(::readThread)
    }

    private fun readThread(chat: Car4Chat) {
        val owner = scopeFor(chat) ?: run {
            _thread.value = Car4Thread(chat, loading = false, error = SIGNED_OUT)
            return
        }
        val id = newId()
        historyRequest = id
        relay.history(HistoryRequest(id, owner, owner, chatId = chat.id, botProfile = chat.botProfile))
    }

    /** The next request starts a new chat. */
    fun newChat() {
        currentChat = null
    }

    /** Sends [text] (dictated in the car) to [chat], or to the car's chat; its reply is read aloud. */
    fun ask(text: String, chat: Car4Chat? = currentChat) {
        val words = text.trim()
        if (words.isEmpty()) return
        send(WatchAsk(newId(), text = words, chatId = chat?.id, speak = false, botProfile = chat?.botProfile, scope = chat?.let(::scopeFor)), null, words)
    }

    /** Sends a request recorded in the car ([wav]: 16-bit PCM WAV) to [chat], or the car's chat; written down by the gateway. */
    fun askSpoken(wav: ByteArray, chat: Car4Chat? = currentChat) {
        send(WatchAsk(newId(), chatId = chat?.id, speak = false, audioType = "audio/wav", botProfile = chat?.botProfile, scope = chat?.let(::scopeFor)), wav, null)
    }

    private fun send(ask: WatchAsk, recording: ByteArray?, heard: String?) {
        speaker.stop()
        askId = ask.id
        _turn.value = Car4Turn(ask.id, if (recording != null) ReplyPhase.Transcribing else ReplyPhase.Sending, heard = heard, chatId = ask.chatId)
        relay.ask(ask, recording)
    }

    /** Stops the request under way and its voice. */
    fun stop() {
        speaker.stop()
        askId?.let(relay::stop)
    }

    /** Reads [text] (a reply shown in the car) aloud, shortened. */
    fun readAloud(text: String) {
        val spoken = Car4Text.spoken(text, moreInChat())
        if (spoken.isNotBlank()) speaker.speak(lastScope, spoken)
    }

    private fun onReply(update: ReplyUpdate) {
        if (update.askId != askId) return
        update.scope?.let { lastScope = it }
        val turn = Car4Turn(
            askId = update.askId,
            phase = update.phase,
            heard = update.heard ?: _turn.value?.takeIf { it.askId == update.askId }?.heard,
            text = update.text,
            activity = update.activity,
            error = update.error,
            chatId = update.chatId,
            title = update.title,
        )
        _turn.value = turn
        // The car goes on in the chat its request went to (a new one made for it, the first time).
        val chatId = update.chatId
        val current = currentChat
        if (chatId != null && current?.botProfile == null && current?.id != chatId) {
            currentChat = Car4Chat(chatId, update.title?.takeIf { it.isNotBlank() } ?: current?.title.orEmpty())
        }
        if (update.phase == ReplyPhase.Done && spokenFor != update.askId) {
            spokenFor = update.askId
            if (update.text.isNotBlank()) readAloud(update.text)
            // The open chat shows the new exchange.
            val open = _thread.value?.chat
            if (open != null && (open.id == chatId || open.botProfile != null && open.botProfile == current?.botProfile)) refreshThread()
        }
    }

    fun refreshJobs() {
        _jobs.value = _jobs.value.copy(loading = true)
        scope.launch {
            val result = runCatching { jobSource.jobs() }.getOrElse { Result.failure(it) }
            _jobs.value = result.fold(
                onSuccess = { Car4Jobs(loading = false, jobs = it) },
                onFailure = { Car4Jobs(loading = false, jobs = _jobs.value.jobs, error = it.message ?: JOBS_FAILED) },
            )
        }
    }

    /** Runs [job] now, as its Run now in the app does; true when the gateway took it. */
    suspend fun runJob(job: Car4Job): Boolean = runCatching { jobSource.run(job) }.getOrDefault(false)

    private fun scopeFor(chat: Car4Chat): WatchScope? {
        val base = lastScope ?: _chats.value.scope ?: return null
        // A bot's conversation is read and asked in the bot's own profile (as the watch does).
        return if (chat.botProfile != null) WatchScope(base.gateway, chat.botProfile) else base
    }

    companion object {
        /** The most messages a car shows of a chat (Android Auto's own advice: up to 5). */
        const val MAX_LINES = 5
        const val SIGNED_OUT = "Sign in to Luna on your phone first."
        const val JOBS_FAILED = "Couldn't read your scheduled jobs."
    }
}
