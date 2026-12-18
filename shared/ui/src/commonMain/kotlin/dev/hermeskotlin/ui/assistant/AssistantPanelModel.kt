package dev.hermeskotlin.ui.assistant

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.bots.BotsApi
import dev.hermeskotlin.core.bots.showsPicture
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatSession
import dev.hermeskotlin.core.chat.InputRequest
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.profiles.ProfileStore
import dev.hermeskotlin.core.profiles.ProfilesApi
import dev.hermeskotlin.core.sessions.SessionsApi
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.DictationEngine
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.settings.startInstruction
import dev.hermeskotlin.core.voice.AudioApi
import dev.hermeskotlin.core.voice.DeviceDictation
import dev.hermeskotlin.core.voice.ReadAloudKeepAlive
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.dictationLanguageFor
import dev.hermeskotlin.core.voice.VoiceRecorder
import dev.hermeskotlin.ui.bots.BotFaces
import dev.hermeskotlin.ui.chat.ReplySpeaker
import dev.hermeskotlin.ui.chat.withoutEmptyListItem
import dev.hermeskotlin.ui.chat.replySpeaker
import dev.hermeskotlin.ui.voice.VoiceController
import dev.hermeskotlin.ui.voice.replyText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.serialization.json.JsonObject

/** Where the panel stands before there is anything to ask: still reading the saved gateway, or nobody signed in. */
enum class AssistantPhase { Loading, SignedOut, Ready }

/**
 * The screen as the panel holds it while the platform hands it over in parts: the text first, the
 * screenshot a moment later. [pending] counts the parts still on their way; [callUp] is which call-up
 * they belong to, so a part read for an earlier one and arriving late is turned away.
 */
data class ScreenCapture(
    val app: String? = null,
    val items: List<ScreenItem> = emptyList(),
    val screenshot: ByteArray? = null,
    val pending: Int = 0,
    val callUp: Int = 0,
    /** The display's size in pixels, which [items] and circled regions are measured in; 0 when unknown. */
    val displayWidth: Int = 0,
    val displayHeight: Int = 0,
    /**
     * The platform said the screen was coming and none of it came. That is what Android does when
     * the screen switches ("Use text from screen", "Use screenshot") are off in the digital assistant settings.
     */
    val missed: Boolean = false,
) {
    val context: ScreenContext get() = ScreenContext(app, items.map { it.text }, screenshot)

    fun withText(callUp: Int, app: String?, items: List<ScreenItem>): ScreenCapture =
        if (callUp != this.callUp) this else copy(app = app ?: this.app, items = items, pending = (pending - 1).coerceAtLeast(0), missed = false)

    fun withScreenshot(callUp: Int, jpeg: ByteArray?, displayWidth: Int, displayHeight: Int): ScreenCapture =
        if (callUp != this.callUp) {
            this
        } else {
            copy(screenshot = jpeg, displayWidth = displayWidth, displayHeight = displayHeight, pending = (pending - 1).coerceAtLeast(0), missed = false)
        }

    /** Stops waiting for parts of [callUp] that never came; a part that still turns up later is taken. */
    fun givenUp(callUp: Int): ScreenCapture =
        if (callUp != this.callUp || pending == 0) this else copy(pending = 0, missed = context.isEmpty)
}

/**
 * Cuts [region] (display pixels) out of the screenshot the platform handed over, at full resolution,
 * as a JPEG; null when there's no screenshot to cut from.
 */
fun interface ScreenCropper {
    suspend fun crop(region: ScreenRegion): ByteArray?
}

/**
 * The assistant panel shown over another app: a new chat with the gateway Luna is signed in to, whose
 * first prompt carries what was on the screen. The chat is its own, not the app's open one, so calling
 * the assistant up never takes the user away from a chat running in Luna; "Open in Luna" hands it over.
 *
 * Lives as long as one panel; [close] when the platform tears it down.
 */
