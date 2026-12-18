package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatSession
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.InputAnswers
import dev.hermeskotlin.core.chat.InputRequest
import dev.hermeskotlin.core.chat.SendOutcome
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.errorMessage
import dev.hermeskotlin.core.phone.CallReason
import dev.hermeskotlin.core.phone.liveOpener
import dev.hermeskotlin.core.phone.spokenOpener
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.DictationEngine
import dev.hermeskotlin.core.settings.VoiceInputMode
import dev.hermeskotlin.core.voice.AudioApi
import dev.hermeskotlin.core.voice.BargeIn
import dev.hermeskotlin.core.voice.BargeInSettings
import dev.hermeskotlin.core.voice.DeviceDictation
import dev.hermeskotlin.core.voice.DeviceSpeech
import dev.hermeskotlin.core.voice.CushionedSpeechPlayer
import dev.hermeskotlin.core.voice.DeviceDictationUnavailable
import dev.hermeskotlin.core.voice.LiveAudioOutput
import dev.hermeskotlin.core.voice.LiveCalls
import dev.hermeskotlin.core.voice.LiveSystemCall
import dev.hermeskotlin.core.voice.LiveTranscripts
import dev.hermeskotlin.core.phone.CallClock
import dev.hermeskotlin.core.phone.PreparedOpener
import dev.hermeskotlin.core.voice.ReadAloudVoices
import dev.hermeskotlin.core.voice.InMemoryReadAloudVoices
import dev.hermeskotlin.core.voice.ReadAloudControls
import dev.hermeskotlin.core.voice.ReadAloudKeepAlive
import dev.hermeskotlin.core.voice.VoiceKeepAlive
import dev.hermeskotlin.core.voice.Recording
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.SpeechStream
import dev.hermeskotlin.core.voice.SpeechStreamEvent
import dev.hermeskotlin.core.voice.SpeechStreams
import dev.hermeskotlin.core.voice.SpokenAudio
import dev.hermeskotlin.core.voice.VoiceActivity
import dev.hermeskotlin.core.voice.VoiceAnswers
import dev.hermeskotlin.core.voice.VoiceCue
import dev.hermeskotlin.core.voice.VoiceHeadsetAudio
import dev.hermeskotlin.core.voice.DeviceLock
import dev.hermeskotlin.core.voice.VoiceRecorder
import dev.hermeskotlin.core.voice.isTtsEcho
import dev.hermeskotlin.core.voice.isVoiceStopCommand
import dev.hermeskotlin.core.voice.DictationClips
import dev.hermeskotlin.core.voice.VoiceControlPhrase
import dev.hermeskotlin.core.voice.voiceControlPhrase
import dev.hermeskotlin.core.voice.readAloudText
import dev.hermeskotlin.core.voice.speakableText
import dev.hermeskotlin.core.voice.speechChunks
import dev.hermeskotlin.core.voice.speakableSoFar
import dev.hermeskotlin.core.voice.HeardAudio
import dev.hermeskotlin.core.voice.LIVE_SAMPLE_RATE
import dev.hermeskotlin.core.voice.LiveTranscriptPurpose
import dev.hermeskotlin.core.voice.LiveTranscriptions
import dev.hermeskotlin.core.voice.TurnEndpoint
import dev.hermeskotlin.core.voice.dictationLanguageFor
import dev.hermeskotlin.core.voice.shortSpokenReply
import dev.hermeskotlin.ui.resources.*
import kotlin.concurrent.Volatile
import org.jetbrains.compose.resources.getString
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlin.time.Clock
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class VoicePhase { Off, Connecting, Listening, Transcribing, Thinking, Speaking }

data class VoiceChatState(
    val phase: VoicePhase = VoicePhase.Off,
    /** Live microphone level while listening, 0..1. */
    val level: Float = 0f,
    /** Speech has been picked up in this turn, so a pause will send it. */
    val hearing: Boolean = false,
    /** The last thing that went wrong; the conversation carries on where it can. */
    val error: String? = null,
    /** A GPT-Live call rather than Desktop's listen, send and read aloud. */
    val live: Boolean = false,
    /** The microphone is off in a live call. */
    val muted: Boolean = false,
    /** The latest words said, as captions: yours, or the voice's when [captionIsVoice]. */
    val caption: String? = null,
    val captionIsVoice: Boolean = false,
    /** The tool Hermes is running for the request, while it works. */
    val working: String? = null,
    /** Talking over the reply cuts in (the profile's `voice.barge_in`). */
    val bargeIn: Boolean = false,
    val audioOutput: LiveAudioOutput? = null,
    /** A live call registered with Android's call controls (LiveCallExtras.systemCall). */
    val systemCall: Boolean = false,
    /** Android (a headset, the watch, the car) muted the call; only it can unmute. */
    val mutedBySystem: Boolean = false,
    /** In a live call, Hermes's turn waits on the person (a question or an approval): the call's silence runs then. */
    val waitingOnYou: Boolean = false,
    /** How the chained chat takes what you say (Settings › Voice › Voice input); see [VoiceInputMode]. */
    val inputMode: VoiceInputMode = VoiceInputMode.Automatic,
    /** Push to talk or Talk, waiting for a press: the microphone is shut until then. */
    val waitingToTalk: Boolean = false,
    /** A press-held recording is going: Send ends it. */
    val talking: Boolean = false,
    /** A spoken line is kept that Repeat can play again ([VoiceController.repeatLast]). */
    val canRepeat: Boolean = false,
    /** The mood the last reply gives the orb (Settings › Voice › Mood tags); null for none. */
    val mood: dev.hermeskotlin.core.voice.VoiceMood? = null,
    /** Live calls, round 3: timed captions, standby, tasks, a phone call's pause, the last call's summary (LiveCalls3.kt). */
    val calls3: LiveCalls3View = LiveCalls3View(),
    /** voice4: "heard only noise", or that the phone's microphone took over from the earphones'; shown on the voice screen. */
    val voice4Note: String? = null,
    val spoken4Decision: Spoken4Decision? = null,
)

data class DictationState(
    val recording: Boolean = false,
    val transcribing: Boolean = false,
    val level: Float = 0f,
    val error: String? = null,
) {
    val active: Boolean get() = recording || transcribing
}

/** A reply read aloud from the chat, outside a voice chat. */
data class ReadAloudState(
    /** The reply being read, by its message key; null when none is. */
    val key: String? = null,
    /** Why the last reply couldn't be read. */
    val error: String? = null,
    /** The reply is held where it is, to go on from there. */
    val paused: Boolean = false,
)

/**
 * Voice on this device, Desktop's way: the phone records, the gateway transcribes with the profile's
 * speech-to-text and voices replies with its text-to-speech, and the phone plays them.
 *
 * Dictation drops a transcript into the composer. A voice chat loops: listen until you stop talking,
 * send what you said, wait for the reply, read it aloud, listen again; saying "stop" ends it. Read aloud
 * voices one finished reply from the chat.
 *
 * When the profile picked GPT-Live (`voice.voice_chat_mode: gpt-live`) and the device can make the call
 * ([liveCalls]), a voice chat is a live call instead: see [LiveConversation].
 */
