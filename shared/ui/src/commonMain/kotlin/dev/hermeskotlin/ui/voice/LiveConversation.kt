package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatSession
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.InputAnswers
import dev.hermeskotlin.core.chat.InputRequest
import dev.hermeskotlin.core.chat.SendOutcome
import dev.hermeskotlin.core.chat.VoiceLiveTurn
import dev.hermeskotlin.core.voice.LiveAnswer
import dev.hermeskotlin.core.voice.LiveCall
import dev.hermeskotlin.core.voice.LiveCommands
import dev.hermeskotlin.core.voice.LiveEvent
import dev.hermeskotlin.core.voice.LiveFragment
import dev.hermeskotlin.core.voice.LiveHistoryMessage
import dev.hermeskotlin.core.voice.LiveWireProtocol
import dev.hermeskotlin.core.voice.VoiceAnswers
import dev.hermeskotlin.core.voice.DeviceLock
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import dev.hermeskotlin.core.voice.commentaryChunks
import dev.hermeskotlin.core.voice.delegationPrompt
import dev.hermeskotlin.core.voice.encodeLiveEvent
import dev.hermeskotlin.core.voice.isVoiceStopCommand
import dev.hermeskotlin.core.voice.liveHistory
import dev.hermeskotlin.core.voice.parseLiveEvent
import dev.hermeskotlin.core.voice.speakableCut
import dev.hermeskotlin.core.voice.speakableText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.mapNotNull
import kotlin.concurrent.Volatile
import dev.hermeskotlin.core.voice.ChatTurn
import dev.hermeskotlin.core.voice.LiveTranscripts
import dev.hermeskotlin.core.voice.withEarlierCalls
import dev.hermeskotlin.wearlink.LiveSilence
import dev.hermeskotlin.wearlink.liveSilenceSeconds
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.core.settings.RunningSend
import dev.hermeskotlin.core.voice.LIVE_CALL_CAP_WARNING
import dev.hermeskotlin.core.voice.LIVE_CALL_QUIET_GOODBYE
import dev.hermeskotlin.core.voice.LIVE_CALL_STILL_THERE
import dev.hermeskotlin.core.voice.LiveCallCap
import dev.hermeskotlin.core.voice.LiveCallEndReason
import dev.hermeskotlin.core.voice.LiveCallSound
import dev.hermeskotlin.core.voice.LiveCallSummary
import dev.hermeskotlin.core.voice.liveEngineUsdPerMinute
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString

/**
 * One GPT-Live call in a chat, Desktop's useVoiceLiveConversation: the voice model owns the microphone and
 * the speaker; each request it hands over becomes a Hermes turn in [session], and the reply streams back to
 * it a sentence at a time while Hermes writes it, with the running tool as quiet progress.
 *
 * A newer request stops a turn still running, so what the voice says answers what was asked last.
 */