class AssistantPanelModel(
    private val gateways: GatewayRepository,
    private val auth: AuthApi,
    private val profiles: ProfileStore,
    private val connection: GatewayConnection,
    private val sessions: SessionsApi,
    audio: AudioApi,
    recorder: VoiceRecorder,
    player: SpeechPlayer,
    appScope: CoroutineScope,
    /** Where the dictation engine is picked; without it the gateway transcribes. */
    private val settings: SettingsStore? = null,
    deviceDictation: DeviceDictation? = null,
    /** The gateway's bots, to name the one answering above its replies; without them the panel says "Hermes". */
    private val bots: BotsApi? = null,
    private val profileRoster: ProfilesApi? = null,
    /** Holds a reading on (a media service with the speaker's focus), as the chat's Read aloud does. */
    readAloudKeepAlive: ReadAloudKeepAlive? = null,
    /**
     * Where the spoken answers are handled: the main thread on a phone, as Read aloud expects of its controller. The
     * rest of the panel runs on [appScope]'s dispatcher.
     */
    private val ui: CoroutineContext = EmptyCoroutineContext,
    private val cropper: ScreenCropper = ScreenCropper { null },
) {
    private val scope = CoroutineScope(appScope.coroutineContext + SupervisorJob(appScope.coroutineContext[Job]))

    private val _phase = MutableStateFlow(AssistantPhase.Loading)
    val phase: StateFlow<AssistantPhase> = _phase.asStateFlow()

    private val _session = MutableStateFlow<ChatSession?>(null)
    val session: StateFlow<ChatSession?> = _session.asStateFlow()

    private val _screen = MutableStateFlow(ScreenCapture())
    val screen: StateFlow<ScreenCapture> = _screen.asStateFlow()

    /**
     * Whether the next prompt takes the screen along. Off until the user asks for it: most questions
     * aren't about the screen, and what's on it can be private.
     */
    private val _includeScreen = MutableStateFlow(false)
    val includeScreen: StateFlow<Boolean> = _includeScreen.asStateFlow()

    /** Whether the user is circling part of the frozen screen to ask about it. */
    private val _circling = MutableStateFlow(false)
    val circling: StateFlow<Boolean> = _circling.asStateFlow()

    /** The part the user circled, waiting to go with the next question. */
    private val _circledPart = MutableStateFlow<ScreenContext?>(null)
    val circledPart: StateFlow<ScreenContext?> = _circledPart.asStateFlow()

    private val _sending = MutableStateFlow(0)

    /**
     * How many questions are on their way: from the send until the gateway takes the prompt, through the wait for a
     * circled part's cut or the screenshot. Nothing else says the panel is busy then, after dictation and before the turn.
     */
    val sending: StateFlow<Int> = _sending.asStateFlow()

    /** Counts call-ups, so what happens on each one (listening) happens again on the next. */
    private val _shows = MutableStateFlow(0)
    val shows: StateFlow<Int> = _shows.asStateFlow()

    /** The panel is on screen: hidden, a listening start still waiting for the panel to be ready doesn't happen (#418). */
    private val _shown = MutableStateFlow(false)
    internal val shown: StateFlow<Boolean> = _shown.asStateFlow()

    /**
     * The chat picked for the assistant is gone on the gateway (deleted, or not this sign-in's): the panel says so and
     * points at Settings, and nothing is said or sent into a replacement ([assistantPickedChatGone], upstream #418).
     */
    private val _targetUnavailable = MutableStateFlow(false)
    val targetUnavailable: StateFlow<Boolean> = _targetUnavailable.asStateFlow()

    /**
     * The screen is offered with the first question of each call-up, also in a chat picked for the assistant, which
     * always has a conversation already: each call-up brings its own screen (#418).
     */
    private val _screenOffered = MutableStateFlow(true)
    val screenOffered: StateFlow<Boolean> = _screenOffered.asStateFlow()

    private val _speaker = MutableStateFlow<ReplySpeaker?>(null)

    /** The bot answering in the panel's chat (its profile's), named above its replies; null keeps "Hermes". */
    internal val speaker: StateFlow<ReplySpeaker?> = _speaker.asStateFlow()

    val composer = TextFieldState()
    // On [ui], as the chat screen's controller is on the main thread: its reading and dictation keep their state there.
    val voice = VoiceController(
        audio, recorder, player, CoroutineScope(scope.coroutineContext + ui), appScope,
        deviceDictation = deviceDictation, readAloudKeepAlive = readAloudKeepAlive,
    )

    /**
     * Counts the spoken questions given up on (the panel closed, a new call-up, asking again). A send or a wait begun
     * before the count moved finds it moved and leaves the answer unread. All of it on [ui].
     */
    private var speakGeneration = 0
    private var answerJob: Job? = null
    private val _instantNote = MutableStateFlow<String?>(null)

    /** What the last instant phone command did ("Timer set for 5 min."), until the next question. */
    val instantNote: StateFlow<String?> = _instantNote.asStateFlow()

    private val _answerPending = MutableStateFlow(false)

    /** A spoken question's answer is on its way to being read aloud; the screen stays on until it is. */
    val answerPending: StateFlow<Boolean> = _answerPending.asStateFlow()

    val connectionState get() = connection.state

    private var gateway: SavedGateway? = null
    private var profile: String? = null

    /** Where the assistant answers on the bound gateway (Settings › Voice › Digital assistant chat); see [assistantRoute]. */
    private var route = AssistantRoute(null, null)
    private var sessionScope: CoroutineScope? = null

    /** Luna picked another profile on the panel's gateway since [bind] read it: the next call-up takes it up. */
    private val profileMoved = MutableStateFlow(false)

    /** The bind, or the read of the pick on a call-up, while the panel is Loading for it. */
    private var taking: Job? = null

    /**
     * Counts call-ups, so a read of the pick that one overtook is read again ([readPick]). A state flow: call-ups come
     * on the main thread and the reads run on the panel's scope.
     */
    private val callUps = MutableStateFlow(0)

    // Above init: bind() may run before the constructor gets past it, and a later initializer would undo it.
    private var speakerJob: Job? = null

    /** Whether [speaker] is all the gateway can tell: false while it's unknown or its picture failed to load. */
    private var speakerSettled = false

    /** Counts binds; a read of the speaker writes only if no bind came since it began. Guarded by [speakerLock]. */
    private var speakerReads = 0
    private val speakerLock = Mutex()

    init {
        taking = scope.launch { bind() }
        // The gateway taken up now, or the one Luna is on, which a bind under way may be about to take up.
        scope.launch {
            profiles.changes.collect { if (it == gateway?.gatewayUrl || it == gateways.list.value.current?.gatewayUrl) profileMoved.value = true }
        }
    }

    /** Takes up the gateway Luna is on, its picked profile and a new chat there. */
    private suspend fun bind() {
        // The last gateway's bot doesn't answer here, signed in or not. Under the lock, so a read that's just
        // finishing (cancelling is only a request) can't put it back.
        speakerJob?.cancel()
        speakerLock.withLock {
            speakerReads++
            _speaker.value = null
            speakerSettled = false
        }
        val saved = gateways.current()
        if (saved == null || !auth.hasStoredSession(saved.gatewayUrl)) {
            gateway = null
            _phase.value = AssistantPhase.SignedOut
            return
        }
        gateway = saved
        // Cleared before the read, so a pick that lands while it's read still moves the next call-up.
        profileMoved.value = false
        val seen = callUps.value
        // A store that can't be read keeps the profile of the chat held on this gateway, or its launch profile: never
        // Loading for good. Kept here until the checks below pass: a bind that starts over reads again.
        val held = _session.value?.takeIf { it.gateway == saved.gatewayUrl }?.profile
        val picked = readOr(held) { profiles.get(saved.gatewayUrl) }
        // Luna moved to another gateway while this one was read, or a call-up came that may follow a pick saved
        // meanwhile: start again from what's current now.
        if (gateways.current()?.url != saved.url || seen != callUps.value) return bind()
        route = assistantRoute(loadedSettings(), saved.url, picked)
        profile = route.profile
        // Already running when Luna is open; otherwise the panel brings the socket up while the user speaks.
        connection.start(saved)
        if (pickedChatGone(saved)) clearChat() else newChat(route.sessionId)
        _phase.value = AssistantPhase.Ready
        readSpeaker(saved, profile)
    }

    /** Whether the chat picked for the assistant is gone on [saved] ([targetUnavailable]); false with none picked. */
    private suspend fun pickedChatGone(saved: SavedGateway): Boolean {
        val id = route.sessionId
        val gone = id != null && assistantPickedChatGone(sessions, saved.gatewayUrl, id)
        _targetUnavailable.value = gone
        return gone
    }

    /** No chat in the panel: the picked one is gone, and none is made in its place. */
    private fun clearChat() {
        _session.value?.stop()
        sessionScope?.cancel()
        sessionScope = null
        _session.value = null
    }

    /** The app's settings once read from storage (a moment at most), for where the assistant answers. */
    private suspend fun loadedSettings(): AppSettings? = settings?.let { store ->
        store.settings.value ?: withTimeoutOrNull(SETTINGS_WAIT_MS) { store.settings.filterNotNull().first() }
    }

    /** What [read] gives, or [fallback] when the store can't be read. */
    private suspend fun readOr(fallback: String?, read: suspend () -> String?): String? = try {
        read()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        fallback
    }

    /**
     * The profile picked on [saved], read again when a call-up came while it was read: that call-up may follow a pick
     * saved meanwhile, before the store's change reaches the panel.
     */
    private suspend fun readPick(saved: SavedGateway, fallback: String?): String? {
        while (true) {
            val seen = callUps.value
            // A read that fails gives [fallback], and is still read again if a call-up overtook it.
            val picked = readOr(fallback) { profiles.get(saved.gatewayUrl) }
            if (seen == callUps.value) return picked
        }
    }

    /**
     * Which bot answers on [saved] as [profile] (null: the gateway's launch profile), once the socket is up. Left
     * to "Hermes" when it can't be had (offline, or the roster failed), or drawn as its shape when its picture can't;
     * the next call-up asks again.
     */
    private fun readSpeaker(saved: SavedGateway, profile: String?) {
        val bots = bots ?: return
        speakerJob?.cancel()
        speakerJob = scope.launch {
            val read = speakerLock.withLock { speakerReads }
            withTimeoutOrNull(SPEAKER_WAIT_MS) { connection.state.first { it is ConnectionState.Connected } } ?: return@launch
            val roster = try {
                bots.roster()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@launch
            }
            // Only a launch profile the gateway named: a guessed `default` could name the wrong bot.
            val launch = (profileRoster?.roster(saved.gatewayUrl) as? ApiResult.Success)?.value?.takeIf { it.launchKnown }?.launch
            val speaker = replySpeaker(BotFaces(roster.bots), null, profile, launch) ?: return@launch
            val bot = speaker.face
            var pictureMissed = false
            val picture = if (!bot.hasAvatar) null else try {
                bots.avatar(bot.name)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                pictureMissed = true
                null
            }
            speakerLock.withLock {
                // Another gateway (or profile) taken up meanwhile has its own bot.
                if (speakerReads != read) return@launch
                _speaker.value = ReplySpeaker(speaker.name, bot, picture?.takeIf { showsPicture(bot, it) })
                speakerSettled = !pictureMissed
            }
        }
    }

    /**
     * A fresh start for another call-up: a new chat, and the screen to come. [expectText] and
     * [expectScreenshot] say which parts the platform will send, so a quick question waits for them.
     */
    fun begin(expectText: Boolean, expectScreenshot: Boolean) {
        callUps.update { it + 1 }
        _shown.value = true
        _screenOffered.value = true
        voice.cancelDictation()
        stopSpeaking()
        composer.clearText()
        _includeScreen.value = false
        _circling.value = false
        _circledPart.value = null
        circledFull = null
        val callUp = _screen.value.callUp + 1
        _screen.value = ScreenCapture(pending = listOf(expectText, expectScreenshot).count { it }, callUp = callUp)
        // With the assistant's screen settings off, Android still says the screen is coming and never sends it.
        scope.launch {
            delay(SCREEN_GIVE_UP_MS)
            _screen.update { it.givenUp(callUp) }
            // "Add" on a screen that never came would send nothing with the question.
            if (_screen.value.let { it.callUp == callUp && it.missed }) _includeScreen.value = false
        }
        // The panel outlives a call-up, and Luna may have switched gateways or profiles since: the socket is
        // shared, so the chat must move along with it, and answer as the profile picked now.
        val current = gateways.list.value.current
        val moved = current?.url != gateway?.url || profileMoved.value
        when {
            // A bind or a read of the pick under way: counted, it takes this call-up up when it's done (either starts over
            // if this call-up came during its read), with no chat made in between.
            _phase.value == AssistantPhase.Loading && taking?.isActive == true -> Unit
            // Loading with nothing under way: the last bind failed, so this call-up starts one again.
            moved || _phase.value == AssistantPhase.Loading -> {
                // Loading until the new chat is up, so nothing on this call-up (its listening, a send) goes to the old
                // one, and what waits on Ready runs again once it is.
                _phase.value = AssistantPhase.Loading
                taking = scope.launch { bind() }
            }
            gateway == null -> keepChat()
            else -> {
                // A pick saved just before this call-up may not have reached the panel's watch on the store yet, so the
                // store itself says which profile is picked now. Loading while it's read, as for a switch: nothing on
                // this call-up goes to the chat until it's settled, and another call-up meanwhile starts no second read.
                _phase.value = AssistantPhase.Loading
                taking = scope.launch {
                    val bound = gateway
                    val picked = bound?.let { readPick(it, profile) }
                    // Still the gateway and profile picked now, read after the wait: anything else takes the new ones up.
                    val same = bound != null && bound.url == gateways.list.value.current?.url && !profileMoved.value &&
                        assistantRoute(loadedSettings(), bound.url, picked) == route
                    if (same) {
                        // The picked chat is checked again on each call-up: it may have been deleted since, or be back.
                        val saved = gateway
                        if (saved != null && route.sessionId != null) {
                            if (pickedChatGone(saved)) clearChat() else if (_session.value == null) newChat(route.sessionId)
                        }
                        keepChat()
                        _phase.value = AssistantPhase.Ready
                    } else {
                        bind()
                    }
                }
            }
        }
        _shows.update { it + 1 }
    }

    /** A call-up on the gateway and profile the panel holds: the chat goes on unless it was used. */
    private fun keepChat() {
        // The last call-up's chat goes on in the sessions list; an unused one is simply kept.
        // A chat picked for the assistant goes on: it is the one the assistant always opens.
        if (route.sessionId == null && _session.value?.state?.value?.hasConversation == true) newChat()
        // Couldn't tell last time which bot answers, or get its picture (offline, say): ask again now.
        gateway?.takeIf { !speakerSettled && speakerJob?.isActive != true }?.let { readSpeaker(it, profile) }
    }

    /** Back after stepping aside (for Android's microphone prompt): the same chat and screen, listening again. */
    fun resume() {
        _shown.value = true
        _shows.update { it + 1 }
    }

    /** The panel went off screen: the microphone is given up, and a listening start still waiting won't happen (#418). */
    fun hide() {
        _shown.value = false
        voice.cancelDictation()
    }

    /**
     * Suspends until a call-up's listening can start: the panel is Ready on a chat that's there, and the last call-up's
     * recognizer has let go of the microphone (its teardown can end after the new call-up is drawn; #418).
     */
    suspend fun awaitListenReady() {
        combine(_phase, _targetUnavailable, voice.dictation) { phase, unavailable, dictation ->
            phase == AssistantPhase.Ready && !unavailable && !dictation.active
        }.first { it }
    }

    /**
     * Whether call-up [show]'s listening, once [awaitListenReady] let it, still goes ahead: not when the panel was hidden
     * meanwhile, a newer call-up overtook it, or the chat isn't there.
     */
    fun listenStillWanted(show: Int): Boolean =
        _shown.value && show == _shows.value && _phase.value == AssistantPhase.Ready && !_targetUnavailable.value

    private var listenedOn = -1

    /** Whether a call-up starts listening by itself; the ask bar another app opened for typing doesn't (AskBarActivity). */
    var listenOnShow: Boolean = true

    /**
     * The next dictation fills the composer and sends nothing: listening another app started (the ask bar) takes the
     * user's tap to send. The user's own tap on the microphone after it sends as usual.
     */
    var holdNextSpoken: Boolean = false

    /**
     * True once per call-up: whether to start listening now. The panel's content comes and goes within one
     * (circling replaces it), and coming back from circling must not start listening, which sends.
     */
    fun claimListening(show: Int): Boolean {
        if (!listenOnShow || show == listenedOn) return false
        listenedOn = show
        return true
    }

    /** The call-up the screen now arriving belongs to; take it when the platform hands a part over. */
    val callUp: Int get() = _screen.value.callUp

    fun onScreenText(callUp: Int, app: String?, items: List<ScreenItem>) = _screen.update { it.withText(callUp, app, items) }

    /**
     * [jpeg] null: the platform had no screenshot to give (a secure window, or the setting is off).
     * [displayWidth] × [displayHeight]: the full screenshot's size, the display's.
     */
    fun onScreenshot(callUp: Int, jpeg: ByteArray?, displayWidth: Int = 0, displayHeight: Int = 0) =
        _screen.update { it.withScreenshot(callUp, jpeg, displayWidth, displayHeight) }

    fun setIncludeScreen(include: Boolean) {
        _includeScreen.value = include
    }

    /**
     * Sends what was typed with what the user chose to show: a circled part, else (on the first
     * question) the whole screen if they added it.
     */
    fun send() = send(spoken = false)

    /** [spoken]: a question said aloud, sent on [ui], whose answer is read aloud too; a typed one is answered in writing. */
    private fun send(spoken: Boolean) {
        val gen = speakGeneration
        val text = withoutEmptyListItem(composer.text).trim()
        val session = _session.value?.takeIf { !_targetUnavailable.value } ?: return run { if (spoken) settle(gen) }
        val circled = _circledPart.value
        // The screen goes with the call-up's first question only, as it went with a new chat's (#418).
        val wholeScreen = circled == null && _screenOffered.value && _includeScreen.value
        if (text.isEmpty() && circled == null && !wholeScreen) return run { if (spoken) settle(gen) }
        composer.clearText()
        // Asking moved on from whatever the microphone last missed.
        voice.dismissDictationError()
        // A typed question asks again too: the last spoken answer stops, and one still on its way isn't read (a
        // correction typed mid-turn makes the turn the typed one's).
        if (!spoken) stopSpeaking()
        // Sent before its picture was cut: the question waits for the cut rather than going without it.
        val cutting = circledFull?.takeIf { it.first === circled }?.second
        _sending.update { it + 1 }
        // The count drops on completion rather than in the finally: a launch cancelled before it starts runs none.
        scope.launch {
            var handedOn = false
            try {
                val part = cutting?.await() ?: circled
                val attachments = when {
                    part != null -> part.toAttachments()
                    wholeScreen -> awaitScreen().toAttachments()
                    else -> emptyList()
                }
                // What was shown alone still asks something.
                val prompt = text.ifEmpty { if (circled != null) CIRCLED_PROMPT else if (attachments.isNotEmpty()) SCREEN_ONLY_PROMPT else return@launch }
                _instantNote.value = null
                // "Flashlight on": done on the phone at once, with nothing sent (Settings › Voice › Instant phone commands).
                if (attachments.isEmpty()) dev.hermeskotlin.ui.voice.instantCommandReply(prompt)?.let { said ->
                    _instantNote.value = said
                    if (spoken) withContext(ui) { if (gen == speakGeneration) voice.readAloud(INSTANT_KEY, said, session.gateway, session.profile) }
                    return@launch
                }
                // "Ask Codex …", "Switch to my trip chat": the bot or chat named by voice takes the question.
                val routed = if (attachments.isEmpty()) routeAddressed(prompt, session) else VoiceRouted.Ask(session, prompt)
                if (routed is VoiceRouted.Opened) {
                    if (spoken) withContext(ui) {
                        if (gen == speakGeneration) {
                            readLastReply(routed.session)
                            handedOn = true
                        }
                    }
                    return@launch
                }
                val target = (routed as VoiceRouted.Ask).session
                val usersBefore = target.state.value.messages.count { it is ChatMessage.User }
                // Typed: the voice falls quiet rather than talking over it (TypedInputs).
                if (!spoken) dev.hermeskotlin.ui.voice.TypedInputs.sent(null)
                val sent = target.send(routed.text, attachments)
                // Still the question being waited on, in the panel's chat: its answer is read once it's done.
                if (spoken && sent) withContext(ui) {
                    if (gen == speakGeneration && _session.value === target) {
                        speakAnswer(target, usersBefore)
                        handedOn = true
                    }
                }
                // Not sent: the words go back where they were typed, before anything typed meanwhile, and what was
                // shown stays for the retry.
                if (!sent) restoreDraft(text)
                if (sent) {
                    _screenOffered.value = false
                    _includeScreen.value = false
                    if (_circledPart.value.let { it === circled || it === part }) _circledPart.value = null
                }
            } finally {
                // Not sent, given up on, or failed on the way: nothing keeps the screen on for it.
                if (spoken && !handedOn) withContext(NonCancellable + ui) { settle(gen) }
            }
        }.invokeOnCompletion { _sending.update { it - 1 } }
    }

    /** Puts [text] back in the composer, above what was typed since (#418). */
    private fun restoreDraft(text: String) {
        if (text.isEmpty()) return
        val current = composer.text.toString()
        composer.setTextAndPlaceCursorAtEnd(listOf(text, current).filter { it.isNotEmpty() }.joinToString("\n"))
    }

    /**
     * Where [prompt] goes: as it is into [session], unless it addresses a bot or a chat by voice ([parseVoiceAddress]).
     * A bot named takes it in a new chat as that bot, for this call-up; a chat named (by its title) opens in the panel,
     * with nothing sent. The gateway's bots are only asked for when the words start the way an address does.
     */
    private suspend fun routeAddressed(prompt: String, session: ChatSession): VoiceRouted {
        val asIs = VoiceRouted.Ask(session, prompt)
        if (!looksAddressed(prompt)) return asIs
        val roster = bots?.let { api ->
            withTimeoutOrNull(ROSTER_WAIT_MS) {
                try {
                    api.roster().bots
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
        }.orEmpty()
        return when (val address = parseVoiceAddress(prompt, roster.map { VoiceAddressee(it.name, it.label) })) {
            null -> asIs
            is VoiceAddress.Bot -> {
                val moved = if (address.profile == profile && route.sessionId == null) session else takeUp(address.profile, null) ?: return asIs
                if (address.rest.isBlank()) VoiceRouted.Opened(moved) else VoiceRouted.Ask(moved, address.rest)
            }
            is VoiceAddress.Chat -> {
                val saved = gateway ?: return asIs
                val found = (sessions.search(saved.gatewayUrl, address.query, limit = CHAT_HITS) as? ApiResult.Success)?.value
                    ?.firstOrNull { chatTitleNamed(it.displayTitle, address.query) } ?: return asIs
                VoiceRouted.Opened(takeUp(null, found.id) ?: return asIs)
            }
        }
    }

    /** The panel's chat, for this call-up: a new one as [asProfile], or the stored chat [storedId] (launch profile). */
    private fun takeUp(asProfile: String?, storedId: String?): ChatSession? {
        val saved = gateway ?: return null
        profile = asProfile
        route = AssistantRoute(asProfile, storedId)
        _targetUnavailable.value = false
        newChat(storedId)
        readSpeaker(saved, asProfile)
        return _session.value
    }

    /** A chat opened by voice: its last reply is read aloud, once the chat has loaded it. On [ui]. */
    private fun readLastReply(session: ChatSession) {
        val gen = speakGeneration
        answerJob?.cancel()
        _answerPending.value = true
        answerJob = scope.launch(ui) {
            try {
                val loaded = withTimeoutOrNull(SCREEN_GIVE_UP_MS * 2) {
                    session.state.first { state -> state.messages.any { it is ChatMessage.Assistant && !it.streaming } }
                } ?: return@launch
                val from = loaded.messages.indexOfLast { it is ChatMessage.User } + 1
                val reply = loaded.messages.drop(from)
                val last = reply.lastOrNull { it is ChatMessage.Assistant } as? ChatMessage.Assistant ?: return@launch
                val words = replyText(reply, 0)
                if (words.isNotBlank() && gen == speakGeneration) voice.readAloud(last.key, words, session.gateway, session.profile)
            } finally {
                settle(gen)
            }
        }
    }

    /** The spoken question counted as [gen] has nothing more coming, if it's still the one waited on. */
    private fun settle(gen: Int) {
        if (gen == speakGeneration) _answerPending.value = false
    }

    /** Freezes the screen for circling; only with a screenshot, since that is what gets circled. */
    fun startCircling() {
        if (_screen.value.screenshot == null) return
        voice.cancelDictation()
        _circling.value = true
    }

    fun cancelCircling() {
        _circling.value = false
    }

    /**
     * Holds what the user circled for the next question: the part cut from the full screenshot and the
     * text inside it. Nothing goes out until they send; it takes the whole screen's place.
     */
    fun circled(region: ScreenRegion) {
        _circling.value = false
        _includeScreen.value = false
        val capture = _screen.value
        val lines = capture.items.inside(region).map { it.text }
        // Held at once with its text; the picture follows when cut, unless the user moved on meanwhile.
        val held = ScreenContext(capture.app, lines, null, circled = true)
        _circledPart.value = held
        val full = scope.async {
            // A failed cut still leaves the text: the question then goes without a picture, not at all.
            val crop = try {
                cropper.crop(region)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            val part = ScreenContext(capture.app, lines, crop, circled = true)
            _circledPart.update { if (it === held) part else it }
            part
        }
        circledFull = held to full
    }

    fun dropCircled() {
        _circledPart.value = null
        circledFull = null
    }

    /** The circled part held without its picture yet, and the part once the picture is cut. */
    private var circledFull: Pair<ScreenContext, Deferred<ScreenContext>>? = null

    /** Dictates into the composer and sends what was said, as an assistant does; its answer is read aloud. */
    fun toggleDictation() {
        val saved = gateway ?: return
        if (voice.dictation.value.recording) return voice.finishDictation()
        // The picked chat is gone: nothing said would have a chat to go to.
        if (_targetUnavailable.value) return
        // Asking again: the answer still being read, or still awaited, gives way.
        stopSpeaking()
        val gen = speakGeneration
        val picked = settings?.let { it.settings.value ?: AppSettings() }
        val engine = picked?.dictationEngine ?: DictationEngine.Gateway
        val typed = composer.text.toString()
        // The words so far show in the composer as they're said, unless the person edits it meanwhile.
        var shown = typed
        fun withSpoken(base: String, spoken: String) = listOf(base.trim(), spoken.trim()).filter { it.isNotEmpty() }.joinToString(" ")
        val holds = holdNextSpoken
        holdNextSpoken = false
        voice.startDictation(
            saved.gatewayUrl,
            profile,
            engine,
            language = dictationLanguageFor(picked?.dictationLanguage)?.tag,
            onPartial = { partial ->
                if (composer.text.toString() == shown) {
                    shown = withSpoken(typed, partial)
                    composer.setTextAndPlaceCursorAtEnd(shown)
                }
            },
            onCancelled = { if (shown != typed && composer.text.toString() == shown) composer.setTextAndPlaceCursorAtEnd(typed) },
        ) { spoken ->
            val current = composer.text.toString()
            composer.setTextAndPlaceCursorAtEnd(withSpoken(if (current == shown) typed else current, spoken))
            // Listening another app started: what was said waits in the field for the user's Send.
            if (holds) return@startDictation
            scope.launch(ui) {
                // Given up on while it was being made out (the panel closed): not sent as a spoken question.
                if (gen != speakGeneration) return@launch
                _answerPending.value = true
                send(spoken = true)
            }
        }
    }

    /**
     * Reads [session]'s answer to the question asked after [usersBefore] prompts aloud, once its turn is done, in the
     * chat's own gateway and profile. On [ui]. A turn still going after [ANSWER_WAIT_MS] (the gateway gone quiet, say)
     * isn't waited for any longer: its answer stays in writing.
     */
    private fun speakAnswer(session: ChatSession, usersBefore: Int) {
        val gen = speakGeneration
        answerJob?.cancel()
        _answerPending.value = true
        answerJob = scope.launch(ui) {
            try {
                val answer = withTimeoutOrNull(ANSWER_WAIT_MS) { spokenAnswer(session.state, usersBefore) }
                if (answer != null && gen == speakGeneration) voice.readAloud(answer.key, answer.text, session.gateway, session.profile)
            } finally {
                // The reading, if any, has its own state from here; a newer question keeps its own wait.
                settle(gen)
            }
        }
    }

    /** On [ui]. The panel closed or the person asked again: no answer is read aloud, or waited on to be. */
    fun stopSpeaking() {
        speakGeneration++
        answerJob?.cancel()
        answerJob = null
        _answerPending.value = false
        voice.stopReading()
    }

    fun stop() {
        val session = _session.value ?: return
        scope.launch { session.interrupt() }
    }

    fun answer(request: InputRequest, result: JsonObject) {
        val session = _session.value ?: return
        scope.launch { session.answer(request, result) }
    }

    /** The chat's id once it exists on the gateway, for opening it in Luna. */
    fun storedSessionId(): String? = _session.value?.state?.value?.storedSessionId?.takeIf { _session.value?.state?.value?.hasConversation == true }

    fun close() {
        hide()
        stopSpeaking()
        _session.value?.stop()
        scope.cancel()
    }

    private fun newChat(storedId: String? = null) {
        val saved = gateway ?: return
        _session.value?.stop()
        sessionScope?.cancel()
        val childScope = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]))
        sessionScope = childScope
        _session.value = ChatSession(
            saved.gatewayUrl, storedId, null, connection, sessions, childScope, profile,
            startInstruction = { settings?.startInstruction() },
        ).also {
            it.start()
            // A new chat answers on the assistant's own model, when one is set (AssistantModel.kt).
            if (storedId == null) it.applyAssistantModel(settings?.settings?.value?.assistantModel, childScope)
        }
    }

    /** The screen once the platform has handed it all over, or as much as came within a moment. */
    private suspend fun awaitScreen(): ScreenContext {
        withTimeoutOrNull(SCREEN_WAIT_MS) { _screen.first { it.pending == 0 } }
        return _screen.value.context
    }

    companion object {
        const val SCREEN_ONLY_PROMPT = "What's on my screen?"
        const val CIRCLED_PROMPT = "What's this?"
        private const val SCREEN_WAIT_MS = 2_000L

        /** The reading key of an instant command's spoken confirmation: no reply of the chat's has it. */
        private const val INSTANT_KEY = "instant-command"

        /** How long a spoken question's answer is waited for before it's left in writing (and the screen let go). */
        private const val ANSWER_WAIT_MS = 5 * 60_000L

        /** Long past a slow app's text and screenshot, which take well under a second. */
        private const val SCREEN_GIVE_UP_MS = 4_000L

        /** How long the panel waits for the socket before it leaves the replies to "Hermes". */
        private const val SPEAKER_WAIT_MS = 15_000L

        /** How long an addressed question waits for the gateway's bots before going as it was said. */
        private const val ROSTER_WAIT_MS = 3_000L

        /** Chats a spoken chat name is looked for among. */
        private const val CHAT_HITS = 10

        /** How long a call-up waits for the settings to be read from storage before going on without them. */
        private const val SETTINGS_WAIT_MS = 1_000L
    }
}

/** Where a question goes once its addressing by voice is read ([AssistantPanelModel]'s routeAddressed). */
internal sealed interface VoiceRouted {
    /** Ask [text] in [session]. */
    data class Ask(val session: ChatSession, val text: String) : VoiceRouted

    /** [session] was opened by name, with nothing to ask. */
    data class Opened(val session: ChatSession) : VoiceRouted
}