class VoiceController(
    private val audio: AudioApi,
    private val recorder: VoiceRecorder,
    private val player: SpeechPlayer,
    private val scope: CoroutineScope,
    /** Outlives the screen, so the speech engine lease is released even as it closes. */
    private val appScope: CoroutineScope,
    /** Keeps a voice chat going with the screen off or another app in front. */
    private val keepAlive: VoiceKeepAlive? = null,
    /** The phone's own speech recognizer, for dictation with [DictationEngine.Device]. */
    private val deviceDictation: DeviceDictation? = null,
    /** The voice of replies read aloud, so one read again is the same take. */
    private val readAloudVoices: ReadAloudVoices = InMemoryReadAloudVoices(),
    /** Voices a reply while it's still being written; without it, a reply is read out once it's done. */
    private val speechStreams: SpeechStreams? = null,
    /** An approval is only taken by voice while the phone is unlocked. */
    private val deviceLock: DeviceLock = DeviceLock.None,
    /** Holds Read aloud up while Luna is out of sight; without it, leaving the app stops the reading. */
    private val readAloudKeepAlive: ReadAloudKeepAlive? = null,
    /** How this device listens: the gateway's live words and the listening settings ([VoiceListening]). */
    private val listening: VoiceListening = VoiceListening.fromApp(),
    /** Live call transcripts kept on the device, and given to the session's next call (LiveTranscripts). */
    private val liveTranscripts: LiveTranscripts? = null,
    /** The monotonic clock live calls measure silence on; tests give theirs. */
    private val liveClock: () -> Long = monotonicMillis(),
    // Last, so a trailing lambda still makes the calls.
    private val liveCalls: LiveCalls? = null,
) {
    private val _chat = MutableStateFlow(VoiceChatState())
    val chat: StateFlow<VoiceChatState> = _chat.asStateFlow()

    private val _dictation = MutableStateFlow(DictationState())
    val dictation: StateFlow<DictationState> = _dictation.asStateFlow()

    private val _reading = MutableStateFlow(ReadAloudState())
    val reading: StateFlow<ReadAloudState> = _reading.asStateFlow()

    /** This phone's voice settings ([followOptions]); everything off until they're read. */
    @Volatile var options: VoiceOptions = VoiceOptions()
    /** The last listen heard nothing, so the next one, right after it, opens without its sound again. */
    private var lastListenQuiet = false
    /** The sound for what was said ([VoiceCue.GotIt]), playing alongside its transcription. */
    private var gotIt: Job? = null
    /** The presses push to talk and Talk wait for ([talk]). */
    private val talkGate = VoiceTalkGate()
    /** Talk's request under way, from its press to its reply read; End drops it ([end]). */
    private var talkRequest: Job? = null
    /** This Talk request's reply is read on the watch (TalkWatchReply, talkwatch4). */
    private var talkOnWatch = false
    /** The spoken acknowledgement and progress lines of the turn running, until its reply speaks ([narrateTurn]). */
    private var narration: Job? = null
    /** Those lines as the gateway voiced them, by gateway, profile and words: each is made once. */
    private val narrationClips = mutableMapOf<String, SpokenAudio>()
    /** The chat its earphones ended ([outputLost]); its own end says why. */
    private var outputEnded: Job? = null
    /** Earphones whose microphone can't be used were said once already. */
    private var micNoticeShown = false
    /** Stops telling Read aloud that its earphones went away. */
    private var readingWatch: (() -> Unit)? = null
    /** Luna is out of sight now (unlike [away], which stays set until the next chat). */
    private var outOfSight = false
    /** Talk lets the chained chat's audio go while it waits at Ready, and takes it again on the press. */
    private var talkRoute: Pair<() -> Unit, () -> Unit>? = null
    /** Round 4's speech extras, each behind its own switch in Settings › Voice (Voice4Voice.kt). */
    private val voice4 = Voice4Hooks(player, deviceLock)
    /** Round 4's hands-free call extras, each behind its own switch in Settings › Voice (Handsfree4Voice.kt). */
    private val handsfree4 = Handsfree4Hooks(player)
    /** Voice-chat commands, "send now" and "hold on", off until turned on (listen4, Listen4CallCommands.kt). */
    private val listen4 = Listen4CallCommands()
    /** What each spoken line does on its way out: levelled, kept for Repeat, measured for the agent (VoiceOutputLine). */
    private val output = VoiceOutputLine(
        prefs = { listening.prefs },
        adaptiveGain = { voice4.replyGain(listening.prefs) },
        volume = { player as? dev.hermeskotlin.core.voice.PlaybackVolume },
        onKept = { _chat.update { if (it.phase != VoicePhase.Off && !it.live) it.copy(canRepeat = true) else it } },
    )

    private var chatJob: Job? = null
    /** The gateway of the chat running, for a typed message to tell whether it's this chat's ([onTyped]). */
    private var chatGateway: GatewayUrl? = null
    /** The chat was ended by a typed message ([onTyped]), which its panel says. */
    private var endedByTyping = false
    /** The reading in progress was started by [SpokenReplies], not pressed: a typed message stops it. */
    private var automaticReading = false
    private var readingGateway: GatewayUrl? = null
    private var stoppedByUser = false
    /** The chat was ended by one started on another screen ([VoiceChats.endOthers]), which its panel says. */
    private var endedElsewhere = false

    init {
        // A voice chat started on another screen takes the microphone and the speaker from this one's dictation and
        // Read aloud too. Told for as long as this controller's scope lives.
        val quiet = VoiceChats.quietWith(this) {
            cancelDictation()
            // Cut off by a voice chat: kept for a Replay.
            readingTicket?.interrupted = true
            stopReading(user = false)
        }
        scope.coroutineContext[Job]?.invokeOnCompletion { quiet() }
        // A typed message quiets automatic speech, and ends a voice chat where Settings says so.
        val typed = TypedInputs.listen(::onTyped)
        scope.coroutineContext[Job]?.invokeOnCompletion { typed() }
        // A tap on a live call's standby chip wakes it (LiveCallWakes).
        val wakes = LiveCallWakes.listen(::wakeLive)
        scope.coroutineContext[Job]?.invokeOnCompletion { wakes() }
    }

    /**
     * A message was typed and sent in [gateway] (null: not known), here or elsewhere in the app. What's being read
     * aloud automatically stops, Read aloud pressed by hand doesn't; a chained chat's voice stops where it is, as Skip
     * does, and the chat goes on listening, unless Settings › Voice has typing end it, which a live call always needs
     * to fall quiet.
     */
    private fun onTyped(gateway: GatewayUrl?) {
        if (automaticReading && (gateway == null || gateway == readingGateway)) stopReading(user = false)
        if (chatJob?.isActive != true || gateway != null && chatGateway != null && gateway != chatGateway) return
        // A live call can't be quieted a turn at a time: typing hangs it up, and its panel says why.
        if (listening.prefs.listenTypingEndsCall || _chat.value.live) {
            endedByTyping = true
            stopChat()
        } else {
            skipSpeech(user = false)
        }
    }
    private var speechJob: Job? = null
    /** The gateway whose speech socket couldn't open in this chat; its replies are read out once they're done. */
    private var noSpeechStream: GatewayUrl? = null
    /** What of this turn's reply went to the speech socket, as it was written. */
    private var voicedSoFar = ""
    /** The speech socket stopped because the turn waited on the user, so what came after it is read out. */
    private var voicedUntilAsked = false
    private var dictationJob: Job? = null
    private var readingJob: Job? = null
    /** The reading in progress is held up by [readAloudKeepAlive], so it carries on out of sight. */
    private var readingHeld = false
    /** The reading in progress, for whether it's kept for a Replay when it ends (VoiceOutput3Unplayed.kt). */
    private var readingTicket: VoiceOutput3ReadingTicket? = null

    /** The stored chat the screen shows, which a reading is kept under for its Replay; set by the chat. */
    var readingSession: () -> String? = { null }
    /** What the platform's controls do to the reading in progress. */
    private val readAloudControls = object : ReadAloudControls {
        override fun pause() = pauseReading()

        override fun resume() = resumeReading()

        override fun stop() = stopReading()

        override fun skipBy(deltaMs: Long) = readAloudPlayer.skipBy(deltaMs)
    }

    /**
     * Read aloud's player: seek, 5 s back and forward, speed and the line being read (ReadAloudPlayback.kt), shown under
     * the chat by ReadAloudMiniPlayer.
     */
    val readAloudPlayer: ReadAloudPlayback by lazy { ReadAloudPlayback(audio, player, readAloudVoices, output, playing) }
    /** The recognizer the dictation in progress listens with; null when the gateway transcribes it. */
    private var dictating: DeviceDictation? = null
    /**
     * The dictation in progress was asked to finish; a gateway fallback doesn't start recording then. Read on the
     * recorder's thread too, as its level comes in.
     */
    @Volatile private var dictationFinished = false
    private var live: LiveConversation? = null

    /**
     * Photos taken in voice mode (the chat's composer tray), sent with the next thing said: the chained voice's next
     * prompt, or a live call's next request handed to Hermes. Set by the chat; none by default.
     */
    var voicePhotos: VoicePhotos = VoicePhotos.None

    /** A gateway dictation's recording is kept here until it's written down (DictationClips); none, it isn't kept. */
    var dictationClips: DictationClips? = Listening2.clips()

    /** Live call mute: this app's, and Android's call controls', apart; the call is muted while either is. */
    private var liveAppMuted = false
    private var liveSystemMuted = false
    /** What the chat's end says even when the person ended it: a live call's transcript tail left unsaved. */
    private var endNotice: String? = null
    private var held = false
    /** The room's quiet floor as the chat's last listen over the voice left it, for the next one. */
    private var roomFloor = 0f
    /** Luna went out of sight since the chat started. */
    private var away = false
    /** The voice is sounding right now; someone talking over it has to be louder than its bleed. */
    private val playing = MutableStateFlow(false)
    /** What the voice has been given to say of the reply, to tell its echo from someone cutting in. */
    private var voiced = ""
    /** The chained chat's barge-in settings, read once per chat; null outside one. */
    private var bargeIn: Deferred<BargeInSettings>? = null
    /** This turn's listen over the voice wouldn't open the microphone; the next turn asks it again. */
    private var micRefusedOver = false
    /** The last hold was one nobody talked through, the voice's own echo or a knock ([heardOver]). */
    private var echoHeld = false
    /**
     * Holds nobody talked through in this turn's reply, streamed or read out after (#264); counted for the turn, so a
     * reply that moves from the speech socket to being read out doesn't start over.
     */
    private var echoHolds = 0

    /** The phone's own recognizer listening in the voice chat now ([hearOnDevice]), for Send now. */
    @Volatile private var chatRecognizer: DeviceDictation? = null
    /** No recognizer on the phone could start in this chat: it listens with the recording from here. */
    private var chatRecognizerFailed = false

    /** The chained chat running, whose microphone Mute holds shut; null outside one. */
    private var chained: Job? = null
    private var chainedAudio: (() -> Unit)? = null

    /**
     * [pauseMs] is how long a quiet spell after speech has to last before it's sent. [opener]: a call the agent placed,
     * which the voice opens by saying why.
     */
    fun startChat(
        session: ChatSession,
        gateway: GatewayUrl,
        profile: String?,
        pauseMs: Long = VoiceActivity().silenceMs,
        opener: CallReason? = null,
        ringback: Boolean = false,
        /** Settings read now, and what a call the agent placed brings (LiveCallExtras). */
        extras: LiveCallExtras = LiveCallExtras(),
    ) {
        if (chatJob?.isActive == true) return
        // A voice chat is a spoken request: the chat's later turns may be read aloud (LaterRepliesAloud).
        LaterRepliesInput.spoken(session)
        cancelDictation()
        // The voice chat has the speaker now.
        stopReading(user = false)
        // Connecting while it checks for a live call: nothing listens yet, so Mute isn't offered until it does.
        val inputMode = options.inputMode
        _chat.value = VoiceChatState(VoicePhase.Connecting, inputMode = inputMode)
        // The press that started a press-to-talk chat records at once.
        talkGate.reset(arm = inputMode != VoiceInputMode.Automatic)
        stoppedByUser = false
        endedElsewhere = false
        endNotice = null
        endedByTyping = false
        chatGateway = gateway
        roomFloor = 0f
        lastListenQuiet = false
        noSpeechStream = null
        // A new chat listens over its replies afresh, even one that starts by answering a question already asked.
        echoHolds = 0
        output.reset()
        chatRecognizerFailed = false
        away = false
        var windingDown = emptyList<Job>()
        val job = scope.launch(start = CoroutineStart.LAZY) {
            var ringing: Job? = null
            // A phone call ringing or on pauses this chat until it ends (Settings › Voice; PhoneCallPause).
            val phoneCalls = launch { LiveCalls3Platform.otherCall.collect { onOtherCall(it && options.pauseForPhoneCalls) } }
            // Live notes gives this chat the microphone and takes it back when it ends (LiveNotesKeep.kt).
            dev.hermeskotlin.core.livenotes.LiveNotesMic.claim(this@VoiceController)
            try {
                // Inside the try, so an End while it waits still puts the panel back. One that hasn't ended by then
                // is stuck, and no later chat waits on it again.
                if (withTimeoutOrNull(WIND_DOWN_MS) { windingDown.joinAll() } == null) VoiceChats.forget(windingDown)
                ringing = if (ringback) launch {
                    try {
                        while (isActive) {
                            player.playRingback()
                            delay(3_000)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // A connection cue must never prevent the call.
                    }
                } else null
                // Asked while the live check goes on: a chained chat needs it before its first listen.
                val talkOver = async { audio.bargeIn(gateway, profile) }
                // The words the phone's recognizer expects, and the profile's stop phrases (Listening2).
                launch {
                    Listening2.prepare(gateway, profile, listening.prefs)
                    Listening2.refreshGatewaySettings(gateway, profile)
                }
                // Settings › Voice › Live calls off: the chained chat, whatever the profile picked.
                if (options.liveCalls && startLive(session, gateway, profile, opener, extras) { ringing?.cancelAndJoin() }) {
                    talkOver.cancel()
                    return@launch
                }
                ringing?.cancelAndJoin()
                // Settings › Voice › Check before listening: the gateway, speech-to-text and text-to-speech (VoicePreflight).
                if (options.preflight && extras.incomingSystemCallId == null && !preflightPassed(gateway, profile)) {
                    talkOver.cancel()
                    return@launch
                }
                // An answered system call can't carry the chained voice: it's handed to the app, or the chat ends.
                if (!handOffToChained(extras, talkOver)) return@launch
                converseChained(session, gateway, profile, pauseMs, opener, talkOver, extras)
            } finally {
                ringing?.cancel()
                phoneCalls.cancel()
                dev.hermeskotlin.core.livenotes.LiveNotesMic.release(this@VoiceController)

                // Also a chat ended before it found its mode (End during the status check). An ending the person
                // chose needs no explanation; one forced by an error keeps it, and one ended by a chat started on
                // another screen says so. A newer chat keeps its own.
                // Looked up past the cancel that ended it, before it's known whose panel this is. Without the catalogue
                // (Android host tests have no resources) it ends as if hung up, as before.
                val why = when {
                    outputEnded === coroutineContext.job -> withContext(NonCancellable) { headsetLostLine() }.also { outputEnded = null }
                    endedElsewhere -> withContext(NonCancellable) { runCatching { getString(Res.string.voice_error_ended_elsewhere) }.getOrNull() }
                    endedByTyping -> withContext(NonCancellable) { runCatching { getString(Res.string.listen_ended_typed) }.getOrNull() }
                    else -> null
                }
                if (chatJob == null || chatJob === coroutineContext.job) {
                    _chat.update { VoiceChatState(error = why ?: it.error.takeUnless { stoppedByUser } ?: endNotice, calls3 = it.calls3.afterChat()) }
                }
            }
        }
        chatJob = job
        // One chat at a time, app-wide. This one counts as on first, so another screen's, ending at once inside
        // endOthers on the main thread, leaves the call service up for it. It routes only once every earlier one (this
        // screen's last, still winding down, too) has let its route and microphone go.
        VoiceChats.started(job, this) {
            endedElsewhere = true
            stopChat()
        }
        windingDown = VoiceChats.endOthers(this, job)
        // Held now, on the tap: Android only lets the microphone go to the background from the foreground.
        held = keepAlive?.hold(
            onEnd = ::stopChat,
            onLost = {
                held = false
                // Refused after the app already went away: it can't listen from there.
                if (away) stopChat()
            },
        ) == true
        // The call's notification says how the chat is going, and its Mute and tap work it (VoiceCallNotice).
        if (held && keepAlive != null) {
            keepAlive.controls(onMute = { on -> if (_chat.value.muted != on) toggleMute() }, onOpen = { VoiceCallTaps.tap() })
            // Worded only where a notification shows it (Android's call service), not for every keep-alive.
            if (keepAlive.showsNotices) {
                val startedAt = Clock.System.now().toEpochMilliseconds()
                val notices = scope.launch { showVoiceCallNotices(chat, session.state, keepAlive, startedAt) { options.captionsInNotification } }
                job.invokeOnCompletion { notices.cancel() }
            }
        }
        // After the hold, so a chat that can't start (its screen closing) still lets it go.
        job.invokeOnCompletion {
            VoiceChats.ended(job)
            if (chatJob === job || chatJob == null) held = false
            // The call service is one for all: up while a chat is on, here or on another screen, and let go once none
            // is, by whichever ends last, whether or not it's still this screen's newest.
            if (!VoiceChats.on) keepAlive?.release()
        }
        job.start()
    }

    /** Desktop's chained voice chat: listen, send what you said, read the reply aloud, until it ends. */
    private suspend fun converseChained(
        session: ChatSession,
        gateway: GatewayUrl,
        profile: String?,
        pauseMs: Long,
        opener: CallReason?,
        settings: Deferred<BargeInSettings>,
        extras: LiveCallExtras = LiveCallExtras(),
    ) = coroutineScope {
        // Only talk-over needs call audio, for its echo cancelling. The route is settled before the first listen or
        // the opener, since changing it under a recording or a voice clips them. A gateway that can't say has
        // talk-over on, so it gets call audio.
        val talkOverOn = settings.await().enabled
        // A headset with a microphone takes the chat as a call, talk-over on or not; what it plays through going away
        // ends the chat rather than moving it to the phone's speaker (VoiceHeadsetRouting).
        val chat = chatJob
        val headsets = player as? VoiceHeadsetAudio
        val openAudio: () -> (() -> Unit) = {
            headsets?.chainedChatAudio(talkOverOn, options.headsetCallAudio) { outputLost(chat) }
                ?: if (talkOverOn) player.chainedChatAudio() else ({})
        }
        var route: (() -> Unit)? = openAudio()
        // A car's call channel takes a moment to open: the first words wait for it.
        headsets?.awaitRoute()
        if (headsets?.headsetMicUnavailable() == true && !micNoticeShown) {
            micNoticeShown = true
            _chat.update { it.copy(error = headsetMicUnavailableLine()) }
        }
        // One close for the chat, whatever Talk let go and took again meanwhile.
        val closeAudio: () -> Unit = { route?.let { route = null; it() } }
        talkRoute = closeAudio to { if (route == null) route = openAudio() }
        chainedAudio = closeAudio
        // Music or a podcast stays paused from the first listen to the end, not only while the microphone is open.
        val focus = recorder.holdAudioFocus()
        appScope.launch { audio.ttsLease(gateway, active = true, profile) }
        // The first listen needs speech-to-text: a local model loads now rather than inside its timeout.
        appScope.launch { runCatching { audio.sttLease(gateway, profile) } }
        bargeIn = settings
        micRefusedOver = false
        ListeningMeters.started(this)
        // A soft tone now and then while the agent works in silence (Settings › Voice).
        val tone = launch { stillWorkingTone({ listening.prefs }, _chat, playing, player) }
        val running = coroutineContext.job
        chained = running
        // Not a live call after all: it's this chat, and Mute is offered from here.
        _chat.update { if (it.phase == VoicePhase.Connecting) it.copy(phase = VoicePhase.Listening) else it }
        // The own-voice gate, room asides and the memory review count this chat from here (handsfree4).
        handsfree4.chatStarted(this, _chat, session, profile, options)
        var failures = 0
        var cutIn: String? = null
        try {
            currentCoroutineContext().ensureActive()
            if (extras.incomingSystemCallId != null) extras.onIncomingReady()
            if (opener != null) {
                val said = opener.spokenOpener()
                _chat.update { it.copy(phase = VoicePhase.Speaking, caption = said, captionIsVoice = true) }
                speak(said, gateway, profile, extras.prepared, extras.clock)
            }
            while (currentCoroutineContext().isActive) {
                // Talk's request dropped by End: Ready again for the next.
                val turn = try {
                    converseTurn { converseOnce(session, gateway, profile, VoiceActivity(silenceMs = pauseMs), cutIn) }
                } finally {
                    withContext(NonCancellable) { stopNarration() }
                } ?: continue
                cutIn = null
                when (turn) {
                    is Turn.CutIn -> {
                        failures = 0
                        cutIn = turn.transcript
                    }
                    Turn.End -> break
                    Turn.Done -> failures = 0
                    // Nobody spoke: nothing failed, nor came right. The last error stays on show meanwhile.
                    Turn.Quiet -> Unit
                    Turn.Failed -> {
                        // A provider that keeps failing would loop forever; give up after a few in a row.
                        if (++failures >= MAX_FAILURES) break
                        delay(RETRY_PAUSE_MS)
                    }
                }
            }
        } finally {
            tone.cancel()
            handsfree4.chatEnded(appScope, options)
            // A line it ended in the middle of is offered on the next call in this conversation.
            output.chatEnded(session.state.value.storedSessionId)
            bargeIn = null
            ListeningMeters.ended(this)
            // A newer chat may have started while this one wound down; it keeps its own.
            if (chained === running) chained = null
            // The sound for what was said goes with the chat, and before the audio it plays on.
            withContext(NonCancellable) { gotIt?.cancelAndJoin() }
            gotIt = null
            appScope.launch { audio.ttsLease(gateway, active = false, profile) }
            if (chainedAudio === closeAudio) chainedAudio = null
            if (talkRoute?.first === closeAudio) talkRoute = null
            closeAudio()
            focus()
        }
        settings.cancel()
    }

    /**
     * Luna went out of sight. Dictation stops; a voice chat carries on when it's held up, like a call, and stops
     * otherwise, since Android doesn't let the app listen from the background. Read aloud carries on when it's held
     * up, like music (Android blocks listening in the background, not playing), and stops otherwise.
     */
    fun onBackground() {
        away = true
        outOfSight = true
        cancelDictation()
        if (!readingHeld) stopReading(user = false)
        if (!held) stopChat()
        // Push to talk or Talk waiting for a press goes with Luna, so the buttons go back to music, unless it's to keep
        // them out of sight (Settings › Voice › Earphone button in the background).
        else if (_chat.value.waitingToTalk && !options.backgroundButton) stopChat()
    }

    /** Luna is in sight again. */
    fun onForeground() {
        outOfSight = false
    }

    /**
     * Runs a GPT-Live call when the profile picked it and it can start; false to fall back to the chained chat
     * (another mode, no OpenAI key on the gateway, an older gateway, or no WebRTC on this device).
     */
    private suspend fun startLive(
        session: ChatSession,
        gateway: GatewayUrl,
        profile: String?,
        opener: CallReason?,
        extras: LiveCallExtras,
        onConnectionResult: suspend () -> Unit,
    ): Boolean {
        val calls = liveCalls ?: return false
        val incomingId = extras.incomingSystemCallId
        val incoming = keepAlive?.incomingLiveCall
        // A call the agent placed asked while it rang; a system call hung up meanwhile ends the chat here.
        val status = extras.ringStatus(gateway, profile)?.let { ApiResult.Success(it) }
            ?: resolveWhileCallIsPresent(incomingId.takeIf { incoming != null }, incoming) { audio.voiceLiveStatus(gateway, profile) }
            ?: return true.also { _chat.update { it.copy(error = keepAlive.incomingCallError(incomingId)) } }
        if (status !is ApiResult.Success || !status.value.live) return false
        val call = calls.create() ?: return false
        // Kept under the chat's verified account and session; it opens with that session's earlier calls.
        val setup = liveCallMemory(liveTranscripts?.takeIf { extras.memory }, gateway, session.state.value.storedSessionId, LiveTranscripts.Device.Phone)
        val callStartedAt = liveCallNowSeconds()
        _chat.value = VoiceChatState(
            VoicePhase.Connecting, live = true, error = setup.notice, audioOutput = call.audioOutput,
            calls3 = LiveCalls3View(startedAt = callStartedAt, otherCall = _chat.value.calls3.otherCall),
        )
        var systemCall: LiveSystemCall? = null
        val conversation = LiveConversation(
            call, session, _chat, deviceLock, opener?.liveOpener(),
            onConnectionResult = {
                extras.clock?.played()
                onConnectionResult()
            },
            recording = setup.recording,
            earlier = setup.earlier,
            photos = voicePhotos,
            silenceSeconds = extras.silenceSeconds,
            now = liveClock,
            onReady = {
                systemCall?.activate()
                currentCoroutineContext().ensureActive()
                if (incomingId != null) extras.onIncomingReady()
            },
            // A dropped connection dials the same call again as a new session (LiveRedial.kt).
            redial = gatewayLiveRedial(calls::create, audio, recorder, gateway, profile, setup.recording?.authority, appScope) { next ->
                if (systemCall != null) next.useSystemAudioRouting() else _chat.update { it.copy(audioOutput = next.audioOutput) }
            },
            // Round 3 (LiveCalls3.kt): the cap, follow-ups, still-there, standby, parallel tasks, the link's sounds.
            calls3 = extras.calls3.forCall(),
            tasks = liveTaskDeskFor(extras.calls3, gateway, profile, liveClock),
            sounds = ::liveSound,
            spoken4 = { options.spoken4 },
        )
        liveAppMuted = false
        liveSystemMuted = false
        live = conversation
        // Music in the gaps and the screen off at the ear, while the call runs (LiveCallSidecars.kt).
        val sidecars = scope.liveCallSidecars(_chat, extras.calls3, liveClock)
        var error: String? = null
        try {
            systemCall = registerSystemCall(conversation, call, session, opener, extras)
            // A system call hung up or timed out while it was being taken: no separate conversation starts.
            if (incomingId != null && systemCall == null) {
                error = keepAlive.incomingCallError(incomingId)
                    ?: if (incoming?.value == incomingId) getString(Res.string.live_calls_system_activation) else null
                return true
            }
            error = conversation.run {
                call.connect { offer ->
                    // Sent only on the sign-in its account was read for.
                    when (val answer = audio.startVoiceLive(gateway, offer, conversation.history(), profile, authority = setup.recording?.authority)) {
                        is ApiResult.Success -> conversation.answered(answer.value).ifBlank { error(getString(Res.string.voice_error_live_no_answer)) }
                        else -> error(liveFailure(answer))
                    }
                }
            }
        } finally {
            sidecars.cancel()
            systemCall?.close()
            conversation.close()
            // Its length, cost and why it ended for the panel; its span and (when kept) its words for the chat.
            val summary = conversation.summary()
            keepLiveCall(appScope, session, summary, callStartedAt, conversation.spoken(), extras.calls3)
            handsfree4.liveCallEnded(appScope, profile, conversation.spoken(), options)
            // A session billed on Nous credits ends with the call.
            releaseLiveSession(audio, appScope, gateway, profile, conversation.answer)
            // A chat started again on this screen meanwhile has its own call and panel; this one leaves them be.
            if (live === conversation) live = null
            val mine = currentCoroutineContext().job
            // The call's last transcript pieces were tried once more as it ended; any still unsaved are said.
            val unsaved = if (setup.recording?.saved == false) withContext(NonCancellable) { transcriptTailUnsaved() } else null
            if (chatJob == null || chatJob === mine) {
                endNotice = unsaved
                _chat.value = VoiceChatState(
                    error = listOfNotNull(error.takeUnless { stoppedByUser }, unsaved).joinToString(" ").ifEmpty { null },
                    calls3 = LiveCalls3View(summary = summary),
                )
            }
        }
        return true
    }

    /**
     * Registers the live call with Android's call controls when the chat is held up like a call (and the setting is on,
     * which the keeper checks), or takes over the system call that rang for it; null for neither.
     */
    private suspend fun registerSystemCall(
        conversation: LiveConversation,
        call: dev.hermeskotlin.core.voice.LiveCall,
        session: ChatSession,
        opener: CallReason?,
        extras: LiveCallExtras,
    ): LiveSystemCall? {
        val incomingId = extras.incomingSystemCallId
        if (!held || (opener != null && incomingId == null)) return null
        val onMute: (Boolean) -> Unit = { muted ->
            if (live === conversation) {
                liveSystemMuted = muted
                updateLiveMute(conversation)
            }
        }
        val onEnd: () -> Unit = { if (live === conversation) stopChat() }
        val registered = if (incomingId != null) {
            keepAlive?.attachIncomingLiveCall(incomingId, onMute, onEnd)
        } else {
            val name = extras.callName ?: session.state.value.title?.takeIf { it.isNotBlank() } ?: "Luna"
            keepAlive?.registerLiveCall(name, onMute, onEnd)
        } ?: return null
        call.useSystemAudioRouting()
        _chat.update { it.copy(systemCall = true, audioOutput = registered.audioOutput) }
        return registered
    }

    /** An answered system call goes on in the app's chained voice: handed off, or the chat ends (false). */
    private suspend fun handOffToChained(extras: LiveCallExtras, talkOver: Deferred<BargeInSettings>): Boolean {
        val id = extras.incomingSystemCallId ?: return true
        val incoming = keepAlive?.incomingLiveCall
        val settings = resolveWhileCallIsPresent(id.takeIf { incoming != null }, incoming) { talkOver.await() }
        if (settings != null && keepAlive?.handOffIncomingCallToApp(id) == true) return true
        _chat.update { it.copy(error = keepAlive.incomingCallError(id)) }
        talkOver.cancel()
        return false
    }

    /** Turns the microphone off or on in a live call, or in a chained voice chat. */
    fun toggleMute() {
        val conversation = live
        if (conversation != null) {
            // Android's mute is undone where it was set (the headset, the watch); this one only flips the app's own.
            if (!liveSystemMuted) liveAppMuted = !liveAppMuted
            updateLiveMute(conversation)
        } else if (chained != null) {
            // Chained chat: every listen waits while it's set, and one in flight is cut off. Not while the chat still
            // checks for a live call, which would start unmuted.
            _chat.update { it.copy(muted = !it.muted) }
        }
    }

    /** A tap on a live call: one on standby comes back, and a still-there check is answered. */
    fun wakeLive() {
        live?.wake()
    }

    /** What a phone call did to this chat's mute, to put back when it ends ([onOtherCall]). */
    private var mutedBeforeCall: Boolean? = null

    /**
     * A phone call rings or is on ([on]), or ended: the chat goes quiet and stops listening until it ends (R3-13-5,
     * Hermes Live's onOtherCall). A live call is muted and what it has to say waits; a chained chat holds its listens,
     * as Mute does, and stops what it's saying.
     */
    internal fun onOtherCall(on: Boolean) {
        if (on == _chat.value.calls3.otherCall) return
        val conversation = live
        if (on) {
            mutedBeforeCall = _chat.value.muted
            conversation?.otherCall(true)
            if (conversation == null && chained != null) {
                _chat.update { it.copy(muted = true) }
                skipSpeech(user = false)
            }
        } else {
            conversation?.otherCall(false)
            if (conversation == null && chained != null) _chat.update { it.copy(muted = mutedBeforeCall ?: false) }
            mutedBeforeCall = null
        }
        _chat.update { it.copy(calls3 = it.calls3.copy(otherCall = on)) }
    }

    /** The preflight before a chained chat listens; false, with what failed on the panel, when a part doesn't answer. */
    private suspend fun preflightPassed(gateway: GatewayUrl, profile: String?): Boolean {
        val failed = voicePreflight(GatewayVoicePreflight(audio, gateway, profile), deviceVoice = options.deviceSpeech) ?: return true
        val said = voicePreflightText(failed, preflightServer(gateway))
        _chat.update { it.copy(error = said, calls3 = it.calls3.copy(preflightFailed = said)) }
        return false
    }

    /** A live call's short sounds, on the voice's own channel (VoiceCue tones). */
    private fun liveSound(sound: dev.hermeskotlin.core.voice.LiveCallSound) {
        scope.launch { playLiveCallTone(player, sound) }
    }

    private fun updateLiveMute(conversation: LiveConversation) {
        val muted = liveAppMuted || liveSystemMuted
        if (_chat.value.muted != muted) conversation.setMuted(muted)
        _chat.update { it.copy(muted = muted, mutedBySystem = liveSystemMuted) }
    }

    fun stopChat() {
        stoppedByUser = true
        chatJob?.cancel()
        chatJob = null
        chainedAudio?.let { chainedAudio = null; it() }
    }

    /**
     * Repeat: plays the last spoken line again from the audio kept of it, without asking the gateway again, while the
     * chained chat waits for you ([canRepeatNow]). The agent hears with the next turn that it was replayed.
     */
    fun repeatLast() {
        val chat = chained ?: return
        val line = output.kept ?: return
        if (!canRepeatNow(_chat.value)) return
        output.replayed = true
        scope.launch(chat) { repeatSpokenLine(line, _chat, playing, player) }
    }

    /** Cuts the reply being read aloud and listens again. */
    fun skipSpeech(user: Boolean = true) {
        if (user && options.spoken4.stopHold && (speechJob?.isActive == true || narration?.isActive == true)) {
            dev.hermeskotlin.core.voice.StopHolds.stopped()
            narration?.cancel()
        }
        speechJob?.cancel()
    }

    /**
     * Sends what's been said so far without waiting for the pause, where noise keeps the recording from
     * hearing one (a car, wind; #185). Only while the chained chat listens: a live call has no recording.
     */
    fun sendNow() {
        // Push to talk and Talk: the one button talks or sends.
        if (_chat.value.pressToTalk) return talk()
        // As the button shows: once it has heard you, so the recording is under way and has something to send.
        if (!canSendNow(_chat.value) || chatJob?.isActive != true) return
        // The phone's own recognizer, where the chat listens with it ([VoiceListening]), or the recording.
        chatRecognizer?.finish() ?: recorder.finish()
    }

    fun dismissChatError() = _chat.update { it.copy(error = null, calls3 = it.calls3.copy(summary = null, preflightFailed = null)) }

    /**
     * The voice screen's Hands-free / Push to talk / Talk choice, mid-chat: the chained chat takes what's said the new
     * way from its next recording. Switching to Hands-free wakes the wait for a press and sends a press-held
     * recording already under way. Live calls have no such modes.
     */
    fun switchInputMode(mode: VoiceInputMode) {
        val now = _chat.value
        if (chatJob?.isActive != true || now.live || now.inputMode == mode) return
        _chat.update { it.copy(inputMode = mode) }
        if (mode == VoiceInputMode.Automatic) {
            talkGate.resumeHandsFree()
            if (now.talking) {
                talkGate.sendPending.value = true
                recorder.finish()
            }
        }
    }

    /** At Ready, press to record. While recording, press to send. Over a reply, Push to talk cuts in and Talk skips. */
    fun talk() {
        val now = _chat.value
        if (chatJob?.isActive != true || !now.pressToTalk || now.muted) return
        when {
            now.waitingToTalk -> talkGate.press()
            now.talking -> {
                // A recorder forgets a finish that came before it listened: it's passed on once it does.
                talkGate.sendPending.value = true
                recorder.finish()
            }
            now.inputMode == VoiceInputMode.PushToTalk && (now.phase == VoicePhase.Speaking || now.phase == VoicePhase.Thinking) -> talkGate.press()
            now.inputMode == VoiceInputMode.Talk && now.phase == VoicePhase.Speaking -> skipSpeech()
        }
    }

    /** End: in Talk, a request under way is dropped and the chat is Ready again; at Ready, or in any other voice, it ends. */
    fun end() {
        val request = talkRequest
        if (request != null && request.isActive && !_chat.value.waitingToTalk) request.cancel() else stopChat()
    }

    /** Narrates the turn sent at message [sentAt] in [within], the turn's own scope, so it ends with the turn. */
    private fun startNarration(within: CoroutineScope, session: ChatSession, sentAt: Int, gateway: GatewayUrl, profile: String?) {
        narration?.cancel()
        narration = within.launch { narrateTurn(session.state, sentAt, say = { line -> sayLine(line, gateway, profile) }, progressWords = voice4.progressWords(session.state, sentAt, profile, options)) }
    }

    /** Stops the narration, waiting for a line being said to stop, so the reply's voice never plays over it. */
    private suspend fun stopNarration() {
        val running = narration ?: return
        narration = null
        running.cancelAndJoin()
    }

    /**
     * Says one narration [line] with the reply's own voice, made once and played from then on; what This phone's Kokoro
     * or a speech server that's down can't make, the phone's own voice says (voicefix4).
     */
    private suspend fun sayLine(line: String, gateway: GatewayUrl, profile: String?) {
        val key = "$gateway\n${profile.orEmpty()}\n$line"
        if (options.spoken4.stopHold) dev.hermeskotlin.core.voice.StopHolds.awaitClear()
        val made = narrationClips[key]?.let { ApiResult.Success(it) } ?: audio.speak(gateway, line, profile)
        val voice = voicefix4LineVoice(made, (player as? DeviceSpeech)?.takeIf { options.deviceSpeech })
        if (voice is Voicefix4LineVoice.Silent) return
        if (voice is Voicefix4LineVoice.Clip) narrationClips[key] = voice.audio
        _chat.update { if (it.phase == VoicePhase.Thinking) it.copy(caption = line, captionIsVoice = true) else it }
        // The phone's own voice to someone cutting in, as the reply is.
        voiced = line
        playing.value = true
        try {
            when (voice) {
                is Voicefix4LineVoice.Clip -> player.play(voice.audio)
                is Voicefix4LineVoice.Device -> voiceOutput3SayOnDevice(voice.device, line, listening.prefs, gateway, profile)
                Voicefix4LineVoice.Silent -> Unit
            }
        } finally {
            playing.value = false
        }
    }

    /** One turn; in Talk, one End can drop (null), leaving the chat going. */
    private suspend fun converseTurn(turn: suspend () -> Turn): Turn? {
        if (_chat.value.inputMode != VoiceInputMode.Talk) return turn()
        return coroutineScope {
            val request = async { turn() }
            talkRequest = request
            try {
                request.await()
            } catch (e: CancellationException) {
                // The chat ending goes on ending; End only dropped this request.
                currentCoroutineContext().ensureActive()
                null
            } finally {
                if (talkRequest === request) talkRequest = null
            }
        }
    }

    /** Push to talk and Talk wait here for a press, the microphone shut; Talk lets its audio go meanwhile. */
    private suspend fun awaitTalk(): Boolean {
        val letGo = _chat.value.inputMode == VoiceInputMode.Talk
        // Talk at Ready has let its audio go, so nothing else hears the earphones go: they ending it here keeps the next
        // reply off the phone's speaker (TalkEarphones.kt).
        val earphones = if (letGo) talkEarphonesWatch(player, chatJob, ::outputLost) else null
        val pressed = try {
            talkGate.awaitPress(handsFree = { !_chat.value.pressToTalk }) {
                // Out of sight, waiting stays only to keep the earphones' button (Settings › Voice).
                if (outOfSight && !options.backgroundButton) stopChat()
                if (letGo) talkRoute?.first?.invoke()
                _chat.update { it.copy(phase = VoicePhase.Listening, waitingToTalk = true, talking = false, level = 0f, hearing = false, working = null, bargeIn = false) }
            }
        } finally {
            earphones?.invoke()
        }
        _chat.update { it.copy(waitingToTalk = false) }
        talkRoute?.second?.invoke()
        (player as? VoiceHeadsetAudio)?.awaitRoute()
        return pressed
    }

    /**
     * What [chat] was playing through went away. Its sound has stopped already; the chat ends, saying why, rather than
     * going on from the phone's speaker.
     */
    private fun outputLost(chat: Job?) {
        scope.launch {
            if (chat == null || chatJob !== chat) return@launch
            // The chat ends first, its audio closed, before anything suspends; its own end says why.
            outputEnded = chat
            chat.cancel()
            chatJob = null
            chainedAudio?.let { chainedAudio = null; it() }
        }
    }

    /** Push to talk over the voice: a press holds it, and what's said up to the press on Send is what cut in. */
    private suspend fun talkOver(activity: VoiceActivity, tripped: CompletableDeferred<Unit>): Recording? {
        if (_chat.value.inputMode != VoiceInputMode.PushToTalk) return null
        talkGate.nextPress()
        val now = _chat.value
        if (now.inputMode != VoiceInputMode.PushToTalk || now.muted) return null
        _chat.update { it.copy(talking = true) }
        try {
            return unlessMuted({ null }) {
                if (_chat.value.inputMode != VoiceInputMode.PushToTalk) return@unlessMuted null
                tripped.complete(Unit)
                recorder.record(talkActivity(activity), onLevel = { level ->
                    if (talkGate.takeSend()) recorder.finish()
                    _chat.update { it.copy(level = level) }
                })
            }
        } finally {
            _chat.update { it.copy(talking = false) }
        }
    }

    /**
     * One turn of the conversation, and how it went. [cutIn] is what someone said over the last reply, which
     * this turn sends instead of listening first.
     */
    private suspend fun converseOnce(
        session: ChatSession,
        gateway: GatewayUrl,
        profile: String?,
        activity: VoiceActivity,
        cutIn: String?,
    ): Turn {
        // Each turn listens over its reply afresh, a turn that starts on a question already asked included.
        echoHolds = 0
        // The microphone that wouldn't open last turn is asked again: a single failure costs its own turn, never the
        // rest of the chat.
        micRefusedOver = false
        val turnContext = currentCoroutineContext()
        // Hermes already waits on an answer (the chat opened from a call for one): that comes first, then the rest of
        // its turn, whose reply follows the last prompt.
        if (cutIn == null && session.state.value.inputRequests.any(VoiceAnswers::canAsk)) {
            val from = session.state.value.messages.indexOfLast { it is ChatMessage.User } + 1
            return finishTurn(session, from, gateway, profile, activity, streamed = false)
        }
        // What was said over the last reply was heard and written down already.
        val heardWords = cutIn ?: when (val heard = hear(gateway, profile, activity)) {
            Heard.Broken -> return Turn.End
            Heard.Silence -> return Turn.Quiet
            Heard.Unclear -> return Turn.Failed
            is Heard.Words -> heard.text.also {
                if (isVoiceStopCommand(it)) return Turn.End
                // "Stop talking" with nothing to stop, or "cancel that task": the chat listens again (VoiceControlPhrase).
                voiceControlPhrase(it)?.let { control ->
                    if (control == VoiceControlPhrase.CancelTask && session.state.value.running) appScope.launch { session.interrupt() }
                    return Turn.Done
                }
            }.let { said -> handsfree4.admit(said, options, _chat.value.pressToTalk, ::showHandsfree4Note) ?: return Turn.Quiet }
        }
        val route = dev.hermeskotlin.core.voice.spoken4Route(heardWords, options.spoken4.prefixRules)
        val transcript = route?.text ?: heardWords
        if (transcript.isBlank()) return Turn.Done
        if (options.spoken4.goAhead && dev.hermeskotlin.core.voice.GoAheadCheck.needsConfirmation(heardWords, route) &&
            !confirmSpoken4(transcript, gateway, profile, activity)
        ) return Turn.Done
        // "Set a timer for 5 minutes": done on the phone at once and said, with no turn through Hermes.
        instantCommandReply(transcript)?.let { said ->
            _chat.update { it.copy(phase = VoicePhase.Thinking, caption = said, captionIsVoice = true) }
            speak(said, gateway, profile)
            return Turn.Done
        }

        return spoken4WithRoute(session, route, failure = {
            val why = spoken4RouteError()
            _chat.update { it.copy(error = why) }
            Turn.Failed
        }) { routed ->
            sendChainedTurn(routed, gateway, if (routed === session) profile else routed.profile, activity, cutIn, transcript, turnContext)
        }
    }

    private suspend fun sendChainedTurn(
        session: ChatSession,
        gateway: GatewayUrl,
        profile: String?,
        activity: VoiceActivity,
        cutIn: String?,
        transcript: String,
        turnContext: kotlin.coroutines.CoroutineContext,
    ): Turn {
        _chat.update { it.copy(phase = VoicePhase.Thinking, caption = transcript.trim(), captionIsVoice = false) }
        val sentAt = session.state.value.messages.size
        voicedSoFar = ""
        voicedUntilAsked = false
        voiced = ""
        // Talk that reads only its own reply sends with a receipt, and isn't voiced as it's written (TalkOwnReply).
        val ownReply = TalkOwnReply.receiptFor(_chat.value, options, cutIn)
        // A Talk reply the watch reads (TalkWatchReply) isn't voiced here as it's written.
        talkOnWatch = TalkWatchReply.picked(_chat.value, player)
        val cut = coroutineScope {
            // The speech socket opens while the prompt goes out, so the first words don't wait for it.
            val opening = async { if (ownReply == null && !voice4.digests(options) && !talkOnWatch) openSpeech(gateway, profile) else null }
            val sent = try {
                // How the last spoken line played goes with this turn (VoiceOutputLine).
                session.voiceTurnNote = output.noteForNextTurn(audio, gateway, profile, session.state.value.storedSessionId)
                // What was said over a reply replaces it: a turn still running stops first.
                val photos = voicePhotos.forWords(transcript)
                // Said aloud, so it runs on the profile's voice chat model (`voice_turn`).
                val went = if (cutIn != null) {
                    session.stopAndSubmit(transcript, photos, voiceTurn = true).outcome == SendOutcome.Sent
                } else if (ownReply != null) {
                    session.submitForTalk(transcript, photos, ownReply) == SendOutcome.Sent
                } else {
                    session.submit(transcript, photos, voiceTurn = true) == SendOutcome.Sent
                }
                // Not sent: the photos go back to the tray for the next try.
                if (!went) voicePhotos.restore(photos)
                went
            } catch (e: Throwable) {
                closeUnused(opening)
                throw e
            }
            if (!sent) {
                _chat.update { it.copy(error = session.state.value.error ?: getString(Res.string.voice_error_send)) }
                closeUnused(opening)
                return@coroutineScope null
            }
            // The wait for the reply is said, not silent (Settings › Voice › Spoken progress).
            if (options.narration || options.voice4.spokenProgressFromModel) startNarration(CoroutineScope(turnContext), session, sentAt, gateway, profile)
            // Locked, the reply's output plays silence from its first words to its first sound (voice4, off by default).
            voice4.primeWhenReplyLands(CoroutineScope(turnContext), session.state, sentAt, options)
            overVoice(session, gateway, profile, activity) { voiceAsWritten(session, sentAt, opening) }
        } ?: return Turn.Failed
        val voiced = when (cut) {
            is Cut.Over -> return cut.turn
            is Cut.Done -> cut.value
        }
        // Skipped while the agent is still at work: listen again now rather than once it's done. Anything it then
        // waits on is asked at the start of the next turn.
        if (voiced == Voiced.Skipped) return Turn.Done
        return finishTurn(session, sentAt, gateway, profile, activity, streamed = voiced == Voiced.Yes, ownReply = ownReply)
    }

    private suspend fun confirmSpoken4(words: String, gateway: GatewayUrl, profile: String?, activity: VoiceActivity): Boolean = coroutineScope {
        val confirmation = Spoken4Decision(words)
        _chat.spoken4Show(confirmation)
        val answer = async {
            speak(spoken4ConfirmPrompt(), gateway, profile)
            while (currentCoroutineContext().isActive && !deviceLock.locked()) {
                when (val heard = hear(gateway, profile, activity)) {
                    is Heard.Words -> spoken4VoiceDecision(heard.text)?.let { return@async it }
                    Heard.Broken -> return@async false
                    else -> Unit
                }
            }
            false
        }
        try {
            withTimeoutOrNull(SPOKEN4_CONFIRM_MS) {
                select<Boolean> {
                    confirmation.result.onAwait { it }
                    answer.onAwait { it }
                }
            } == true && !deviceLock.locked()
        } finally {
            answer.cancel()
            _chat.spoken4Show(null)
        }
    }

    /** The reply once the prompt has gone, voiced as it's written where the gateway can. */
    private suspend fun voiceAsWritten(session: ChatSession, sentAt: Int, opening: Deferred<SpeechStream?>): Voiced {
        var handedOver = false
        try {
            // The turn starts once the gateway takes it.
            withTimeoutOrNull(TURN_START_MS) { session.state.first { it.running } }
            val stream = opening.await()
            handedOver = true
            // Voiced while it's written where the gateway can; otherwise read out once it's done.
            return speakAsWritten(stream, session, sentAt)
        } finally {
            // Not voiced after all (the chat ended first, or someone cut in): the socket doesn't stay open.
            if (!handedOver) closeUnused(opening)
        }
    }

    /** A speech socket that was opening for a reply that won't be voiced through it. */
    private suspend fun closeUnused(opening: Deferred<SpeechStream?>) = withContext(NonCancellable) {
        opening.cancel()
        runCatching { opening.await()?.close() }
    }

    /**
     * Runs [work], the agent at work or its voice, with the microphone open over it for someone cutting in, where
     * the profile has it on. [Cut.Done] with what [work] came to; [Cut.Over] with how the turn went when someone
     * talked over it.
     */
    private suspend fun <T> overVoice(
        session: ChatSession,
        gateway: GatewayUrl,
        profile: String?,
        activity: VoiceActivity,
        /** [work] is the reply's voice, whose echo can trip the microphone; false for the agent at work, which is silent. */
        voice: Boolean = true,
        work: suspend () -> T,
    ): Cut<T> = coroutineScope {
        val done = async { work() }
        var cut: Cut<T>? = null
        while (cut == null) {
            // Past a few holds where nobody went on talking, it's a speaker turned right up, its echo over every bar,
            // not a knock: the rest of this reply plays through, without the microphone (#264). With no voice playing
            // there's no echo, so someone can still cut in while the agent works.
            if (voice && echoHolds >= MAX_ECHO_HOLDS) {
                cut = Cut.Done(done.await())
                continue
            }
            val tripped = CompletableDeferred<Unit>()
            val over = async { listenOver(activity, tripped) }
            val someone = select {
                done.onAwait {
                    // The microphone is free again before the next listen takes it.
                    over.cancelAndJoin()
                    false
                }
                tripped.onAwait { true }
                // The microphone wouldn't open over the voice: this turn is heard without barge-in.
                over.onAwait { heard -> heard != null }
            }
            // Null when it was its own voice, or a knock: the voice went on where it held; listen again.
            cut = if (someone) {
                echoHeld = false
                heardOver(session, gateway, profile, done, over)?.let { Cut.Over(it) }.also {
                    // Not counted for a chat that was stopped meanwhile: a new one may have started its own count. Nor
                    // for a press with nothing said after it, which was no echo.
                    if (it == null && echoHeld && isActive && !_chat.value.pressToTalk) echoHolds++
                }
            } else {
                Cut.Done(done.await())
            }
        }
        cut
    }

    /**
     * Listens over the reply for someone cutting in, where the profile has it on; [tripped] completes the moment
     * they do. What they said once they pause, or null when nobody can cut in this turn.
     */
    private suspend fun listenOver(activity: VoiceActivity, tripped: CompletableDeferred<Unit>): Recording? {
        // Push to talk cuts in with a press, not by talking; Talk doesn't listen over the reply at all.
        if (_chat.value.pressToTalk) return talkOver(activity, tripped)
        val settings = bargeIn?.await() ?: return null
        // This phone's own say, beside the profile's: Settings › Voice, or the voice chat's sliders.
        if (!settings.enabled || !listening.prefs.listenCutIn || micRefusedOver) return null
        // Not with the sound for what was said still playing: it could pass for someone cutting in, or for the room.
        gotIt?.join()
        while (true) {
            // Muted: the microphone stays shut over the reply too, and listens again once unmuted.
            _chat.first { !it.muted }
            if (_chat.value.pressToTalk) return talkOver(activity, tripped)
            // What the user's own speech sounds like on this phone, so the bar stops where they can still clear it; and
            // this phone's noise line, which talking has to reach.
            val detector = BargeIn(settings.copy(gate = listening.prefs.listenNoiseLine), activity.silenceMs, roomFloor, recorder.speechLevel)
            var cut = false
            val heard = try {
                unlessMuted({ cut = true; null }) {
                    if (_chat.value.pressToTalk) {
                        cut = true
                        return@unlessMuted null
                    }
                    recorder.listenOver(
                        detector,
                        playing = { playing.value },
                        // Offered once the microphone listens, not before.
                        onListening = { _chat.update { it.copy(bargeIn = true) } },
                        onTrip = { tripped.complete(Unit) },
                        onLevel = { level -> _chat.update { if (it.phase == VoicePhase.Listening) it.copy(level = level) else it } },
                        // On the recorder's thread, before the frame goes to the detector: the line as the sliders
                        // set it now (cutting in turned off mid-reply holds it out of reach), and the meter.
                        onMeter = { level ->
                            val prefs = listening.prefs
                            detector.gate = if (prefs.listenCutIn) prefs.listenNoiseLine else Float.MAX_VALUE
                            ListeningMeters.frame(this, level, detector.trigger(playing.value).takeIf { prefs.listenCutIn }, quiet = !playing.value && !detector.tripped && !_chat.value.muted)
                        },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } finally {
                ListeningMeters.frame(this, 0f, null, quiet = false)
                if (detector.roomFloor > 0f) roomFloor = detector.roomFloor
                // Not offered once the microphone is closed again, as while a question is asked aloud.
                _chat.update { it.copy(bargeIn = false) }
            }
            // Mute or a mode change stopped this listen. Retry unless someone had already cut in.
            if (cut) {
                if (tripped.isCompleted) return null
                continue
            }
            // The microphone wouldn't listen over the voice: this reply goes on as without barge-in, and doesn't offer
            // it. Only until the next turn, which asks again.
            if (heard == null) micRefusedOver = true
            return heard
        }
    }

    /**
     * Someone seemed to talk over the reply. The voice holds at once, and what they say is heard to its end and
     * written down. When nobody went on talking once it held, it was the phone hearing its own voice (a speaker
     * turned right up), or a knock: null, and the voice goes on where it held, nothing lost. Otherwise the reply
     * stops, and the agent too if it's still at work, since what it's writing answers what came before; what they
     * said is the next turn, or "stop" ends the chat.
     */
    private suspend fun heardOver(session: ChatSession, gateway: GatewayUrl, profile: String?, reply: Deferred<*>, over: Deferred<Recording?>): Turn? {
        // Someone cut in: no more lines about the turn they cut.
        stopNarration()
        val overVoice = voiced
        // Held even when nothing plays, so a voice due to start waits; but only a voice that was sounding has an echo
        // that stops with it. Over the agent at work, what they said tells it.
        val held = player.hold(true) && playing.value
        val phase = _chat.value.phase
        _chat.update { it.copy(phase = VoicePhase.Listening, level = 0f, hearing = true) }
        try {
            val heard = over.await()
            if (held && heard?.heardSpeech != true) {
                // Nobody went on once it held: its own echo, or a knock. It goes on at once. What was heard is still
                // written down meanwhile, since a quick "stop" can be over before the voice held. Only a listen heard
                // to its end counts as an echo, not one Mute cut off.
                echoHeld = heard != null
                val chat = chatJob
                if (heard != null) scope.launch {
                    val words = (audio.transcribe(gateway, heard.bytes, heard.mimeType, profile) as? ApiResult.Success)?.value.orEmpty()
                    if (chat == null || chatJob !== chat) return@launch
                    if (isVoiceStopCommand(words)) return@launch stopChat()
                    // "Stop talking" or "cancel that task", over before the voice held: it stops all the same.
                    val control = voiceControlPhrase(words) ?: return@launch
                    if (control == VoiceControlPhrase.CancelTask && session.state.value.running) appScope.launch { session.interrupt() }
                    skipSpeech()
                }
                _chat.update { it.copy(phase = phase, level = 0f, hearing = false) }
                return null
            }
            val transcript = heard?.let {
                _chat.update { it.copy(phase = VoicePhase.Transcribing, level = 0f, hearing = false) }
                (audio.transcribe(gateway, it.bytes, it.mimeType, profile) as? ApiResult.Success)?.value?.trim()
            }.orEmpty()
            // Its own words heard back, compared with every stretch of the reply: off the main thread.
            suspend fun echo(words: String) = withContext(Dispatchers.Default) { isTtsEcho(words, overVoice) }
            // "Stop" said over the voice can come after some of its own words, and be over before it held.
            val stop = isVoiceStopCommand(transcript) ||
                isVoiceStopCommand(transcript.substringAfterLast(' ')) && echo(transcript.substringBeforeLast(' '))
            // "Stop talking" or "cancel that task" said over it: the voice stops and the chat goes on (VoiceControlPhrase).
            val control = if (stop) null else voiceControlPhrase(transcript)
            // A voice that held stops its echo with it, so someone went on talking; one that couldn't hold is told by
            // its words.
            val someone = !stop && control == null && transcript.isNotBlank() && (held || !echo(transcript))
            // Muted while it was written down: dropped, as in any other listen, and the voice goes on.
            if (!stop && !someone && control == null || _chat.value.muted) {
                _chat.update { it.copy(phase = phase, level = 0f, hearing = false) }
                return null
            }
            if (options.spoken4.stopHold && (stop || control != null)) dev.hermeskotlin.core.voice.StopHolds.stopped()
            reply.cancelAndJoin()
            playing.value = false
            _chat.update { it.copy(working = null) }
            // A cut-in's prompt stops the turn itself (stopAndSubmit), in order: a second stop sent alongside could land
            // after it and stop the new turn, or drop the prompt where it was queued behind the old one.
            if ((stop || control == VoiceControlPhrase.CancelTask) && session.state.value.running) appScope.launch { session.interrupt() }
            return when {
                stop -> Turn.End
                control != null -> Turn.Done
                else -> Turn.CutIn(transcript)
            }
        } finally {
            // Ended mid-hold (the chat stopped): the voice stops first, so letting go of it doesn't play a moment more.
            if (!currentCoroutineContext().isActive) withContext(NonCancellable) { reply.cancelAndJoin() }
            player.hold(false)
        }
    }

    /**
     * Waits for the turn running in [session] to end, answering aloud what it asks on the way, then reads its reply
     * (from message [from] on). [streamed]: the reply was voiced as it was written, up to where the turn stopped to
     * ask, so only what came after is read.
     */
    private suspend fun finishTurn(
        session: ChatSession,
        from: Int,
        gateway: GatewayUrl,
        profile: String?,
        activity: VoiceActivity,
        streamed: Boolean,
        ownReply: dev.hermeskotlin.core.chat.TalkReceipt? = null,
    ): Turn {
        val pointedAt = mutableSetOf<String>()
        var stopped = false
        while (true) {
            // The microphone listens over the agent at work, but not while it asks: that takes the microphone itself. Nor
            // while the turn waits on something said to be answered elsewhere ("unlock the phone"): what's said then
            // is about that, and a cut-in would stop the turn that's waiting.
            val chat = if (session.state.value.inputRequests.isNotEmpty()) {
                nextStop(session, pointedAt, ownReply)
            } else {
                when (val cut = overVoice(session, gateway, profile, activity, voice = false) { nextStop(session, pointedAt, ownReply) }) {
                    is Cut.Over -> return cut.turn
                    is Cut.Done -> cut.value
                }
            }
            val request = askable(chat)
            if (request != null) {
                stopped = true
                if (!askAloud(session, request, gateway, profile, activity)) return Turn.End
                _chat.update { it.copy(phase = VoicePhase.Thinking) }
                continue
            }
            // A password or a code is never said aloud, nor an approval taken from a locked phone: the turn waits,
            // and the voice says so once.
            val typed = chat.inputRequests.firstOrNull { it.id !in pointedAt }
            if (typed != null) {
                stopped = true
                pointedAt += typed.id
                val said = if (typed is InputRequest.Approval) {
                    listOfNotNull(voice4.approvalAlert(chat, typed, from, profile, options), getString(Res.string.voice_said_unlock_for_approval)).joinToString(" ")
                } else {
                    getString(Res.string.voice_said_type_in_chat)
                }
                _chat.update { it.copy(phase = VoicePhase.Speaking, caption = said, captionIsVoice = true) }
                speak(said, gateway, profile)
                _chat.update { it.copy(phase = VoicePhase.Thinking) }
                continue
            }
            if (TalkOwnReply.settled(chat, ownReply) && chat.inputRequests.none(VoiceAnswers::canAsk)) break
        }
        val messages = session.state.value.messages
        // A long reply spoken as its digest, where Settings › Voice has it on (Voice4Voice.kt); null reads it as before.
        val digest = if (ownReply == null && !streamed) voice4.digest(session.state.value, from, profile, options) else null
        val text = digest ?: when {
            // Talk's own final only, once (TalkOwnReply).
            ownReply != null -> TalkOwnReply.text(session, ownReply, options.shortReplies) { why -> _chat.update { it.copy(error = why) } }
            // All of it was voiced as it was written.
            streamed && !stopped && !voicedUntilAsked -> ""
            // Voiced up to where it stopped to ask: the rest of it, which the one-shot voice reads as plain text.
            streamed -> speakableText(unsentSpeech(voicedSoFar, speakableSoFar(replyText(messages, from), complete = true)))
            else -> (messages.drop(from).lastOrNull { it is ChatMessage.Assistant } as? ChatMessage.Assistant)?.text
                ?.let { if (options.shortReplies) shortSpokenReply(it, fullAnswerLine()) else it }
                ?.let(::speakableText).orEmpty()
        }.trim()
        if (text.isEmpty()) return Turn.Done

        // An error left from asking (an unclear last try, answered elsewhere after) isn't this reading's.
        val mood = output.mood(replyText(messages, from))
        _chat.update { it.copy(phase = VoicePhase.Speaking, caption = text, captionIsVoice = true, error = null, mood = mood ?: it.mood) }
        val cut = overVoice(session, gateway, profile, activity) {
            TalkWatchReply.read(talkOnWatch, _chat.value, player, session, text) { speak(text, gateway, profile) }
        }
        if (cut is Cut.Over) return cut.turn
        // The voice couldn't be made or played (a provider's 429, say).
        return if (_chat.value.error == null) Turn.Done else Turn.Failed
    }

    /**
     * Waits until the turn running in [session] needs the voice: it asks something, waits on something not yet
     * [pointedAt], or ends. Looked at again now and then too: an approval held back while the phone was locked can
     * be asked once it isn't.
     */
    private suspend fun nextStop(session: ChatSession, pointedAt: Set<String>, ownReply: dev.hermeskotlin.core.chat.TalkReceipt? = null): ChatState {
        while (true) {
            val chat = withTimeoutOrNull(LOCK_CHECK_MS) {
                session.state.first { TalkOwnReply.settled(it, ownReply) || askable(it) != null || it.inputRequests.any { r -> r.id !in pointedAt } }
            } ?: session.state.value
            val waiting = askable(chat) != null || chat.inputRequests.any { it.id !in pointedAt }
            if (waiting || TalkOwnReply.settled(chat, ownReply) && chat.inputRequests.none(VoiceAnswers::canAsk)) return chat
        }
    }

    /** What's said next, as [Heard] tells. An error on show stays through silence, and goes once words come. */
    private suspend fun hear(gateway: GatewayUrl, profile: String?, activity: VoiceActivity): Heard {
        voice4.stopPriming()
        while (true) {
            // Muted: the microphone stays shut until it's unmuted, between turns and for a question asked aloud alike.
            _chat.update { it.copy(phase = VoicePhase.Listening, level = 0f, hearing = false, talking = false) }
            _chat.first { !it.muted }
            val pressed = _chat.value.pressToTalk && awaitTalk()
            val beforeCue = _chat.value
            if (beforeCue.muted || (beforeCue.pressToTalk && !pressed)) continue
            _chat.update { it.copy(talking = beforeCue.pressToTalk) }
            // Your turn, once: not again on each listen after one that heard nobody, unless it was pressed for.
            if (options.cues && (pressed || !lastListenQuiet)) playVoiceCue(player, VoiceCue.YourTurn)
            // The audio route and the cue can suspend. Check the controls again before opening the microphone.
            val ready = _chat.value
            if (ready.muted || (ready.pressToTalk && !pressed)) continue
            _chat.update { it.copy(talking = ready.pressToTalk) }
            val heard = try { listen4.around(options.listen4Commands, ready.pressToTalk, recorder) { listenOnce(gateway, profile, activity, ready.pressToTalk) } }
            finally { if (options.spoken4.stopHold) dev.hermeskotlin.core.voice.StopHolds.doneTalking() }
            return heard ?: continue
        }
    }

    /**
     * One listen, as [hear] takes it; null when Mute cut it off, or muted it while it was written down.
     *
     * Where the gateway can, what's said is written down while it's said ([VoiceListening.transcriptions]): the socket
     * opens at the first word, with the second before it, so a listen nobody speaks in costs nothing; the words show
     * as the caption as they come, and the pause that sends the turn follows them ([TurnEndpoint]). Where it can't, or
     * that fails, the recording goes up whole once it's done, as before.
     */
    private suspend fun listenOnce(gateway: GatewayUrl, profile: String?, activity: VoiceActivity, held: Boolean = false): Heard? = coroutineScope {
        val prefs = listening.prefs
        // Push to talk and Talk ([held]) record until Send: not with the phone's recognizer, which ends on a pause.
        if (!held && !handsfree4.checksLine(options, held)) chatRecognizerFor(prefs)?.let { device ->
            // Null for Mute; or, where no recognizer could start, the recording takes this listen and the rest.
            return@coroutineScope hearOnDevice(device, prefs) ?: if (chatRecognizerFailed) listenOnce(gateway, profile, activity) else null
        }
        val transcriptions = listening.transcriptions?.takeIf { prefs.listenLiveWords && !handsfree4.checksLine(options, held) }
        val endpoint = if (transcriptions != null && prefs.listenSmartPause && !held) TurnEndpoint() else null
        val heard = HeardAudio(LIVE_PRE_ROLL_BYTES)
        var live: Deferred<String?>? = null
        val open = OpenFlag()
        val noiseMark = voice4.noiseMark(audio)
        val mmHm = handsfree4.mmHm(this, options, activity, held)
        val recording = try {
            unlessMuted({ null }) {
                if (_chat.value.pressToTalk != held) return@unlessMuted null
                recorder.recordLive(
                    if (held) talkActivity(activity) else activity.copy(endpoint = endpoint, neuralEnd = true),
                    onLevel = { level ->
                        if (held && talkGate.takeSend()) recorder.finish()
                        _chat.update { it.copy(level = level) }
                        voice4.observeLevel(options, level, speech = _chat.value.hearing, appSound = playing.value)
                        mmHm?.level(level)
                    },
                    onSpeech = {
                        if (prefs.spoken4.stopHold) dev.hermeskotlin.core.voice.StopHolds.talking()
                        _chat.update { it.copy(hearing = true) }
                        if (transcriptions != null && live == null) {
                            heard.start()
                            live = async {
                                writeDown(
                                    transcriptions, gateway, profile, LiveTranscriptPurpose.Conversation, heard,
                                    onPartial = { words ->
                                        endpoint?.heard(words)
                                        mmHm?.words(words)
                                        _chat.update {
                                            if (it.phase == VoicePhase.Listening || it.phase == VoicePhase.Transcribing) it.copy(caption = words, captionIsVoice = false) else it
                                        }
                                    },
                                    // The gateway heard the speaker finish: the recording ends there, noise or not.
                                    onEnd = { if (open.on && !held) recorder.finish() },
                                )
                            }
                        }
                    },
                    onAudio = listen4.tap(heard::add),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            live?.cancel()
            _chat.update { it.copy(error = e.message ?: getString(Res.string.voice_error_microphone)) }
            return@coroutineScope Heard.Broken
        } finally {
            open.on = false
            heard.end()
        }
        if (recording == null) {
            live?.cancel()
            return@coroutineScope null
        }
        lastListenQuiet = !recording.heardSpeech
        // The earphones' microphone sent only silence, and the phone's own took this listen (voice4).
        val micNote = voice4.phoneMicNote(recorder)?.also { note -> _chat.update { it.copy(error = note, voice4Note = note) } }
        if (held) _chat.update { it.copy(talking = false) }
        if (!recording.heardSpeech) {
            live?.cancel()
            return@coroutineScope Heard.Silence
        }
        // The own-voice gate (handsfree4): a line in another voice is dropped here, before it's written down.
        if (!handsfree4.ownVoice(options, recording, held, ::showHandsfree4Note)) return@coroutineScope Heard.Silence
        _chat.update { it.copy(phase = VoicePhase.Transcribing, level = 0f, hearing = false) }
        // Taken: alongside the transcription, which needn't wait for it. The listen over the reply does (listenOver).
        if (options.cues) gotIt = launch { playVoiceCue(player, VoiceCue.GotIt) }
        val transcript = live?.await() ?: when (val result = audio.transcribe(gateway, recording.bytes, recording.mimeType, profile)) {
            is ApiResult.Success -> result.value
            else -> {
                _chat.update { it.copy(error = result.errorMessage ?: getString(Res.string.voice_error_transcribe)) }
                return@coroutineScope Heard.Unclear
            }
        }
        // Muted while it was written down: dropped too, since nothing has gone yet.
        if (_chat.value.muted) return@coroutineScope null
        // From here, an error on show is this turn's own.
        _chat.update { it.copy(error = null) }
        // Whisper heard only noise (its phantom was dropped), or the phone's microphone took over: said on screen.
        val note = voice4.heardOnlyNoise(audio, noiseMark, transcript) ?: micNote
        _chat.update { it.copy(voice4Note = note, error = note ?: it.error) }
        // The hums the microphone heard back aren't what was said (handsfree4).
        val said = mmHm?.clean(transcript) ?: transcript
        if (said.isBlank()) Heard.Silence else Heard.Words(said)
    }

    /** A line held back or dropped by the hands-free gates (handsfree4), said on the voice screen and the chat's banner. */
    private fun showHandsfree4Note(note: String) = _chat.update { it.copy(voice4Note = note, error = note, level = 0f, hearing = false) }

    /**
     * Writes down what [heard] hears while it's said: the words once the listen is over, or null where the gateway
     * couldn't (no socket, no live speech-to-text, only display words, a provider error), so the recording goes up
     * whole instead. [onPartial] gets the words so far meanwhile.
     */
    private suspend fun writeDown(
        transcriptions: LiveTranscriptions,
        gateway: GatewayUrl,
        profile: String?,
        purpose: LiveTranscriptPurpose,
        heard: HeardAudio,
        onPartial: (String) -> Unit,
        onEnd: () -> Unit = {},
    ): String? {
        val stream = transcriptions.open(gateway, profile, LIVE_SAMPLE_RATE, purpose, onPartial, onEnd) ?: return null
        try {
            for (pcm in heard.out) stream.send(pcm)
            return stream.finish()
        } finally {
            withContext(NonCancellable) { runCatching { stream.close() } }
        }
    }

    /**
     * The phone's own recognizer, where the voice chat is set to listen with it and it can; null for the recording
     * and the gateway. One that couldn't start isn't asked again in this chat.
     */
    private fun chatRecognizerFor(prefs: AppSettings): DeviceDictation? =
        deviceDictation?.takeIf { prefs.listenVoiceChatOnDevice && !chatRecognizerFailed && it.available() }

    /**
     * A listen with the phone's own recognizer, in the dictation language: the words show as they come, and it ends
     * when the speaker stops. Null when Mute cut it off, or when no recognizer could start, which leaves the rest of
     * the chat to the recording ([chatRecognizerFailed]).
     */
    private suspend fun hearOnDevice(device: DeviceDictation, prefs: AppSettings): Heard? {
        chatRecognizer = device
        val text = try {
            unlessMuted({ null }) {
                if (_chat.value.pressToTalk) return@unlessMuted null
                device.listen(
                    language = dictationLanguageFor(prefs.dictationLanguage)?.tag,
                    onPartial = { words ->
                        _chat.update {
                            if (it.phase == VoicePhase.Listening) it.copy(hearing = words.isNotBlank() || it.hearing, caption = words, captionIsVoice = false) else it
                        }
                    },
                    onLevel = { level -> _chat.update { it.copy(level = level) } },
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: DeviceDictationUnavailable) {
            chatRecognizerFailed = true
            return null
        } catch (e: Exception) {
            _chat.update { it.copy(error = e.message ?: getString(Res.string.voice_error_transcribe)) }
            return Heard.Unclear
        } finally {
            chatRecognizer = null
        }
        if (text == null || _chat.value.muted) return null
        _chat.update { it.copy(error = null, level = 0f, hearing = false) }
        return if (text.isBlank()) Heard.Silence else Heard.Words(text.trim())
    }

    /**
     * Runs [record], or gives [onMuted] the moment the chat is muted: Mute kills a recording in flight, so a sentence
     * abandoned midway is never written down.
     */
    private suspend fun <T> unlessMuted(onMuted: () -> T, record: suspend () -> T): T = coroutineScope {
        var muted = false
        val rec = async { if (_chat.value.muted) onMuted() else record() }
        val watcher = launch {
            _chat.first { it.muted }
            muted = true
            rec.cancel()
        }
        try {
            rec.await()
        } catch (e: CancellationException) {
            // Only Mute's cancel is a dropped sentence; the chat ending, or the recorder's own, still goes up.
            if (!muted) throw e
            currentCoroutineContext().ensureActive()
            _chat.update { it.copy(level = 0f, hearing = false) }
            onMuted()
        } finally {
            watcher.cancel()
        }
    }

    /** The question or approval Hermes waits on in [chat] that can be answered aloud. */
    private fun askable(chat: ChatState): InputRequest? = chat.inputRequests.firstOrNull {
        VoiceAnswers.canAsk(it) && (it !is InputRequest.Approval || !deviceLock.locked())
    }

    /**
     * Reads [request] aloud and sends what's said back as its answer, asking again when it isn't clear. False
     * when the chat should end: "stop" said, no answer after a few tries (it stays on the screen), or it
     * couldn't be sent.
     */
    private suspend fun askAloud(
        session: ChatSession,
        request: InputRequest,
        gateway: GatewayUrl,
        profile: String?,
        activity: VoiceActivity,
    ): Boolean {
        val answer = when (request) {
            is InputRequest.Approval -> {
                val choice = askUntilClear(session, request, VoiceAnswers.approvalPrompt(request), gateway, profile, activity) {
                    VoiceAnswers.approval(request, it)
                } ?: return answeredElsewhere(session, request)
                InputAnswers.approval(choice)
            }
            is InputRequest.Clarify -> {
                val answers = request.questions.map { question ->
                    askUntilClear(session, request, VoiceAnswers.questionPrompt(question), gateway, profile, activity) {
                        VoiceAnswers.clarify(question, it).takeIf { picked -> picked.isNotEmpty() }
                    } ?: return answeredElsewhere(session, request)
                }
                InputAnswers.clarify(request, answers)
            }
            else -> return true
        }
        // Answered on the screen while it was being said: the gateway takes the first answer only.
        if (answeredElsewhere(session, request)) return true
        // The phone locked while it was asked: whoever is near it doesn't get to approve. It's asked again unlocked.
        if (request is InputRequest.Approval && deviceLock.locked()) return true
        if (!session.answer(request, answer)) {
            _chat.update { it.copy(error = session.state.value.error ?: getString(Res.string.voice_error_send_answer)) }
            return false
        }
        return true
    }

    /** True once [request] no longer waits: answered on the screen or another device, or withdrawn. */
    private fun answeredElsewhere(session: ChatSession, request: InputRequest): Boolean =
        session.state.value.inputRequests.none { it.id == request.id }

    /**
     * Says [prompt] and listens until [heard] makes something of the answer; null after a few unclear answers or
     * failures, or "stop". Silence isn't an answer: it listens on, as someone thinking it over gets to.
     */
    private suspend fun <T : Any> askUntilClear(
        session: ChatSession,
        request: InputRequest,
        prompt: String,
        gateway: GatewayUrl,
        profile: String?,
        activity: VoiceActivity,
        heard: (String) -> T?,
    ): T? {
        var tries = 0
        var say = true
        while (tries < MAX_ASKS) {
            if (answeredElsewhere(session, request)) return null
            if (say) {
                val said = if (tries == 0) prompt else getString(Res.string.voice_said_again, prompt)
                _chat.update { it.copy(phase = VoicePhase.Speaking, caption = said, captionIsVoice = true) }
                speak(said, gateway, profile)
                if (answeredElsewhere(session, request)) return null
            }
            val transcript = when (val result = hear(gateway, profile, activity)) {
                Heard.Broken -> return null
                // Nothing said listens on; a recording that couldn't be written down counts as a try.
                Heard.Silence -> {
                    say = false
                    continue
                }
                Heard.Unclear -> {
                    say = false
                    tries++
                    continue
                }
                is Heard.Words -> result.text
            }
            if (isVoiceStopCommand(transcript)) return null
            _chat.update { it.copy(caption = transcript.trim(), captionIsVoice = false) }
            heard(transcript)?.let { return it }
            tries++
            say = true
        }
        // The chat ends here, so it says why, and where the question went.
        val said = getString(Res.string.voice_said_waiting_in_chat)
        _chat.update { it.copy(phase = VoicePhase.Speaking, caption = said, captionIsVoice = true) }
        speak(said, gateway, profile)
        return null
    }

    /**
     * Voices the reply while the agent is still writing it (`/api/audio/speak-stream`): its text goes to the
     * gateway as it streams in, and the audio plays as it comes back, so the first sentence is heard long
     * before the reply is finished. [Voiced.No] when the gateway can't (an older one), made no audio at all,
     * or the voice broke off (the socket dropped, the player failed), so the finished reply is read out instead.
     */
    private suspend fun speakAsWritten(stream: SpeechStream?, session: ChatSession, sentAt: Int): Voiced {
        stream ?: return Voiced.No
        var ended = false
        var playFailed = false
        var skipped = false
        var whole = false
        try {
            coroutineScope {
                // A child of the conversation, so ending the chat stops the voice; skipping cancels only this.
                val job = launch {
                    coroutineScope {
                        val audio = Channel<ByteArray>(Channel.UNLIMITED)
                        val feeding = launch { feedReply(stream, session, sentAt) }
                        var format: SpeechStreamEvent.Start? = null
                        var playing = false
                        // A player that failed hears nothing more; the finished reply is read out instead.
                        stream.events
                            // A closed socket can end its events with a cancellation of its own (OkHttp's, #183):
                            // the voice broke off, which isn't a skip. A real skip or the chat's end isn't caught.
                            .catch { }
                            .takeWhile { !playFailed }
                            .collect { event ->
                            when (event) {
                                is SpeechStreamEvent.Start -> format = event.also { output.startStream(it.sampleRate, it.channels) }
                                is SpeechStreamEvent.Audio -> {
                                    val start = format ?: return@collect
                                    // The player starts with the first sound, not before: a reply with nothing to say plays nothing.
                                    if (!playing) {
                                        playing = true
                                        launch {
                                            if (!playStreamed(start, audio)) {
                                                playFailed = true
                                                // Nothing will take the rest: it isn't kept.
                                                audio.cancel()
                                            }
                                        }
                                    }
                                    audio.trySend(output.pcm(event.pcm))
                                }
                                SpeechStreamEvent.End -> ended = true
                                SpeechStreamEvent.Fallback -> Unit
                            }
                        }
                        audio.close()
                        // The socket is done: nothing more will be voiced.
                        feeding.cancel()
                    }
                }
                speechJob = job
                job.join()
                skipped = job.isCancelled
                whole = !skipped
            }
        } finally {
            output.end(whole && ended && !playFailed, speakableText(voicedSoFar))
            speechJob = null
            // Closing a socket the gateway already closed can throw (OkHttp's own cancellation, #183); it would
            // otherwise end the whole chat, silently, right after the reply.
            withContext(NonCancellable) { runCatching { stream.close() } }
        }
        return when {
            skipped -> Voiced.Skipped
            ended && !playFailed -> Voiced.Yes
            else -> Voiced.No
        }
    }

    /** The speech socket for one reply, unless this gateway has already shown it has none. */
    private suspend fun openSpeech(gateway: GatewayUrl, profile: String?): SpeechStream? {
        val streams = speechStreams?.takeIf { gateway != noSpeechStream } ?: return null
        return streams.open(gateway, profile).also { if (it == null) noSpeechStream = gateway }
    }

    /** Plays the voice as it streams in; false when the player failed. */
    private suspend fun playStreamed(format: SpeechStreamEvent.Start, audio: Channel<ByteArray>): Boolean = try {
        if (options.spoken4.stopHold) dev.hermeskotlin.core.voice.StopHolds.awaitClear()
        // The reply's own voice cuts the narration off.
        stopNarration()
        // Held back as much as the measured pace says, so a slow voice doesn't stutter (StreamedSpeechCushion.kt).
        if (listening.prefs.voiceOutput3Phone.streamCushion) (player as? CushionedSpeechPlayer)?.cushionNextStream { voicedSoFar.length }
        player.playPcm(format.sampleRate, format.channels, audio, ::onSound)
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    /**
     * Sends the reply's text to [stream] as it's written, and its end once the turn is over, or once it waits on
     * the user ([finishTurn] asks then, and reads what comes after); the captions follow it.
     */
    private suspend fun feedReply(stream: SpeechStream, session: ChatSession, sentAt: Int) {
        var sent = ""
        // A long reply is voiced as its start and a pointer to the chat (Settings › Voice › Short spoken replies).
        val fullAnswer = if (options.shortReplies) fullAnswerLine() else null
        session.state
            .transformWhile {
                emit(it)
                // Answered elsewhere while the voice still plays, the turn goes on unseen: what follows is read after.
                if (it.inputRequests.isNotEmpty()) voicedUntilAsked = true
                it.running && it.inputRequests.isEmpty()
            }
            .map { replyText(it.messages, sentAt) to (!it.running || it.inputRequests.isNotEmpty()) }
            .distinctUntilChanged()
            // Behind a fast reply, only the latest of it matters.
            .conflate()
            .collect { (reply, complete) ->
                val now = speakableSoFar(fullAnswer?.let { shortSpokenReply(reply, it, complete) } ?: reply, complete)
                val unsent = unsentSpeech(sent, now)
                if (unsent.isNotEmpty()) {
                    stream.append(unsent)
                    sent = now
                    voicedSoFar = now
                    voiced = now
                    val mood = output.mood(reply)
                    _chat.update { it.copy(caption = speakableText(now), captionIsVoice = true, mood = mood ?: it.mood) }
                }
            }
        stream.finish()
    }

    /** Sound coming out is Speaking; a pause in it, while the agent works between sentences, is Thinking again. */
    private fun onSound(sound: Boolean) {
        output.sound(sound)
        playing.value = sound
        _chat.update { if (it.phase == VoicePhase.Speaking || it.phase == VoicePhase.Thinking) it.copy(phase = if (sound) VoicePhase.Speaking else VoicePhase.Thinking) else it }
    }

    /** Reads [text] aloud in the voice chat; Skip cuts it. */
    private suspend fun speak(
        text: String,
        gateway: GatewayUrl,
        profile: String?,
        prepared: PreparedOpener? = null,
        clock: CallClock? = null,
    ) = coroutineScope {
        stopNarration()
        voiced = text
        // A child of the conversation, so ending the chat stops the voice; skipping cancels only this.
        val job = launch { voice(text, gateway, profile, prepared = prepared, clock = clock) { error -> _chat.update { it.copy(error = error) } } }
        speechJob = job
        job.join()
        speechJob = null
    }

    /**
     * Reads [text] aloud piece by piece, synthesizing the next piece while the current one plays. [onError] hears
     * what went wrong: a piece the gateway couldn't voice ends it, one the player couldn't play is passed over.
     * [keptAs]: the pieces already voiced under it in [readAloudVoices] play again as they are, and new ones are kept,
     * each by its own words.
     */
    private suspend fun voice(
        text: String,
        gateway: GatewayUrl,
        profile: String?,
        keptAs: String? = null,
        /** The opening words of a call, made while it rang: its first piece plays instead of being asked for again. */
        prepared: PreparedOpener? = null,
        /** Times the opening words of a call, from the answer to the first sound. */
        clock: CallClock? = null,
        onError: (String) -> Unit,
    ) = coroutineScope {
        if (options.spoken4.stopHold) dev.hermeskotlin.core.voice.StopHolds.awaitClear()
        val clips = Channel<SpokenAudio>(capacity = 1)
        // What the gateway couldn't voice, for the phone's own voice to say once the clips before it have played.
        var onDevice: Pair<String, String>? = null
        val device = (player as? DeviceSpeech)?.takeIf { options.deviceSpeech }
        launch {
            val chunks = speechChunks(text)
            for ((i, chunk) in chunks.withIndex()) {
                val index = i
                if (index == 0) clock?.mark(CallClock.OPENER_START)
                val ready = if (index == 0 && prepared != null && prepared.matches(gateway, profile, text)) prepared.takeFirst(chunk) else null
                val clip = ready ?: keptAs?.let { readAloudVoices.piece(it, chunk) } ?: when (val result = audio.speak(gateway, chunk, profile)) {
                    is ApiResult.Success -> result.value.also { made -> keptAs?.let { readAloudVoices.keep(it, chunk, made) } }
                    else -> {
                        val why = kokoro4Why(result.errorMessage) ?: getString(Res.string.voice_error_voice_reply)
                        if (device != null) onDevice = chunks.drop(i).joinToString(" ") to why else onError(why)
                        break
                    }
                }
                if (index == 0) clock?.mark(if (ready != null) CallClock.OPENER_CLIP_PREPARED else CallClock.OPENER_CLIP)
                clips.send(clip)
            }
            clips.close()
        }
        output.startClips()
        var whole = false
        try {
            for (clip in clips) {
                try {
                    playing.value = true
                    clock?.played()
                    output.sound(true)
                    player.play(output.clip(clip))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    onError(e.message ?: getString(Res.string.voice_error_play_reply))
                } finally {
                    output.sound(false)
                    playing.value = false
                }
            }
            whole = onDevice == null
        } finally {
            output.end(whole, text)
        }
        onDevice?.let { (rest, why) -> speakOnDevice(device, rest, why, onError, gateway, profile) }
    }

    /**
     * The phone's own voice says [rest], which the gateway couldn't voice ([why]), each sentence in a voice for its
     * language and the bot's ([voiceOutput3SayOnDevice]); only if that fails too is it said.
     */
    private suspend fun speakOnDevice(device: DeviceSpeech?, rest: String, why: String, onError: (String) -> Unit, gateway: GatewayUrl? = null, profile: String? = null) {
        val said = try {
            playing.value = true
            device?.let { voiceOutput3SayOnDevice(it, rest, listening.prefs, gateway, profile) } == true
        } finally {
            playing.value = false
        }
        if (!said) onError(why)
    }

    /**
     * Reads reply [key] aloud with the gateway's voice, the way the voice chat reads a finished reply: [reply]
     * without its code, links, pictures and files. A reply already being read stops first. Not while a voice chat
     * or dictation runs: they have the speaker and the microphone.
     */
    fun readAloud(key: String, reply: String, gateway: GatewayUrl, profile: String?, automatic: Boolean = false) =
        startReading(key, reply, gateway, profile, automatic, respectHold = automatic)

    internal fun readLaterReply(key: String, reply: String, gateway: GatewayUrl, profile: String?) =
        startReading(key, reply, gateway, profile, automatic = false, respectHold = true)

    internal fun readQueued(entry: dev.hermeskotlin.core.voice.Spoken4QueueEntry, gateway: GatewayUrl, queue: Spoken4Listening) =
        startReading(entry.key, entry.paragraphs[entry.next], gateway, entry.profile, false, queue, respectHold = true)

    private fun startReading(
        key: String,
        reply: String,
        gateway: GatewayUrl,
        profile: String?,
        automatic: Boolean,
        queued: Spoken4Listening? = null,
        respectHold: Boolean = false,
    ) {
        // A chat on another screen listens too: its open microphone would take the reading for the person talking.
        if (chatJob?.isActive == true || dictationJob?.isActive == true || VoiceChats.on) return
        // The reading this one takes over from didn't play to its end: it stays kept for a Replay.
        readingTicket?.interrupted = true
        stopReading(user = false)
        val text = if (queued == null) readAloudText(reply) else reply
        if (text.isEmpty()) return
        // Its volume is looked at afresh (VoiceOutputLine).
        output.reset()
        // Started by a dictated message's reply arriving ([SpokenReplies]): a typed message stops it.
        automaticReading = automatic
        readingGateway = gateway
        // Another screen's or window's reading stops: the player and its Pause are one for all, and so is the hold.
        Readings.current?.takeIf { it !== this }?.stopReading(user = false)
        Readings.current = this
        // Started from the screen, so Luna is in sight.
        away = false
        _reading.value = ReadAloudState(key)
        // Held now, on the tap: Android only lets a service start from the foreground.
        readingHeld = readAloudKeepAlive?.hold(
            controls = readAloudControls,
            onLost = {
                readingHeld = false
                // Refused after the app already went away: it can't go on from there.
                if (away) stopReading(user = false)
            },
        ) == true
        // Earphones gone mid-reading: it pauses there rather than going on from the phone's speaker.
        readingWatch?.invoke()
        readingWatch = (player as? VoiceHeadsetAudio)?.watchOutput { scope.launch { if (Readings.current === this@VoiceController) pauseReading() } }
        val ticket = VoiceOutput3ReadingTicket(key).also { readingTicket = it }
        if (queued == null) voiceOutput3KeepUnplayed(appScope, listening.prefs, key, reply, gateway, profile, readingSession())
        // Started once it's [readingJob], so its end can tell whether a newer one took over.
        val job = scope.launch(start = CoroutineStart.LAZY) {
            var error: String? = null
            var whole = false
            try {
                suspend fun play(key: String, text: String, profile: String?, speed: Float): Boolean {
                    // The first thing that went wrong says why; what follows from it says less. Read through the player, so
                    // it can be moved in and sped up; what the gateway can't voice, the phone's own voice says.
                    val device = (player as? DeviceSpeech)?.takeIf { options.deviceSpeech }
                    // Parts in a language the gateway's voice can't speak go to the phone's voice (VoiceOutput3Speech.kt).
                    val route = voiceOutput3ReadAloudRoute(listening.prefs, device, gateway, profile)
                    return readAloudPlayer.read(
                        key, text, gateway, profile, "$gateway\n${profile.orEmpty()}\n$text", speed,
                        onError = { if (error == null) error = it },
                        onDevice = device?.let { phone ->
                            { rest, _ ->
                                playing.value = true
                                try {
                                    voiceOutput3SayOnDevice(phone, rest, listening.prefs, gateway, profile, speed)
                                } finally {
                                    playing.value = false
                                }
                            }
                        },
                        route = route,
                    ).let { it && (queued == null || error == null) }
                }
                if (respectHold && listening.prefs.spoken4.stopHold) dev.hermeskotlin.core.voice.StopHolds.awaitClear()
                whole = if (queued == null) play(key, text, profile, listening.prefs.voiceOutput3.readAloudSpeed)
                else queued.read(gateway) { entry, speed -> play(entry.key, entry.paragraphs[entry.next], entry.profile, speed) }
            } finally {
                // Heard, or stopped on purpose: no Replay. Broken off (an error, another reading, the app closed): kept.
                if (queued == null) voiceOutput3ReadingEnded(appScope, ticket, whole, coroutineContext.job.isCancelled)
                // Stopped, or another reply started: that one keeps its own state.
                if (readingJob === coroutineContext.job) {
                    readingJob = null
                    automaticReading = false
                    letGoOfPause()
                    releaseReading()
                    _reading.value = ReadAloudState(error = error)
                }
            }
        }
        readingJob = job
        job.start()
    }

    /** Stops the reply being read aloud, and clears why the last one couldn't be. */
    fun stopReading(user: Boolean = true) {
        if (user && listening.prefs.spoken4.stopHold && readingJob?.isActive == true) dev.hermeskotlin.core.voice.StopHolds.stopped()
        automaticReading = false
        readingJob?.cancel()
        readingJob = null
        letGoOfPause()
        releaseReading()
        _reading.value = ReadAloudState()
    }

    /** Holds the reply being read where it is, until [resumeReading]. */
    fun pauseReading() {
        val state = _reading.value
        if (state.key == null || state.paused || !player.hold(true)) return
        _reading.value = state.copy(paused = true)
        if (readingHeld) readAloudKeepAlive?.paused(true)
    }

    /** Goes on with the reply [pauseReading] held. */
    fun resumeReading() {
        val state = _reading.value
        if (!state.paused) return
        player.hold(false)
        _reading.value = state.copy(paused = false)
        if (readingHeld) readAloudKeepAlive?.paused(false)
    }

    /** The player holds across replies; a reading that ends paused must not leave the next one waiting. */
    private fun letGoOfPause() {
        if (_reading.value.paused) player.hold(false)
    }

    /** Lets the hold go if this controller took it: the keep-alive is the app's, and another screen's reading may hold it. */
    private fun releaseReading() {
        readingWatch?.let { readingWatch = null; it() }
        if (Readings.current === this) Readings.current = null
        if (!readingHeld) return
        readingHeld = false
        readAloudKeepAlive?.release()
    }

    fun dismissReadAloudError() = _reading.update { it.copy(error = null) }

    /**
     * Starts dictating; the transcript goes to [onText]. Call [finishDictation] to stop early. With
     * [DictationEngine.Device] and a recognizer on this device, the phone writes it down and [onPartial]
     * gets the words so far as they are said; otherwise the gateway transcribes the recording.
     * [language] is what the device's recognizer listens for (a BCP 47 tag; null, the device's own language); the
     * gateway uses the profile's own. [onCancelled] runs when the dictation is cancelled rather than finished, so
     * partial words can go.
     */
    fun startDictation(
        gateway: GatewayUrl,
        profile: String?,
        engine: DictationEngine = DictationEngine.Gateway,
        language: String? = null,
        onPartial: (String) -> Unit = {},
        onCancelled: () -> Unit = {},
        onText: (String) -> Unit,
    ) {
        if (dictationJob?.isActive == true || chatJob?.isActive == true) return
        // Another screen's chat has the microphone. Why is shown once its words are looked up, unless something else
        // changed the dictation meanwhile.
        if (VoiceChats.on) {
            val before = _dictation.value
            scope.launch {
                val why = getString(Res.string.voice_error_call_on)
                _dictation.compareAndSet(before, DictationState(error = why))
            }
            return
        }
        // The microphone would hear it, and another screen's or window's reading too (the assistant called up over it).
        stopReading(user = false)
        Readings.current?.takeIf { it !== this }?.stopReading(user = false)
        // A wake phrase listen under way lets go of the microphone.
        WakePhraseMic.claim()
        _dictation.value = DictationState(recording = true)
        val device = deviceDictation?.takeIf { engine == DictationEngine.Device && it.available() }
        dictating = device
        dictationFinished = false
        dictationJob = scope.launch {
            try {
                // The words the phone's recognizer expects (Listening2); the profile's voice settings are read meanwhile.
                Listening2.prepare(gateway, profile, listening.prefs)
                appScope.launch { Listening2.refreshGatewaySettings(gateway, profile) }
                if (device != null) {
                    val text = try {
                        device.listen(
                            language = language,
                            onPartial = onPartial,
                            onLevel = { level -> _dictation.update { it.copy(level = level) } },
                        ).trim()
                    } catch (_: DeviceDictationUnavailable) {
                        // No recognizer here could start (a missing language pack, say): the gateway writes it down.
                        dictating = null
                        null
                    }
                    if (text != null) {
                        _dictation.value = DictationState(error = if (text.isEmpty()) getString(Res.string.voice_error_nothing_heard) else null)
                        if (text.isNotEmpty()) onText(Listening2.finish(text, listening.prefs))
                        return@launch
                    }
                }
                // Stopped before the microphone opened (or while the recognizers were tried): nothing to record.
                if (dictationFinished) {
                    _dictation.value = DictationState(error = getString(Res.string.voice_error_nothing_heard))
                    return@launch
                }
                // The gateway writes it down: a local speech-to-text model loads while this records.
                appScope.launch { runCatching { audio.sttLease(gateway, profile) } }
                // Written down live where the gateway can: the words so far show in the composer as they're said, and
                // the text is ready moments after the end. Otherwise the recording goes up whole, as before.
                val transcriptions = listening.transcriptions?.takeIf { listening.prefs.listenLiveWords }
                val heard = HeardAudio(LIVE_PRE_ROLL_BYTES)
                var live: Deferred<String?>? = null
                // Pauses to think are fine here; a long quiet spell still ends it.
                val recording = try {
                    recorder.recordLive(
                        // The profile's longest recording (`voice.max_recording_seconds`), where it sets one.
                        VoiceActivity(
                            silenceMs = DICTATION_SILENCE_MS,
                            idleMs = DICTATION_IDLE_MS,
                            maxMs = Listening2.gatewaySettings(gateway, profile)?.maxRecordingMs ?: DICTATION_MAX_MS,
                        ),
                        onLevel = { level ->
                            // A recorder forgets a Finish that came while it started, so it's passed on once it listens.
                            if (dictationFinished) recorder.finish()
                            _dictation.update { it.copy(level = level) }
                        },
                        onSpeech = {
                            if (transcriptions != null && live == null) {
                                heard.start()
                                live = async { writeDown(transcriptions, gateway, profile, LiveTranscriptPurpose.Dictation, heard, onPartial) }
                            }
                        },
                        onAudio = heard::add,
                    )
                } catch (e: Throwable) {
                    live?.cancel()
                    throw e
                } finally {
                    heard.end()
                }
                if (!recording.heardSpeech) {
                    live?.cancel()
                    _dictation.value = DictationState(error = getString(Res.string.voice_error_nothing_heard))
                    return@launch
                }
                _dictation.value = DictationState(transcribing = true)
                // Kept on the device until its words are in the draft: a dropped or timed-out upload, or the app
                // stopped meanwhile, leaves it over the composer with Retry and Delete (DictationClips).
                val clips = dictationClips
                val kept = clips?.keep(recording.bytes, recording.mimeType, gateway.value, profile)
                try {
                    live?.await()?.let { words ->
                        _dictation.value = DictationState(error = if (words.isBlank()) getString(Res.string.voice_error_nothing_heard) else null)
                        if (words.isNotBlank()) onText(Listening2.finish(words, listening.prefs))
                        if (kept != null) clips?.settle(kept, words)
                        Dictation3ReviewKeep.keep(recording.bytes, recording.mimeType, words, listening.prefs)
                        return@launch
                    }
                    val upload = suspend { audio.transcribe(gateway, recording.bytes, recording.mimeType, profile) }
                    when (val result = clips?.transcribe(kept, upload) ?: upload()) {
                        is ApiResult.Success -> {
                            _dictation.value = DictationState(error = if (result.value.isBlank()) getString(Res.string.voice_error_nothing_heard) else null)
                            if (result.value.isNotBlank()) onText(Listening2.finish(result.value, listening.prefs))
                            if (kept != null) clips?.settle(kept, result.value)
                            // Kept to review with its audio, where Settings says so (Dictation3ReviewKeep).
                            Dictation3ReviewKeep.keep(recording.bytes, recording.mimeType, result.value, listening.prefs)
                        }
                        else -> _dictation.value = DictationState(error = result.errorMessage ?: getString(Res.string.voice_error_transcribe))
                    }
                } finally {
                    if (kept != null) clips?.release(kept)
                }
            } catch (e: CancellationException) {
                _dictation.value = DictationState()
                onCancelled()
                throw e
            } catch (e: Exception) {
                _dictation.value = DictationState(error = e.message ?: getString(Res.string.voice_error_microphone))
            }
        }
    }

    fun finishDictation() {
        if (!_dictation.value.recording) return
        dictationFinished = true
        dictating?.finish() ?: recorder.finish()
    }

    fun cancelDictation() {
        dictationJob?.cancel()
        dictationJob = null
    }

    fun dismissDictationError() = _dictation.update { it.copy(error = null) }

    /** Everything off: the screen moved to another chat or the app went to the background. */
    fun stopAll() {
        stopChat()
        cancelDictation()
        stopReading(user = false)
    }

    private companion object {
        const val MAX_FAILURES = 3
        /**
         * How long a new chat waits for earlier ones to let their route go. Past it, it goes on regardless: the
         * microphone lets go within a frame of the cancel, so what's still slow then is a socket closing.
         */
        const val WIND_DOWN_MS = 2_000L
        /** Holds nobody talked through before the rest of a reply plays without listening over it. */
        const val MAX_ECHO_HOLDS = 2
        /** Times a question is asked before it's left for the screen. */
        const val MAX_ASKS = 3
        /** How often a waiting turn is looked at again, for an approval held back while the phone was locked. */
        const val LOCK_CHECK_MS = 1_000L
        const val RETRY_PAUSE_MS = 1_000L
        const val TURN_START_MS = 15_000L
        /** What a live transcript gets of the moment before the first word was heard: a second of it. */
        const val LIVE_PRE_ROLL_BYTES = LIVE_SAMPLE_RATE * 2
        const val DICTATION_SILENCE_MS = 3_000L
        const val DICTATION_IDLE_MS = 15_000L
        const val DICTATION_MAX_MS = 120_000L
    }
}

/**
 * The reply being read aloud in the app, by the controller reading it. One at a time: the player is one for all, so a
 * reading paused on one screen or window would hold another's silent, and the platform's hold has one owner. All on
 * the main thread, as Read aloud is.
 */
private object Readings {
    var current: VoiceController? = null
}

/**
 * The voice chats running or winding down, on every screen: each screen has its own controller, but the microphone,
 * the speaker's call routing and the call service are one for all. Each is kept by its job, so one ending doesn't
 * speak for another. All on the main thread, as the voice chat is.
 */
/** True while any voice chat across the app is running, connecting, or awaiting connection to start. */
fun isVoiceChatActiveOrStarting(): Boolean = VoiceChats.activeOrStarting

internal object VoiceChats {
    private class Chat(val job: Job, val owner: Any, val stop: () -> Unit)

    private val running = MutableStateFlow(emptyList<Chat>())
    private val pendingStarts = MutableStateFlow(emptyList<Job>())

    fun started(job: Job, owner: Any, stop: () -> Unit) {
        // The call has the microphone: a wake phrase listen lets go of it.
        WakePhraseMic.claim()
        running.update { it + Chat(job, owner, stop) }
    }

    fun ended(job: Job) = running.update { chats -> chats.filterNot { it.job === job } }

    /** Registers [job] while a fresh voice launch is waiting for connection/visibility before [started]. */
    fun starting(job: Job) = pendingStarts.update { it + job }

    /** Unregisters [job] once the pending voice launch hands off to [started], fails, or is cancelled. */
    fun endedStarting(job: Job) = pendingStarts.update { jobs -> jobs.filterNot { it === job } }

    /** Chats that didn't let go in time: stuck, so no later chat waits on them. */
    fun forget(jobs: List<Job>) = running.update { chats -> chats.filterNot { chat -> !chat.job.isCompleted && jobs.any { it === chat.job } } }

    private class Quiet(val owner: Any, val quiet: () -> Unit)

    private val quieting = MutableStateFlow(emptyList<Quiet>())

    /**
     * [quiet] stops [owner]'s other uses of the microphone and the speaker (dictation, Read aloud), when a chat starts on
     * another screen. Hands back what stops it being told.
     */
    fun quietWith(owner: Any, quiet: () -> Unit): () -> Unit {
        val entry = Quiet(owner, quiet)
        quieting.update { it + entry }
        return { quieting.update { all -> all.filterNot { it === entry } } }
    }

    /**
     * A chat is on somewhere, starting or running. One winding down isn't, so one slow or stuck in ending holds nothing
     * up for good.
     */
    val on: Boolean get() = running.value.any { !it.job.isCancelled && !it.job.isCompleted }

    /** True while any voice chat is running, connecting, or awaiting connection/visibility to start. */
    val activeOrStarting: Boolean
        get() = on || pendingStarts.value.any { !it.isCancelled && !it.isCompleted }

    /**
     * Ends every chat [owner] doesn't run ([stop]) and quiets the other screens' dictation and Read aloud ([quietWith]),
     * and hands back the jobs of all chats still running or winding down,
     * [owner]'s own earlier one too, but not its new [chat], for that one to wait out before it routes.
     */
    fun endOthers(owner: Any, chat: Job): List<Job> {
        val now = running.value.filter { it.job !== chat }
        now.filter { it.owner !== owner }.forEach { it.stop() }
        quieting.value.filter { it.owner !== owner }.forEach { it.quiet() }
        return now.map { it.job }
    }
}

/** Whether a listen's recording is still going, read on the socket's thread. */
private class OpenFlag {
    @Volatile var on = true
}

/** Whether a reply was voiced as it was written. */
private enum class Voiced { Yes, No, Skipped }

/** What one listen heard. */
internal sealed interface Heard {
    data class Words(val text: String) : Heard

    /** Nobody spoke, or nothing that could be written down. */
    data object Silence : Heard

    /** It couldn't be written down; the error on show says why. */
    data object Unclear : Heard

    /** The microphone can't be used: the chat can't go on. */
    data object Broken : Heard
}

/**
 * How a turn of the chained voice chat went. Only [Failed] turns count towards giving up: a listen that heard
 * nobody leaves the count as it was, so one error and then a quiet room doesn't end the chat (#184).
 */
private sealed interface Turn {
    /** Said, sent and answered. */
    data object Done : Turn
    /** Nobody spoke, or nothing that could be written down. */
    data object Quiet : Turn
    /** Transcribing, sending or voicing the reply failed. */
    data object Failed : Turn
    /** The chat ends: "stop" was said, or the microphone can't be used. */
    data object End : Turn
    /** Someone talked over the reply; what they said, [transcript], is the next turn. */
    class CutIn(val transcript: String) : Turn
}

/** How a stretch with the microphone open over it went: it came to [Done.value], or someone talked [Over] it. */
private sealed interface Cut<out T> {
    class Done<T>(val value: T) : Cut<T>
    class Over(val turn: Turn) : Cut<Nothing>
}

/**
 * Everything the agent has written since the prompt at [sentAt], its messages a paragraph apart. Empty ones
 * add nothing, so one that comes or goes (a turn with no words) doesn't shift what's after it.
 */
internal fun replyText(messages: List<ChatMessage>, sentAt: Int): String =
    messages.drop(sentAt).filterIsInstance<ChatMessage.Assistant>().filter { it.text.isNotBlank() }.joinToString("\n\n") { it.text }

/**
 * What of the speakable reply [now] hasn't been sent yet, after [sent]: what was added to it. Where the reply
 * was rewritten under what was sent (the transcript read again), the words from where the two part; what was
 * already said can't be taken back.
 */
internal fun unsentSpeech(sent: String, now: String): String {
    if (now.startsWith(sent)) return now.substring(sent.length)
    if (now.length <= sent.length) return ""
    val common = now.commonPrefixWith(sent)
    return now.substring(common.indexOfLast { it.isWhitespace() } + 1)
}

/**
 * Why a live call couldn't start, in a line: the vendor's own message when the gateway passed one on (no
 * credits, a bad key), rather than the raw JSON under "Can't reach the gateway".
 */
internal suspend fun liveFailure(result: ApiResult<*>): String {
    val raw = when (result) {
        is ApiResult.Unavailable -> result.message
        is ApiResult.Failed -> result.message
        else -> null
    }
    val vendor = raw?.let { VENDOR_MESSAGE.find(it)?.groupValues?.get(1) }
    return when {
        vendor != null -> getString(Res.string.voice_error_live_vendor, vendor)
        else -> result.errorMessage ?: getString(Res.string.voice_error_live_start)
    }
}

private val VENDOR_MESSAGE = Regex(""""message"\s*:\s*"((?:[^"\\]|\\.)*)"""")

/**
 * A voice error as a banner shows it: its first line that says something, without the provider's request URL
 * or any address's query, fragment or sign-in. A speech provider's failure can come through whole,
 * `url='wss://…?TrustedClientToken=…'` and all, which fills the screen and puts tokens on it.
 */
internal fun briefError(message: String): String {
    val brief = message.lineSequence().map { briefLine(it.take(LINE_MAX)) }.firstOrNull { it.isNotEmpty() }
        ?: return VOICE_FAILED
    if (brief.length <= BRIEF_MAX) return brief
    // Not between the halves of an emoji.
    val cut = if (brief[BRIEF_MAX - 2].isHighSurrogate()) BRIEF_MAX - 2 else BRIEF_MAX - 1
    return brief.take(cut).trimEnd() + "…"
}

private fun briefLine(line: String): String = line.replace(URL_ARGUMENT, "")
    .replace(WORD) { bareAddress(it.value) }
    .replace(SPACES, " ").trim().trimEnd(',', ';', ':').trimEnd()

/**
 * [word] with each address in it cut to the scheme, host and path: the query, fragment and sign-in are where
 * keys and tokens ride, and a query takes the rest of the word with it. Without an address ahead of it, as in
 * `GET /v1/speech?key=…`, a query goes when it sets something; a plain question mark stays. The punctuation that
 * closes a sentence or a bracket stays too.
 */
private fun bareAddress(word: String): String {
    val body = word.trimEnd { it in CLOSERS }
    val tail = word.substring(body.length)
    val schemes = SCHEME.findAll(body).toList()
    val lead = body.take(schemes.firstOrNull()?.range?.first ?: body.length)
    val leadQuery = lead.indexOfFirst(::opensQuery)
    if (leadQuery >= 0) {
        val after = body.substring(leadQuery)
        return if ('=' in after || "://" in after) lead.take(leadQuery) + tail else word
    }
    val brief = StringBuilder(lead)
    for ((i, scheme) in schemes.withIndex()) {
        brief.append(scheme.value)
        val address = signedOut(body.substring(scheme.range.last + 1, schemes.getOrNull(i + 1)?.range?.first ?: body.length))
        val query = address.indexOfFirst(::opensQuery)
        if (query >= 0) return brief.append(address, 0, query).append(tail).toString()
        brief.append(address)
    }
    return brief.append(tail).toString()
}

/**
 * [address] (what follows its scheme) without its sign-in. A password can hold `/`, `@`, `?` or `#`, so with a
 * `user:` in front everything up to the last `@` goes; better a wrong host than a password. Digits after the
 * `:` are a port instead when the only `@`s are in the query, as in `host:8080/x?email=a@b`.
 */
private fun signedOut(address: String): String {
    val authority = address.substringBefore('/')
    val query = address.indexOfFirst(::opensQuery).let { if (it < 0) address.length else it }
    // A port follows a host (a name with a dot, an IP, localhost), not a user: `user:12/34?x@host` is a password.
    val host = authority.substringBeforeLast(':')
    val port = authority.substringAfterLast(':', "").let { it.isNotEmpty() && it.all(Char::isDigit) } &&
        ('.' in host || host.startsWith('[') || host.equals("localhost", ignoreCase = true))
    return when {
        ':' in authority && '@' in address && !(port && address.indexOf('@') > query) -> address.substringAfterLast('@')
        '@' in authority -> address.substring(authority.lastIndexOf('@') + 1)
        else -> address
    }
}

private fun opensQuery(c: Char) = c == '?' || c == '#'

/**
 * Python's `url='…'`, `url=URL('…')` or `url=…` (also `base_url=` and the like), as aiohttp, yarl and httpx put
 * it in their errors; not "url = " in prose. A quoted one runs on past a quote inside it, to the last before a
 * space; an unquoted one runs to the next space.
 */
private val URL_ARGUMENT = Regex(
    """[,;]?\s*\b(?:\w+_)?url\s*=\s*(?:URL\()?(?:'[^']*'(?:[^\s']*')*|"[^"]*"(?:[^\s"]*")*)\)?""" +
        """|[,;]?\s*\b(?:\w+_)?url=\S+""",
    RegexOption.IGNORE_CASE,
)
private val WORD = Regex("""\S+""")
/** No word boundary: a scheme glued on, as in `x_https://`, is still one. */
private val SCHEME = Regex("""[a-z][a-z0-9+.-]*://""", RegexOption.IGNORE_CASE)
private const val CLOSERS = ").,;:'\"]>}"
private val SPACES = Regex("""\s{2,}""")
/** Past this, a line is long enough to cut before it's searched. */
private const val LINE_MAX = 2_000
private const val BRIEF_MAX = 200
private const val VOICE_FAILED = "The voice service failed."