internal class LiveConversation(
    /** The call; a new one takes its place when a dropped connection is dialled again ([redial]). */
    private var call: LiveCall,
    private val session: ChatSession,
    private val state: MutableStateFlow<VoiceChatState>,
    /** An approval is only taken while the phone is unlocked. */
    private val lock: DeviceLock = DeviceLock.None,
    /** A call the agent placed: what the voice is told to say first, why it called. */
    private val opener: String? = null,
    /** The session has answered or failed; finishing transport setup alone is not a result. */
    private val onConnectionResult: suspend () -> Unit = {},
    /** Where this call's transcript is kept on the device (LiveTranscripts); null keeps nothing. */
    private val recording: LiveTranscripts.Recording? = null,
    /** The same account's and session's earlier calls, for this call's opening history. */
    private val earlier: List<LiveTranscripts.EarlierCall> = emptyList(),
    /**
     * A new chat gets its stored session once the call has said something, without a prompt, so its transcript has a
     * chat to go to even when nothing is handed to Hermes (a watch New chat). Off: only a handed-over request makes it.
     */
    private val startsChat: Boolean = false,
    /** Photos taken during the call, sent with the next request handed to Hermes. */
    private val photos: VoicePhotos = VoicePhotos.None,
    /** The call hangs up after this many seconds of silence on both sides ([LiveSilence]); null never does. */
    silenceSeconds: Int? = null,
    /** A monotonic clock in milliseconds, for the silence and a stalled link's grace. */
    private val now: () -> Long = monotonicMillis(),
    /**
     * The call is through (the voice is up): an Android system call registered for it is made active here, and
     * throwing ends the call ([Res.string.voice_error_system_activation]).
     */
    private val onReady: suspend () -> Unit = {},
    /** A call whose connection drops goes on as a new session for the same call ([LiveRedial]); null ends it as before. */
    private val redial: LiveRedial? = null,
    /** What round 3 adds: the cap, follow-ups, still-there, standby, link sounds (LiveCalls3.kt). */
    private val calls3: LiveCalls3Call = LiveCalls3Call(),
    /** Each request runs as its own task in its own chat (LiveTaskDesk); null: in the call's chat, as before. */
    private val tasks: LiveTaskDesk? = null,
    /** Plays a short sound on the device: the link dropping and back, a task starting and its result. */
    private val sounds: (LiveCallSound) -> Unit = {},
    private val spoken4: () -> dev.hermeskotlin.core.settings.Spoken4Settings = { dev.hermeskotlin.core.settings.Spoken4Settings() },
) {
    /** This call's silence, read when the call starts: a change in settings applies from the next one. */
    private val silence = liveSilenceSeconds(silenceSeconds)?.let { LiveSilence(it, now) }
    private val silenceLimit = liveSilenceSeconds(silenceSeconds) ?: 0
    private val spoken4Decision = Spoken4LiveDecision(state, { spoken4().goAhead }, lock::locked)
    /** What's taken of the transcript couldn't be written yet; said once until it is. */
    private var unsaved = false
    /** What the gateway's answer said besides the SDP: the greeting, a credential fallback, the session to release. */
    @Volatile var answer: LiveAnswer? = null
        private set
    private var closed = false
    private val transcript = ArrayList<LiveFragment>()
    private var eventSeq = 0
    private var delegation: Job? = null
    private var delegationId: String? = null
    /** The question or approval the voice was given to ask; the next request it hands over answers it. */
    private var asking: InputRequest? = null
    /**
     * What was said, by both, since [asking] began: the answer is the person's last words in it. Their transcript
     * lags the voice's, so it's put in order by time, not by when it came; a piece without times goes after the one
     * before it.
     */
    private val heard = ArrayList<Pair<LiveFragment, Long>>()
    /** Each piece the person says, counted: their answer is taken once they stop. */
    private var userPieces = 0
    /** The request an answer is going out for: another handover meanwhile isn't a second answer. */
    private var answering: String? = null
    /** Taking what the person said as the answer, the voice not having handed it over (yet). */
    private var taking: Job? = null
    /**
     * Held while what was said is judged as the answer, until the answer is sent: one judging at a time, so the
     * voice handing over what was just taken waits for it to be in, not for Hermes's whole turn after it.
     */
    private val judging = Mutex()
    /**
     * Where the person's last answer ended in the call (0 when its pieces had no times), while they haven't said
     * anything new since: a handover then is that answer again, not a new request.
     */
    private var answeredUpTo: Long? = null
    private val announced = mutableSetOf<String>()
    /** Approvals the voice said wait for the phone to be unlocked. */
    private val heldBack = mutableSetOf<String>()
    /** The voice was told how to ask for Hermes. */
    private var steered = false
    /** The dialect the call's events speak, named by the gateway's answer to the offer ([answered]). */
    @Volatile private var wire = LiveWireProtocol.Live
    /** The call speaks the frameless dialect (a ChatGPT sign-in): its handoffs carry no words ([LiveEvent.Delegation]). */
    private val frameless get() = wire == LiveWireProtocol.FramelessBidi
    /** The connection dropped and a new session for the call is being opened ([redial]). */
    @Volatile private var reconnecting = false
    /** The new session is to be told it's back, once it's up. */
    private var rejoining = false
    /** The call was closed here because its link stayed down past the grace: that's a drop too. */
    @Volatile private var stalled = false
    /** Requests handed over on a session that dropped: the new one never saw them. */
    private val staleDelegations = mutableSetOf<String>()
    private val cap = LiveCallCap(calls3.capMinutes * 60_000L, now)
    private val stillThere = LiveStillThere(calls3.stillThereSeconds, now)
    private val standby = LiveStandby(calls3.standbySeconds * 1_000L, now)
    private val captions = LiveCaptionTimeline()
    /** Why the call ended, for its [summary]. */
    @Volatile private var endReason = LiveCallEndReason.You
    /** When the voice first came up and when the call ended, on [now]; [offMs]: time on standby. */
    private var upAt: Long? = null
    private var endedAt: Long? = null
    private var offMs = 0L
    private var standbySince = 0L
    /** What the vendor billed, as its close said; only for a call that stayed one session. */
    private var voiceSeconds: Double? = null
    private var sessions = 1
    /** The paid connection is closed while Hermes works ([LiveStandby]) until [wakeUp] says why it's back. */
    @Volatile private var standingBy = false
    private var wakeUp = CompletableDeferred<LiveWake>()
    @Volatile private var wakeTapped = false
    private var loudPolls = 0
    /** The call is between sessions (standby, a drop): what's to be said waits for the next ([send]). */
    @Volatile private var holding = false
    private val heldWhileAway = ArrayList<String>()
    /** What brought the new session up: null for a drop. */
    private var rejoinWake: LiveWake? = null
    /** The voice for the call's tasks ([tasks]). */
    private val taskVoice = object : LiveTaskVoice {
        override fun commentary(delegationId: String?, text: String) = send(LiveCommands.commentary(nextId("say"), delegationId, text))

        override fun progress(delegationId: String?, text: String) = send(LiveCommands.thinking(nextId("think"), delegationId, text))

        override fun tone(tone: LiveTaskTone) = sounds(if (tone == LiveTaskTone.Started) LiveCallSound.TaskStarted else LiveCallSound.TaskResult)
    }

    /** The call's length, why it ended and about what it cost; null for a call that never came up. */
    fun summary(): LiveCallSummary? {
        val up = upAt ?: return null
        val end = endedAt ?: now()
        val engine = answer?.engine ?: "gpt-live"
        return LiveCallSummary(
            durationMs = (end - up).coerceAtLeast(0),
            engine = engine,
            reason = endReason,
            usdPerMinute = calls3.usdPerMinute ?: liveEngineUsdPerMinute(engine),
            voiceSeconds = voiceSeconds.takeIf { sessions == 1 },
            standbyMs = offMs + if (standingBy) (end - standbySince).coerceAtLeast(0) else 0,
        )
    }

    /** What was said in the call, as far as it's kept: for its record in the chat. */
    fun spoken(): List<LiveFragment> = transcript.toList()

    /** Paused for a phone call: what the voice has to say waits ([send]) until it's over. */
    @Volatile private var pausedForCall = false

    /**
     * A phone call rings or is on ([on]), or it's over: the call is muted and what it has to say waits; once it's over
     * the voice hears so and says what came meanwhile (R3-13-5).
     */
    fun otherCall(on: Boolean) {
        if (on == pausedForCall) return
        if (on) {
            speakAside(OTHER_CALL_NOTE)
            call.setMuted(true)
            send(LiveCommands.mute(nextId("mute"), true))
            pausedForCall = true
        } else {
            pausedForCall = false
            val muted = state.value.muted
            call.setMuted(muted)
            send(LiveCommands.mute(nextId(if (muted) "mute" else "unmute"), muted))
            silence?.activity()
            speakAside(OTHER_CALL_OVER)
            if (!holding) {
                val held = heldWhileAway.toList()
                heldWhileAway.clear()
                held.forEach(::send)
            }
        }
    }

    /** A tap on the call: one on standby comes back, and a still-there check is answered. */
    fun wake() {
        wakeTapped = true
        stillThere.heard()
        silence?.activity()
    }

    /** Takes the gateway's [answer] to the offer: its events' dialect is kept for what's sent; the SDP is returned. */
    fun answered(answer: LiveAnswer): String {
        wire = answer.protocol
        this.answer = answer
        return answer.sdp
    }

    /** Frees the call; also when a system call's setup ends before [run] takes the audio over. Once. */
    fun close() {
        if (closed) return
        closed = true
        call.close()
    }

    /** The chat so far, for the voice to open with, with the session's earlier calls where they happened. */
    fun history(): List<LiveHistoryMessage> = liveHistory(
        withEarlierCalls(
            session.state.value.messages.mapNotNull { message ->
                when (message) {
                    is ChatMessage.User -> ChatTurn(message.timestamp, LiveFragment.Speaker.User, message.text)
                    is ChatMessage.Assistant -> ChatTurn(message.timestamp, LiveFragment.Speaker.Assistant, speakableText(message.text))
                    else -> null
                }
            },
            earlier,
        ),
    )

    /** Keeps a piece of the transcript; the first time one can't be written, the panel says so. */
    private suspend fun keep(write: suspend (LiveTranscripts.Recording) -> Boolean) {
        val r = recording ?: return
        if (write(r)) {
            unsaved = false
        } else if (!unsaved) {
            unsaved = true
            val why = runCatching { getString(Res.string.live_calls_transcript_unsaved) }.getOrNull() ?: TRANSCRIPT_UNSAVED
            state.update { it.copy(error = why) }
        }
    }

    /**
     * Runs the call until it ends: hung up, "stop" said, or dropped. [connect] opens it (it throws when it
     * can't). Returns what went wrong, or null for an ending the person chose.
     */
    suspend fun run(connect: suspend () -> Unit): String? = coroutineScope {
        var starting: Job? = null
        // Why a silence ends it, in words read now, so the hang-up itself never waits.
        val silenceReason = silence?.let {
            runCatching { getPluralString(Res.plurals.live_calls_ended_silence, silenceLimit, silenceLimit) }.getOrNull()
                ?: "The live call ended after $silenceLimit seconds of silence."
        }
        val ended = CompletableDeferred<String?>()
        val started = CompletableDeferred<Unit>()
        // Why the call ends, kept for its summary with the first ending that takes.
        fun finish(reason: LiveCallEndReason, why: String?) {
            if (!ended.isCompleted) endReason = reason
            ended.complete(why)
        }
        val capReason = liveCapReason(calls3.capMinutes)
        try {
            connect()
        } catch (e: CancellationException) {
            close()
            throw e
        } catch (e: Exception) {
            close()
            return@coroutineScope e.message ?: getString(Res.string.voice_error_live_start)
        }
        state.update { it.copy(phase = VoicePhase.Listening) }
        // The call moved off a credential that couldn't take it: said once, as the call starts.
        answer?.let { liveAuthFallbackText(it) }?.let { notice -> state.update { it.copy(error = notice) } }
        // A system call registered for this one goes active once the voice is up; one Android refuses ends the call.
        val activation = Mutex()
        var activated = false
        suspend fun activateSystemCall(): Boolean = activation.withLock {
            if (ended.isCompleted) return@withLock false
            if (activated) return@withLock true
            try {
                onReady()
                activated = true
                true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                finish(LiveCallEndReason.Ended, runCatching { getString(Res.string.live_calls_system_activation) }.getOrNull() ?: SYSTEM_ACTIVATION)
                false
            }
        }
        val poll = launch {
            // Since when WebRTC has reported the link down: past the redial's grace, the call is taken as dropped.
            var unlinkedAt: Long? = null
            while (isActive) {
                val linkedNow = call.linked()
                if (redial != null && started.isCompleted && !reconnecting && !standingBy) {
                    unlinkedAt = if (linkedNow) null else unlinkedAt ?: now()
                    if (unlinkedAt != null && now() - unlinkedAt >= redial.graceMs) {
                        unlinkedAt = null
                        // Its events end, and the reader dials again.
                        stalled = true
                        call.close()
                    }
                }
                val speaking = !reconnecting && !standingBy && call.speaking()
                if (speaking) {
                    if (!activateSystemCall()) return@launch
                    onConnectionResult()
                }
                // On standby the call's microphone is closed: the device's own recording hears the room.
                val mic = if (standingBy) redial?.gap?.level() ?: 0f else call.micLevel()
                captions.tick(speaking, POLL_MS)
                val waitingOnYou = session.state.value.inputRequests.isNotEmpty() || state.value.spoken4Decision != null
                // A phone call holds the silence too: being away on one isn't leaving the call.
                val working = (delegationId != null || delegation?.isActive == true || tasks?.working == true) && !waitingOnYou || pausedForCall
                val linkUp = linkedNow && !reconnecting && !standingBy
                // The voice playing or the person at the microphone; held while Hermes works or the link is down.
                // Muted, or waiting for an answer, the silence runs. Once: the call hangs up as Hang up does, saying why;
                // with the still-there check on, the voice asks first and hangs up after a goodbye only if no one answers.
                val quiet = silence?.sample(playing = speaking, micLevel = mic, muted = state.value.muted, working = working, linked = linkUp) == true
                if (stillThere.asked) {
                    if (stillThere.sample(speaking, mic, state.value.muted, working, linkUp)) {
                        launch { goodbyeThenEnd { finish(LiveCallEndReason.Idle, silenceReason) } }
                    }
                } else if (quiet && !standingBy) {
                    if (stillThere.enabled) {
                        stillThere.ask()
                        speakAside(LIVE_CALL_STILL_THERE)
                    } else {
                        finish(LiveCallEndReason.Idle, silenceReason)
                    }
                }
                when (cap.tick()) {
                    LiveCallCap.Step.Warn -> speakAside(LIVE_CALL_CAP_WARNING)
                    LiveCallCap.Step.HangUp -> finish(LiveCallEndReason.Cap, capReason)
                    LiveCallCap.Step.None -> Unit
                }
                // A task's result, told at a quiet moment (LiveTaskDesk).
                val holdingSpeech = spoken4().stopHold && dev.hermeskotlin.core.voice.StopHolds.holding()
                if (!standingBy && !reconnecting && !pausedForCall && !holdingSpeech) tasks?.release(speaking, mic)?.let { speak(null, it) }
                // Standby: closed while only Hermes works, back when there's something to say or hear (LiveStandby).
                if (redial != null && started.isCompleted && !reconnecting && !standingBy && !ended.isCompleted && !pausedForCall &&
                    standby.sample(speaking, mic, working, asking = asking != null || waitingOnYou || tasks?.hasResults == true, linked = linkUp)
                ) {
                    goStandby(redial)
                } else if (standingBy && !wakeUp.isCompleted && !pausedForCall) {
                    loudPolls = if (mic >= LiveStandby.WAKE_LEVEL && !state.value.muted) loudPolls + 1 else 0
                    when {
                        wakeTapped -> wakeUp.complete(LiveWake.Tap)
                        loudPolls >= WAKE_POLLS -> wakeUp.complete(LiveWake.Speech)
                        waitingOnYou -> wakeUp.complete(LiveWake.Question)
                        !working || tasks?.hasResults == true -> wakeUp.complete(LiveWake.Result)
                    }
                }
                state.update {
                    it.copy(
                        phase = when {
                            reconnecting -> VoicePhase.Connecting
                            speaking -> VoicePhase.Speaking
                            // Or the turn after an answer taken from what was said.
                            delegationId != null || delegation?.isActive == true || standingBy -> VoicePhase.Thinking
                            else -> VoicePhase.Listening
                        },
                        level = if (it.muted || speaking || reconnecting) 0f else mic,
                        waitingOnYou = waitingOnYou,
                        calls3 = it.calls3.copy(
                            voiceCaption = captions.view(),
                            standby = standingBy,
                            tasks = tasks?.views ?: it.calls3.tasks,
                        ),
                    )
                }
                delay(POLL_MS)
            }
        }
        // The call's chat gets its stored session (a new chat, with its first request): its transcript goes there.
        val sessionWatch = recording?.let { r ->
            launch {
                val id = session.state.mapNotNull { it.storedSessionId }.first()
                keep { r.session(id) }
            }
        }
        val reader = launch {
            var utterance = StringBuilder()
            var settle: Job? = null
            // A frameless handoff (ChatGPT sign-in) carries no words and can come on either side of the person's last
            // word: it's paired with one settled utterance, never with the last user turn in the chat (upstream #740).
            var eligible = true
            var ready: String? = null
            var pending: LiveEvent.Delegation? = null
            var spoken4Fresh = false
            var deadline: Job? = null
            fun handOver(event: LiveEvent.Delegation, words: String) {
                val id = event.id
                pending = null
                deadline?.cancel()
                ready = null
                if (asking != null || session.state.value.inputRequests.isNotEmpty()) {
                    send(LiveCommands.commentary(nextId("say"), id, WAITING_ELSEWHERE))
                } else if (answeredUpTo == null && !ended.isCompleted) {
                    delegate(id, words, delegationPrompt(contextWindow()).context, event.requiresApproval)
                }
            }
            fun waitForWords(event: LiveEvent.Delegation) {
                // The latest handoff wins, but it doesn't push the deadline back.
                pending = event
                if (deadline?.isActive == true) return
                deadline = launch {
                    delay(HANDOFF_WAIT_MS)
                    val expired = pending ?: return@launch
                    pending = null
                    send(LiveCommands.commentary(nextId("say"), expired.id, if (answeredUpTo != null) ALREADY_ANSWERED else REPEAT_REQUEST))
                }
            }
            while (true) {
            // A new session (after a drop or standby) never answers a handoff the old one made.
            pending = null
            deadline?.cancel()
            ready = null
            eligible = true
            spoken4Decision.cancel()
            val events = call.events
            try {
            for (raw in events) {
                val parsed = parseLiveEvent(raw)
                // Transcript that can't be read is kept as it came, never used as context.
                if (parsed == null && "transcript" in raw) keep { it.raw(raw) }
                when (val event = parsed) {
                    is LiveEvent.Transcript -> {
                        if (event.fragment.speaker == LiveFragment.Speaker.Assistant) {
                            if (!activateSystemCall()) break
                            onConnectionResult()
                        }
                        // Words heard or said are sound too; their absence alone is never taken as silence.
                        if (event.fragment.text.isNotBlank()) silence?.activity()
                        // Each piece the call sends, kept once, in order.
                        keep { it.add(event.fragment) }
                        // The person's first words in a new chat give it its session (once; never for silence,
                        // noise or the voice speaking alone).
                        if (startsChat && recording != null && starting == null && event.fragment.speaker == LiveFragment.Speaker.User &&
                            event.fragment.text.any { it.isLetterOrDigit() } &&
                            session.state.value.storedSessionId == null
                        ) {
                            starting = this@coroutineScope.launch { session.startStored() }
                        }
                        transcript += event.fragment
                        if (transcript.size > MAX_FRAGMENTS) transcript.subList(0, transcript.size - KEPT_FRAGMENTS).clear()
                        caption(event.fragment)
                        val fragment = event.fragment
                        if (asking != null) heard += fragment to (if (timed(fragment)) fragment.startMs else heard.lastOrNull()?.second ?: 0)
                        if (fragment.speaker != LiveFragment.Speaker.User) {
                            spoken4Decision.spokenByAssistant(fragment.text)
                            continue
                        }
                        if (utterance.isEmpty()) spoken4Fresh = spoken4Decision.wordsWereStarted()
                        if (spoken4().stopHold && fragment.text.isNotBlank()) dev.hermeskotlin.core.voice.StopHolds.talking()
                        // Words from them: they're there, and a result waits until they're done.
                        if (fragment.text.any { it.isLetterOrDigit() }) {
                            stillThere.heard()
                            tasks?.sound()
                        }
                        userPieces++
                        // New words, said after the answer; without times to tell, any that come now.
                        val upTo = answeredUpTo
                        if (fragment.text.isNotBlank() && upTo != null && (upTo == 0L || !timed(fragment) || fragment.startMs > upTo)) {
                            answeredUpTo = null
                        }
                        // The voice answers a bare "stop" itself and never hands it over, so the whole utterance is
                        // judged once it settles: "stop" ends the call, "stop the container" is a request.
                        ready = null
                        // Words said while Hermes waits on an answer, or right after one, are never a new request.
                        if (frameless && (asking != null || session.state.value.inputRequests.isNotEmpty() || answeredUpTo != null)) {
                            eligible = false
                        }
                        utterance.append(event.fragment.text)
                        settle?.cancel()
                        settle = launch {
                            delay(UTTERANCE_SETTLE_MS)
                            val canDelegate = eligible
                            eligible = true
                            if (spoken4().stopHold) dev.hermeskotlin.core.voice.StopHolds.doneTalking()
                            val said = utterance.toString()
                            utterance = StringBuilder()
                            if (isVoiceStopCommand(said)) {
                                finish(LiveCallEndReason.Goodbye, null)
                                return@launch
                            }
                            if (spoken4Decision.heard(said, spoken4Fresh, userPieces)) {
                                pending = null
                                deadline?.cancel()
                                return@launch
                            }
                            if (frameless && said.isNotBlank() && canDelegate && answeredUpTo == null) {
                                val words = said.trim().replace(SPACES, " ")
                                val id = pending
                                if (id != null) {
                                    handOver(id, words)
                                } else if (asking == null && session.state.value.inputRequests.isEmpty()) {
                                    // Ready for a handoff that comes a little after; the voice may answer it itself.
                                    ready = words
                                    delay(NEW_WORDS_WAIT_MS)
                                    ready = null
                                    return@launch
                                }
                            }
                            // The voice may well talk on instead of handing the answer over: a clear one is taken
                            // as it is.
                            val asked = asking ?: return@launch
                            if (!judging.isLocked && answering != asked.id && VoiceAnswers.takesAsAnswer(asked, lastWords(putToThem = true))) {
                                taking = this@coroutineScope.launch { answerAsked(null, asked) }
                            }
                        }
                    }
                    is LiveEvent.Delegation -> {
                        // Frameless: the request is the utterance it pairs with ([handOver]), not the last user turn.
                        val ask = if (frameless) null else delegationPrompt(contextWindow())
                        val asked = asking
                        when {
                            ask != null && ask.prompt.isNotEmpty() && isVoiceStopCommand(ask.prompt) -> finish(LiveCallEndReason.Goodbye, null)
                            // The answer to what Hermes asked, not a new request: the turn waiting on it goes on.
                            // Once one taken meanwhile is in, it's that one.
                            asked != null -> launch { answerAsked(event.id, asked) }
                            ask == null -> {
                                val words = ready
                                when {
                                    session.state.value.inputRequests.isNotEmpty() ->
                                        send(LiveCommands.commentary(nextId("say"), event.id, WAITING_ELSEWHERE))
                                    words == null -> waitForWords(event)
                                    else -> handOver(event, words)
                                }
                            }
                            // Nothing said since the answer, yet: the same answer handed over again, unless new words
                            // come in late.
                            answeredUpTo != null -> launch {
                                withTimeoutOrNull(NEW_WORDS_WAIT_MS) { while (answeredUpTo != null) delay(POLL_MS) }
                                val again = delegationPrompt(contextWindow())
                                when {
                                    answeredUpTo != null -> send(LiveCommands.commentary(nextId("say"), event.id, ALREADY_ANSWERED))
                                    isVoiceStopCommand(again.prompt) -> finish(LiveCallEndReason.Goodbye, null)
                                    session.state.value.inputRequests.isNotEmpty() -> send(
                                        LiveCommands.commentary(nextId("say"), event.id, WAITING_ELSEWHERE),
                                    )
                                    else -> delegate(event.id, again.prompt, again.context, event.requiresApproval)
                                }
                            }
                            // A new request would stop the turn that waits on an answer.
                            session.state.value.inputRequests.isNotEmpty() -> send(
                                LiveCommands.commentary(nextId("say"), event.id, WAITING_ELSEWHERE),
                            )
                            else -> delegate(event.id, ask.prompt, ask.context, event.requiresApproval)
                        }
                    }
                    is LiveEvent.Failure -> {
                        onConnectionResult()
                        state.update { it.copy(error = event.message) }
                    }
                    is LiveEvent.Closed -> {
                        if (voiceSeconds == null) voiceSeconds = event.usageSeconds
                        // A session closed here for standby: not the call's end.
                        if (standingBy) break
                        finish(
                            LiveCallEndReason.Ended,
                            if (event.reason == "closed") {
                                getString(Res.string.voice_error_live_ended)
                            } else {
                                getString(Res.string.voice_error_live_ended_because, event.reason)
                            },
                        )
                        break
                    }
                    LiveEvent.Started -> {
                        if (!activateSystemCall()) break
                        onConnectionResult()
                        // The session is ready: the silence counts from here, not while dialling; so do the cap and the summary.
                        silence?.start()
                        cap.start()
                        if (upAt == null) upAt = now()
                        started.complete(Unit)
                        if (rejoining) {
                            rejoining = false
                            launch { rejoin() }
                        }
                    }
                    null -> Unit
                }
            }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The call's events failed (a desktop call's link failing): it dropped, as when they end.
            }
            // On standby, closed here: a new session once something wakes it (LiveStandby).
            if (standingBy && redial != null && !ended.isCompleted) {
                if (redialed(redial, wakeUp.await())) continue
                break
            }
            // Hung up, "stop" said, or ended by the voice: nothing to dial again for. A drop goes on as a new session.
            val lost = stalled || call.dropped()
            stalled = false
            if (ended.isCompleted || redial == null || !started.isCompleted || !lost || !redialed(redial)) break
            }
            finish(LiveCallEndReason.Dropped, runCatching { getString(Res.string.voice_error_live_dropped) }.getOrNull() ?: DROPPED)
        }
        // A call the agent placed: the voice says why first, once it's up (it drops what comes earlier). Any other call
        // opens with the profile's greeting (`voice.greeting`), when it has one, in the voice's own words.
        val greeting = answer?.greeting?.takeIf { it.isNotBlank() }
        if (opener != null || greeting != null) {
            launch {
                started.await()
                speakAside(opener ?: greeting!!)
            }
        }
        // A question or an approval Hermes stops on goes to the voice to ask, once each; not before the voice is up,
        // which drops what comes earlier.
        // One at a time: the next waits until the last is answered. Looked at again now and then too, for an approval
        // held back while the phone was locked.
        val asker = launch {
            started.await()
            while (isActive) {
                val chat = session.state.value
                asking?.let { if (!waiting(it)) asking = null }
                if (asking == null) askNext(chat)
                withTimeoutOrNull(LOCK_CHECK_MS) { session.state.first { it !== chat } }
            }
        }
        try {
            ended.await()
        } finally {
            endedAt = now()
            tasks?.close()
            started.cancel()
            asker.cancel()
            poll.cancel()
            reader.cancel()
            taking?.cancel()
            spoken4Decision.cancel()
            if (spoken4().stopHold) dev.hermeskotlin.core.voice.StopHolds.doneTalking()
            delegation?.cancel()
            redial?.gap?.cancel()
            send(LiveCommands.close())
            close()
            // The call is gone (its microphone and media closed); a chat still being made for its words is given a
            // moment to be made, and the words to go to it; never longer.
            starting?.let { making ->
                withContext(NonCancellable) {
                    withTimeoutOrNull(START_WAIT_MS) {
                        making.join()
                        if (session.state.value.storedSessionId != null) sessionWatch?.join()
                    }
                }
                making.cancel()
            }
            sessionWatch?.cancel()
            // What's still waiting is written as the call goes, whatever ended it.
            recording?.let { r -> withContext(NonCancellable) { runCatching { r.flush() } } }
        }
    }

    fun setMuted(muted: Boolean) {
        call.setMuted(muted)
        send(LiveCommands.mute(nextId(if (muted) "mute" else "unmute"), muted))
    }

    /** Shows [fragment] as captions: the speaker's words so far, or theirs anew once the other one spoke. */
    private fun caption(fragment: LiveFragment) {
        // Timed to the audio: the voice's words show as they're heard; theirs, over it, cut it short (LiveCalls3.kt).
        if (fragment.speaker == LiveFragment.Speaker.Assistant) captions.voice(fragment.text)
        else if (fragment.text.any { it.isLetterOrDigit() }) captions.user()
        captionWords(fragment)
    }

    private fun captionWords(fragment: LiveFragment) = state.update {
        val voice = fragment.speaker == LiveFragment.Speaker.Assistant
        val words = (if (it.caption != null && it.captionIsVoice == voice) it.caption + fragment.text else fragment.text).trimStart()
        // The tail that fits, from a word's start.
        val shown = if (words.length <= CAPTION_CHARS) words else "…" + words.takeLast(CAPTION_CHARS).substringAfter(' ')
        it.copy(caption = shown.ifBlank { null }, captionIsVoice = voice)
    }

    /** The recent conversation, oldest first: the last five minutes, at most 80 pieces. */
    private fun contextWindow(): List<LiveFragment> {
        val last = transcript.lastOrNull() ?: return emptyList()
        return transcript.filter { it.endMs >= last.endMs - CONTEXT_WINDOW_MS }.takeLast(CONTEXT_FRAGMENTS)
    }

    private fun CoroutineScope.delegate(id: String, prompt: String, context: String, flagged: Boolean = false) {
        if (spoken4Decision.alreadyHandled(prompt, userPieces)) return
        val route = dev.hermeskotlin.core.voice.spoken4Route(prompt, spoken4().prefixRules)
        val words = route?.text ?: prompt
        if (words.isBlank()) return
        val requiresApproval = flagged || dev.hermeskotlin.core.voice.GoAheadCheck.needsConfirmation(prompt, route)
        if (spoken4Decision.hold(this, prompt, words, userPieces, requiresApproval, { question ->
                send(LiveCommands.commentary(nextId("say"), id, question))
            }, { dispatchSpoken4(id, words, "", route) })
        ) return
        dispatchSpoken4(id, words, context.takeUnless { spoken4().goAhead || spoken4Decision.hasHeldRequest }.orEmpty(), route)
    }

    private fun CoroutineScope.dispatchSpoken4(id: String, words: String, context: String, route: dev.hermeskotlin.core.voice.Spoken4Routed?) {
        if (route?.model == null && route?.bot == null) return dispatch(id, words, context)
        launch {
            spoken4WithRoute(session, route, failure = { speak(id, spoken4RouteError()); Unit }) { routed ->
                if (routed === session && tasks == null) dispatch(id, words, context) else answer(id, words, context, routed)
            }
        }
    }

    private fun CoroutineScope.dispatch(id: String, prompt: String, context: String) {
        // Parallel tasks: each request is its own task, or asks about them (LiveTaskDesk).
        tasks?.let { desk ->
            desk.handle(this, id, prompt, context, taskVoice)
            return
        }
        // Hermes still works on the last request: this one is steered into it rather than stopping it (R3-25-1).
        if (calls3.followUps != RunningSend.StopAndSend && delegation?.isActive == true) {
            launch { followUp(id, prompt, context) }
            return
        }
        delegation?.cancel()
        delegationId = id
        // The request it replaces doesn't clear its tool once it's no longer the current one.
        state.update { it.copy(working = null) }
        delegation = launch {
            try {
                answer(id, prompt, context)
            } finally {
                if (delegationId == id) {
                    delegationId = null
                    state.update { it.copy(working = null) }
                }
            }
        }
    }

    /**
     * A request handed over while Hermes works on the last one goes into the running turn with `session.steer`, after
     * hermes-android-assistant's DelegationBridge (MIT, offlinehacker @3781360: steerFollowups, unconfirmedSteer). The
     * turn may not have started yet: it's waited on a while. Finished meanwhile, it's a new request as before. A steer
     * refused or not confirmed is said so, never sent again, and never turned into a stop.
     */
    private suspend fun CoroutineScope.followUp(id: String, prompt: String, context: String) {
        withTimeoutOrNull(STEER_WAIT_MS) { session.state.first { it.running || delegation?.isActive != true } }
        if (!session.state.value.running) {
            dispatch(id, prompt, context)
            return
        }
        val said = when (session.steer(prompt, fallbackToPrompt = false)) {
            SendOutcome.Sent -> STEERED
            SendOutcome.Unsettled -> STEER_UNCONFIRMED
            SendOutcome.NotSent -> {
                state.update { it.copy(error = session.state.value.error ?: liveSteerRefusedText()) }
                STEER_REFUSED
            }
        }
        send(LiveCommands.commentary(nextId("say"), id, said))
    }

    /** Sends the request to Hermes and feeds the reply to the voice as it streams. */
    private suspend fun answer(id: String, prompt: String, context: String, session: ChatSession = this.session) {
        val shown = photos.take()
        val sent = session.stopAndSubmit(prompt, shown, voiceLive = VoiceLiveTurn(context)).outcome
        if (sent != SendOutcome.Sent) photos.restore(shown)
        if (sent != SendOutcome.Sent) {
            speak(id, getString(Res.string.voice_said_unreachable))
            state.update { it.copy(error = session.state.value.error ?: getString(Res.string.voice_error_send_to_hermes)) }
            return
        }
        // The prompt just sent. A history reload swaps its key for its stored row's; then it's the last prompt.
        val askedKey = session.state.value.messages.lastOrNull { it is ChatMessage.User }?.key
        fun queued(chat: ChatState) = chat.messages.any { it.key == askedKey && it is ChatMessage.User && it.queued }
        // A prompt queued behind a turn that wouldn't stop: that turn isn't its answer. Its own turn starts
        // once that one ends, or the prompt was dropped (a Stop in the chat drops the queue).
        if (queued(session.state.value)) {
            session.state.first { !queued(it) || !it.running }
            withTimeoutOrNull(TURN_START_MS) { session.state.first { !queued(it) } }
            val chat = session.state.value
            when {
                queued(chat) -> return send(LiveCommands.thinking(nextId("think"), id, "That request is still waiting in Hermes's queue."))
                chat.messages.none { it.key == askedKey } -> return send(LiveCommands.thinking(nextId("think"), id, "That request was dropped before Hermes ran it."))
            }
        }
        withTimeoutOrNull(TURN_START_MS) { session.state.first { it.running } }
        relayTurn(id, askedKey, session = session)
    }

    /**
     * Feeds the voice the replies to the prompt [askedKey] as they stream, until its turn ends. [alreadySaid] is
     * what of each reply was there before, not to be said again.
     */
    private suspend fun relayTurn(id: String?, askedKey: String?, alreadySaid: List<String> = emptyList(), session: ChatSession = this.session) {
        fun asked(chat: ChatState) = chat.messages.indexOfFirst { it.key == askedKey }.takeIf { it >= 0 }
            ?: chat.messages.indexOfLast { it is ChatMessage.User }
        // The markdown spoken so far of each reply of the turn, in order. A reply reloaded from history that
        // no longer starts with it counts as spoken, so nothing is said twice.
        val spoken = alreadySaid.toMutableList()
        var spokeAny = false
        var tool: String? = null
        session.state.first { chat ->
            val asked = asked(chat)
            val replies = if (asked < 0) emptyList() else chat.messages.drop(asked + 1).filterIsInstance<ChatMessage.Assistant>()
            val running = replies.lastOrNull()?.tools?.lastOrNull { it.running }?.let { it.detail ?: it.name }
            // The chip follows the tool running now, and goes once it's done.
            if (running != tool) {
                tool = running
                state.update { it.copy(working = running) }
                if (running != null) send(LiveCommands.thinking(nextId("think"), id, "Hermes is working: $running. Not done yet."))
            }
            replies.forEachIndexed { i, reply ->
                val before = spoken.getOrNull(i).orEmpty()
                val from = if (reply.text.startsWith(before)) before.length else reply.text.length
                // A reply still streaming goes a whole sentence at a time; a finished one goes to its end.
                val end = maxOf(from, if (reply.streaming && chat.running) speakableCut(reply.text) else reply.text.length)
                if (end > from) spokeAny = speak(id, reply.text.substring(from, end)) || spokeAny
                if (i < spoken.size) spoken[i] = reply.text.substring(0, end) else spoken += reply.text.substring(0, end)
            }
            if (!chat.running && !spokeAny) send(LiveCommands.thinking(nextId("think"), id, "Hermes finished that request without a spoken result."))
            !chat.running
        }
    }

    /** Hands the voice the next question or approval [chat] waits on to ask, or says why it can't. */
    private suspend fun askNext(chat: ChatState) {
        val request = chat.inputRequests.firstOrNull { VoiceAnswers.canAsk(it) && it.id !in announced } ?: return
        // From a locked phone an approval isn't taken; it's asked once the phone is unlocked.
        if (request is InputRequest.Approval && lock.locked()) {
            if (request.id !in heldBack) speakAside(getString(Res.string.voice_said_unlock_for_approval))
            heldBack += request.id
            return
        }
        announced += request.id
        // Several questions at once are too many to take by ear.
        val prompt = askPrompt(request) ?: return speakAside(getString(Res.string.voice_said_questions_in_chat))
        if (!steered) send(LiveCommands.instructions(nextId("steer"), ASKING_INSTRUCTIONS))
        steered = true
        heard.clear()
        asking = request
        // Kept in English with the question it leads into: VoiceAnswers asks and understands answers in English only.
        speakAside("Hermes needs an answer before it goes on. $prompt")
    }

    /**
     * The person's last words in [heard], in the call's order: what they said after the voice last spoke before them.
     * The voice answering them doesn't cut them short, even when its words came first. [putToThem]: only once the voice
     * asked them something before those words. The end of what it said before it was given the question can still
     * come in after, and a "yeah" to that isn't the answer.
     */
    private fun lastWordsSaid(putToThem: Boolean = false): List<LiveFragment> {
        // Stable: pieces at the same time keep the order they came in.
        val inOrder = heard.sortedBy { it.second }.map { it.first }.filter { it.text.isNotBlank() }
        val last = inOrder.indexOfLast { it.speaker == LiveFragment.Speaker.User }
        if (last < 0) return emptyList()
        val voice = inOrder.subList(0, last).indexOfLast { it.speaker != LiveFragment.Speaker.User }
        // Only what's said after the voice asked: words from before it, late to come in, aren't the answer.
        if (voice < 0) return emptyList()
        if (putToThem && !askedThem(inOrder.subList(0, voice + 1))) return emptyList()
        return inOrder.subList(voice + 1, last + 1)
    }

    /**
     * Whether the voice, in [said], put the question to them: it asked something, and for an approval it offered an
     * answer too. "Want me to keep you posted?", left over from before, isn't asking for the approval.
     */
    private fun askedThem(said: List<LiveFragment>): Boolean {
        val voice = said.filter { it.speaker != LiveFragment.Speaker.User }.joinToString("") { it.text }
        if ('?' !in voice) return false
        if (asking !is InputRequest.Approval) return true
        val words = voice.lowercase().split(NOT_A_WORD).toSet()
        return APPROVAL_CUES.any { it in words }
    }

    /** Whether [fragment] says when in the call it was said. */
    private fun timed(fragment: LiveFragment) = fragment.startMs > 0 || fragment.endMs > 0

    private fun lastWords(putToThem: Boolean = false): String = lastWordsSaid(putToThem).joinToString("") { it.text }

    /** Whether [request] still waits on an answer. */
    private fun waiting(request: InputRequest) = session.state.value.inputRequests.any { it.id == request.id }

    /**
     * Takes the request the voice handed over as the answer to [request], the one it was given to ask, in the
     * person's own words: never the voice's paraphrase, which may restate an earlier request as if it were the
     * answer. Their words may still be on the way when the voice hands over; with none, or none that are clear, it's
     * asked again. Never a new request either: one handed over twice, or after the answer came from the screen,
     * would stop the turn that just got its answer. With no [id] the voice didn't hand anything over: what the person
     * said is taken as it is ([VoiceAnswers.takesAsAnswer]), and nothing is said when it's already in.
     */
    private suspend fun answerAsked(id: String?, request: InputRequest) {
        judging.lock()
        var judged = false
        fun letGo() {
            if (!judged) judging.unlock()
            judged = true
        }
        try {
            judgeAnswer(id, request, ::letGo)
        } finally {
            letGo()
        }
    }

    /** [answerAsked] while it judges; [sent] once the answer is in, or isn't going. */
    private suspend fun judgeAnswer(id: String?, request: InputRequest, sent: () -> Unit) {
        fun alreadyAnswered() {
            if (id != null) send(LiveCommands.commentary(nextId("say"), id, ALREADY_ANSWERED))
        }
        if (!waiting(request) || answering == request.id) return alreadyAnswered()
        withTimeoutOrNull(WORDS_WAIT_MS) { while (lastWords().isBlank()) delay(POLL_MS) }
        // Not a word before they stop: "yes… but not on prod" isn't a yes.
        withTimeoutOrNull(MAX_ANSWER_MS) {
            do {
                val pieces = userPieces
                delay(UTTERANCE_SETTLE_MS)
            } while (userPieces != pieces)
        }
        if (asking?.id != request.id || !waiting(request) || answering == request.id) return alreadyAnswered()
        if (request is InputRequest.Approval && lock.locked()) {
            return send(LiveCommands.commentary(nextId("say"), id, "The phone locked. Ask the user to unlock it, then to say it again."))
        }
        // Taken without a handover only once the voice asked: else it's the voice's to hand over.
        val words = lastWordsSaid(putToThem = id == null)
        if (id == null && words.isEmpty()) return
        val said = words.joinToString("") { it.text }.trim()
        val wasHeard = heard.toList()
        heard.clear()
        val answer = when (request) {
            is InputRequest.Approval -> VoiceAnswers.approval(request, said)?.let(InputAnswers::approval)
            is InputRequest.Clarify -> VoiceAnswers.clarify(request.questions.single(), said)
                .takeIf { it.isNotEmpty() }
                ?.let { InputAnswers.clarify(request, listOf(it)) }
            else -> null
        }
        if (answer == null) return send(LiveCommands.commentary(nextId("say"), id, "That wasn't clear. ${askPrompt(request)}"))
        // Before the answer goes: the turn's replies so far were there before it, and aren't said again.
        val askedKey = session.state.value.messages.lastOrNull { it is ChatMessage.User }?.key
        val before = session.state.value.messages.let { messages ->
            val from = messages.indexOfLast { it.key == askedKey }
            messages.drop(from + 1).filterIsInstance<ChatMessage.Assistant>().map { it.text }
        }
        answering = request.id
        val answered = try {
            session.answer(request, answer)
        } finally {
            answering = null
        }
        if (answered) {
            asking = null
            answeredUpTo = words.maxOf { it.endMs }
        } else {
            // A handover of the same words, waiting meanwhile, tries them again.
            heard.addAll(0, wasHeard)
        }
        sent()
        if (!answered) {
            // Still asking: what's said next is another go at the answer, not a request that stops the turn.
            send(LiveCommands.commentary(nextId("say"), id, "The answer couldn't reach Hermes. Ask the user to say it again."))
            state.update { it.copy(error = session.state.value.error ?: getString(Res.string.voice_error_send_answer)) }
            return
        }
        send(LiveCommands.thinking(nextId("think"), id, "Hermes has the answer and carries on."))
        // A turn no request of this call started (the one that rang): what it says next goes to the voice too.
        if (delegation?.isActive == true) return
        delegationId = id
        delegation = currentCoroutineContext().job
        try {
            relayTurn(id, askedKey, before)
        } finally {
            if (delegationId == id) {
                delegationId = null
                state.update { it.copy(working = null) }
            }
        }
    }

    /** What the voice asks for [request]; null for one it can't take by ear. */
    private fun askPrompt(request: InputRequest): String? = when {
        request is InputRequest.Approval -> VoiceAnswers.approvalPrompt(request)
        // The gateway sends even a lone question as a batch of one.
        request is InputRequest.Clarify && request.questions.size == 1 -> VoiceAnswers.questionPrompt(request.questions.single())
        else -> null
    }

    /** Tells the voice something outside any request's result, for it to say in its own words. */
    private fun speakAside(content: String) = send(LiveCommands.commentary(nextId("say"), delegationId, content))

    /** Hands [markdown] to the voice as it should sound; false when none of it is speakable. */
    private fun speak(delegationId: String?, markdown: String): Boolean {
        val text = speakableText(markdown)
        // Frameless splits by UTF-8 bytes as it sends ([encodeLiveEvent]); splitting by UTF-16 first can tear a pair.
        val chunks = if (frameless) listOf(text.replace(SPACES, " ").trim()).filter { it.isNotEmpty() } else commentaryChunks(text)
        for (chunk in chunks) send(LiveCommands.commentary(nextId("say"), delegationId, chunk))
        return chunks.isNotEmpty()
    }

    /** Sends [event] in the dialect the call speaks: a long append can go out as several frames. */
    private fun send(event: String) {
        // Between sessions (standby, a drop), what's to be said waits for the next one, which [rejoin] gives it; so it does
        // through a phone call.
        if (holding || pausedForCall) {
            if (heldWhileAway.size < MAX_HELD) heldWhileAway += event
            return
        }
        for (frame in encodeLiveEvent(wire, withoutStaleDelegation(event, staleDelegations))) call.send(frame)
    }

    /**
     * Standby: the paid session is closed while only Hermes works; the device's own microphone keeps listening (the
     * redial's gap recording), and [wakeUp] brings a new session up with the call so far ([redialed]).
     */
    private fun CoroutineScope.goStandby(r: LiveRedial) {
        send(LiveCommands.close())
        wakeUp = CompletableDeferred()
        wakeTapped = false
        loudPolls = 0
        standbySince = now()
        standingBy = true
        holding = true
        state.update { it.copy(level = 0f, calls3 = it.calls3.copy(standby = true)) }
        // Its events end, and the reader waits to wake.
        call.close()
        r.gap?.begin(this)
    }

    /** Asks the voice for a goodbye, waits for it to be said (a little while at most), then [end]s the call. */
    private suspend fun goodbyeThenEnd(end: () -> Unit) {
        speakAside(LIVE_CALL_QUIET_GOODBYE)
        withTimeoutOrNull(GOODBYE_START_MS) { while (!call.speaking()) delay(POLL_MS) }
        withTimeoutOrNull(GOODBYE_MAX_MS) { while (call.speaking()) delay(POLL_MS) }
        end()
    }

    /**
     * The connection dropped: a new session for the same call, given the call so far, takes over ([LiveRedial]), tried
     * a few times. What's said meanwhile is recorded, for the new session to hear. False when none could start, which
     * ends the call as a drop did before.
     */
    private suspend fun CoroutineScope.redialed(r: LiveRedial, wake: LiveWake? = null): Boolean {
        call.close()
        val old = answer
        reconnecting = true
        holding = true
        rejoinWake = wake
        // A drop says so on the panel, and with a sound for someone not looking (FU-2); waking from standby is quiet.
        val notice = if (wake == null) liveReconnectingText() else null
        if (wake == null && calls3.linkSounds) sounds(LiveCallSound.LinkDown)
        state.update { it.copy(phase = VoicePhase.Connecting, level = 0f, error = notice ?: it.error) }
        // What the old session was handed, and was given to ask, went with it.
        delegationId?.let { staleDelegations += it }
        asking?.let { announced -= it.id }
        asking = null
        heard.clear()
        steered = false
        r.gap?.begin(this)
        try {
            for (attempt in 0..r.retries) {
                delay(r.delayMs(attempt))
                val next = r.newCall() ?: return false
                next.setMuted(state.value.muted)
                r.onNewCall(next)
                var opened: LiveAnswer? = null
                // A session answered on a try that failed after all is let go; the dropped one stays the call's own, to be
                // let go at hang-up, until a new one takes over.
                fun abandon() {
                    next.close()
                    opened?.let(r.onReplaced)
                    answer = old
                }
                try {
                    next.connect { offer ->
                        val fresh = r.answer(offer, recapHistory())
                        opened = fresh
                        // The new call takes the microphone once it's answered.
                        r.gap?.pause()
                        answered(fresh)
                    }
                } catch (e: CancellationException) {
                    abandon()
                    throw e
                } catch (_: LiveRedialRefused) {
                    abandon()
                    return false
                } catch (_: Exception) {
                    abandon()
                    continue
                }
                call = next
                rejoining = true
                sessions++
                r.onReplaced(old)
                if (standingBy) {
                    offMs += (now() - standbySince).coerceAtLeast(0)
                    standingBy = false
                    standby.woke()
                }
                state.update { (if (notice != null && it.error == notice) it.copy(error = null) else it).copy(calls3 = it.calls3.copy(standby = false)) }
                return true
            }
            return false
        } finally {
            reconnecting = false
            if (!rejoining) {
                r.gap?.cancel()
                holding = false
                heldWhileAway.clear()
            }
        }
    }

    /** The history a new session for this call opens with: the chat so far, then the call itself, the newest kept. */
    private fun recapHistory(): List<LiveHistoryMessage> = liveHistory(
        withEarlierCalls(
            session.state.value.messages.mapNotNull { message ->
                when (message) {
                    is ChatMessage.User -> ChatTurn(message.timestamp, LiveFragment.Speaker.User, message.text)
                    is ChatMessage.Assistant -> ChatTurn(message.timestamp, LiveFragment.Speaker.Assistant, speakableText(message.text))
                    else -> null
                }
            },
            earlier,
        ) + liveRecapTurns(transcript),
    )

    /** The new session is up: it hears it's back, with what was said meanwhile, which the transcript keeps too. */
    private suspend fun rejoin() {
        val words = redial?.gap?.words()
        if (words != null) {
            val said = LiveFragment(LiveFragment.Speaker.User, words, 0, 0)
            transcript += said
            keep { it.add(said) }
        }
        // What was to be said meanwhile goes now, after the note that says why the call is back.
        holding = false
        val held = heldWhileAway.toList()
        heldWhileAway.clear()
        if (state.value.muted) send(LiveCommands.mute(nextId("mute"), true))
        val wake = rejoinWake
        rejoinWake = null
        speakAside(wake?.let { liveStandbyNote(words, it) } ?: liveRejoinNote(words))
        if (wake == null && calls3.linkSounds) sounds(LiveCallSound.LinkBack)
        held.forEach(::send)
    }

    private fun nextId(prefix: String) = "${prefix}_${++eventSeq}"

    private companion object {
        /** The words where the catalogue can't be read (host tests); the app says them in its language. */
        const val TRANSCRIPT_UNSAVED = "This call's transcript couldn't be saved on this device yet; it's kept and tried again."
        const val SYSTEM_ACTIVATION = "Android couldn't activate the call. Try again."
        const val DROPPED = "The live call dropped."
        /** How long a call that ends waits for a chat still being made for its words. */
        const val START_WAIT_MS = 5_000L
        const val POLL_MS = 100L
        const val UTTERANCE_SETTLE_MS = 1_500L
        const val TURN_START_MS = 15_000L
        const val CONTEXT_WINDOW_MS = 5 * 60_000L
        const val CONTEXT_FRAGMENTS = 80
        const val MAX_FRAGMENTS = 2_000
        const val KEPT_FRAGMENTS = 1_500
        const val CAPTION_CHARS = 140
        /** How long the person's words may trail the voice handing their answer over. */
        const val WORDS_WAIT_MS = 2_000L
        /** The longest an answer is waited on to be finished. */
        const val MAX_ANSWER_MS = 20_000L
        /** How long a handover right after an answer waits for words of its own before it's taken as that answer. */
        const val NEW_WORDS_WAIT_MS = 4_000L
        /** How long a frameless handoff waits for the words it hands over before the voice is told to ask again. */
        const val HANDOFF_WAIT_MS = 8_000L
        const val REPEAT_REQUEST = "I didn't get the full request. Ask the user to repeat it."
        val SPACES = Regex("\\s+")
        const val LOCK_CHECK_MS = 1_000L
        /** How long a follow-up waits for the turn it steers into to start (DelegationBridge: 8 s). */
        const val STEER_WAIT_MS = 8_000L
        const val GOODBYE_START_MS = 4_000L
        const val GOODBYE_MAX_MS = 12_000L
        /** What's kept to say between sessions, at most. */
        const val MAX_HELD = 60
        /** Polls in a row the room has to be loud to wake a call on standby. */
        const val WAKE_POLLS = 3
        const val OTHER_CALL_NOTE = "[The user has a phone call now. Stay silent and don't speak until you're told it's over.]"
        const val OTHER_CALL_OVER = "[The user's phone call is over and they're back. Say so in a few words, and tell them anything Hermes " +
            "had for them meanwhile.]"
        const val STEERED = "Hermes added that to what it's already working on; its answer will take it in."
        const val STEER_UNCONFIRMED = "It isn't confirmed that Hermes got that addition. Tell the user it may not have reached the running task."
        const val STEER_REFUSED = "Hermes couldn't add that to the running task. Ask the user to say it again once the current answer is in."
        /** Words a voice asking for an approval offers as its answers. */
        val APPROVAL_CUES = setOf("yes", "no", "approve", "allow", "deny")
        val NOT_A_WORD = Regex("[^\\p{L}]+")
        const val ALREADY_ANSWERED = "Hermes already has that answer."
        const val WAITING_ELSEWHERE = "Hermes is waiting on an answer in the chat, so it can't take a new request until then."
        const val ASKING_INSTRUCTIONS = "When Hermes needs an answer from the user (an approval or a question), ask it in your own " +
            "words with every option it offers, then hand the user's reply over to Hermes as it is, without answering for them."
    }
}
