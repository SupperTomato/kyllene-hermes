package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.chat.ChatSession
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.VoiceInputMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.time.Clock

/** What the platform tells and does for the earphones' Talk out of view ([TalkHeadsetBackground]); tests give a fake. */
interface TalkHeadsetPlatform {
    /** The microphone may be used (its permission is granted). */
    fun microphoneAllowed(): Boolean

    /** Something else has the audio now: music or a podcast playing, a phone or internet call. */
    fun otherAudioActive(): Boolean

    /** A notification can be shown, so being ready for the button is never invisible. */
    fun canNotify(): Boolean

    /** Shows (or updates) the notice that the earphones' button starts Talk in [chatTitle], until [untilEpochMs]. */
    fun showReady(chatTitle: String?, untilEpochMs: Long)

    fun hideReady()

    /**
     * Starts the microphone's foreground service for a press out of view. [onAdmitted] once the platform has let it into
     * the foreground; [onRefused] when it refused or took too long. Nothing records before [onAdmitted].
     */
    fun admit(onAdmitted: () -> Unit, onRefused: () -> Unit)

    /** Lets go of a service [admit] started that no Talk took up. */
    fun releaseAdmission()
}

/**
 * The earphones' button starts Talk out of view (Settings › Voice › Earphone button starts Talk out of view, off by
 * default; upstream PR #646). With Luna out of view (another app in front, or the screen locked) and a chat open in it,
 * a play/pause or hook press on Bluetooth or wired earphones:
 * - with no voice on, starts Talk in that chat, recording at once, as the voice button does;
 * - while Talk records, sends what was recorded, heard or not; at Ready, records the next request; while Talk is
 *   otherwise busy (writing the request down, waiting for or reading the reply) it's taken and does nothing, so music
 *   doesn't start over it.
 *
 * It's ready ([ready]) only while the setting is on, Luna is out of view, a chat that already exists is open on the
 * signed-in account, the microphone is allowed, notifications can show, and no other voice (a voice chat, a call,
 * dictation, Read aloud) is on; and for [READY_WINDOW_MS] after Luna went out of view or the last request ended, after
 * which the button goes back to the music app. While ready a notification says so, with Turn off ([turnOff]), which
 * holds it off until Luna is next opened. Nothing listens while ready: only a media session waits for the button,
 * claiming no playback and holding no audio focus. Android gives the button to the app that played last, so with music
 * playing, the press is the music app's.
 *
 * A press doesn't create a chat or bring Luna up. The microphone opens only after Android has let Luna's call service
 * into the foreground for that press ([TalkHeadsetPlatform.admit]); refused, nothing starts. The Talk then runs with
 * the call's own notification (End stops it), waits at Ready up to [READY_IDLE_MS] for the next press, then ends. Luna
 * coming into view ends a Talk waiting at Ready, so the chat's own voice takes the button. Earphones disconnecting end
 * it as they end any Talk (TalkEarphones.kt).
 */
class TalkHeadsetBackground(
    private val host: ChatHost,
    private val settings: StateFlow<AppSettings?>,
    private val visible: StateFlow<Boolean>,
    /** Its own voice, no screen's: the Talk it starts runs here. */
    val voice: VoiceController,
    private val platform: TalkHeadsetPlatform,
    private val scope: CoroutineScope,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    /** Another voice is on in the app (a chat or call, on any screen). */
    private val otherVoiceOn: () -> Boolean = { VoiceChats.on },
    /** How often readiness is looked at again while out of view (the window running out, the microphone allowed). */
    private val tickMs: Long = TICK_MS,
) {
    private val _ready = MutableStateFlow(false)

    /** The button starts Talk now if pressed. */
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    /** The button is this one's now: ready, or its Talk is on. The media session is active meanwhile. */
    val holdsButton: Flow<Boolean> = combine(_ready, voice.chat.map { it.phase != VoicePhase.Off }) { a, b -> a || b }.distinctUntilChanged()

    /** When Luna last went out of view, or the last Talk out of view ended: the window runs from there. */
    private var windowFrom: Long? = null
    /** Turned off from its notification until Luna is next in view. */
    private var heldOff = false
    /** A press is waiting for the service to be let into the foreground. */
    private var admitting = false
    private var shownFor: String? = null
    private var jobs: List<Job> = emptyList()
    private var readyTimer: Job? = null
    private val tick = MutableStateFlow(0L)

    fun start() {
        if (jobs.isNotEmpty()) return
        jobs = listOf(
            scope.launch {
                visible.collect { inView ->
                    if (inView) {
                        windowFrom = null
                        heldOff = false
                        // The chat's own voice takes the button back: a Talk waiting at Ready ends here.
                        if (voice.chat.value.waitingToTalk) voice.stopChat()
                    } else {
                        windowFrom = now()
                    }
                    reconcile()
                }
            },
            scope.launch {
                combine(settings, host.session, voice.chat, tick) { _, _, _, _ -> Unit }.collect { reconcile() }
            },
            scope.launch {
                voice.chat.map { (it.phase != VoicePhase.Off) to (it.waitingToTalk && it.phase != VoicePhase.Off) }
                    .distinctUntilChanged()
                    .collect { (on, waiting) -> ownVoiceChanged(on, waiting) }
            },
            scope.launch {
                while (true) {
                    delay(tickMs)
                    if (!visible.value) tick.value++
                }
            },
        )
    }

    fun stop() {
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        _ready.value = false
        hide()
    }

    /** The notification's Turn off: not ready again until Luna is next opened. A Talk on goes on to its End. */
    fun turnOff() {
        heldOff = true
        reconcile()
    }

    /**
     * One press of [key] from the media session, out of view: [down] or up, [repeat] while held, put down at [downTime]
     * on [device]. True when it's taken here; false to let it go where it would have gone.
     */
    fun press(key: VoiceKey, down: Boolean, repeat: Int, downTime: Long, device: Int): Boolean {
        if (voice.chat.value.phase != VoicePhase.Off) {
            return VoiceButton.pressFor(voice, {}, key, down, repeat, downTime, device, canStart = false)
        }
        if (!_ready.value || key != VoiceKey.PlayPause) return false
        if (!down || repeat > 0) return VoiceButton.alreadyActed(downTime, device)
        if (VoiceButton.alreadyActed(downTime, device)) return true
        // Music or a call has the audio: the press is theirs.
        if (platform.otherAudioActive() || admitting) return admitting
        VoiceButton.markActed(device to downTime)
        begin()
        return true
    }

    /** Starts Talk in the open chat once the microphone's service is in the foreground. */
    private fun begin() {
        val chat = eligibleChat() ?: return
        admitting = true
        platform.admit(
            onAdmitted = {
                scope.launch {
                    admitting = false
                    val prefs = settings.value
                    // Still the same chat, still ready: anything changed while the service started, and it isn't used.
                    if (prefs == null || eligibleChat() !== chat || !_ready.value || platform.otherAudioActive()) {
                        platform.releaseAdmission()
                        reconcile()
                        return@launch
                    }
                    voice.options = voiceOptionsOf(prefs).copy(
                        inputMode = VoiceInputMode.Talk,
                        // Never a live call out of view, nor a check that holds the first words up.
                        liveCalls = false,
                        preflight = false,
                        backgroundButton = true,
                    )
                    voice.startChat(chat, chat.gateway, chat.profile, prefs.voicePause.millis)
                    reconcile()
                }
            },
            onRefused = {
                scope.launch {
                    admitting = false
                    reconcile()
                }
            },
        )
    }

    private fun ownVoiceChanged(on: Boolean, waiting: Boolean) {
        readyTimer?.cancel()
        readyTimer = null
        if (!on) {
            // The window starts again from the end of the last request.
            if (!visible.value) windowFrom = now()
            reconcile()
            return
        }
        if (waiting) {
            readyTimer = scope.launch {
                delay(READY_IDLE_MS)
                if (voice.chat.value.waitingToTalk) voice.stopChat()
            }
        }
        reconcile()
    }

    private fun reconcile() {
        val prefs = settings.value
        val from = windowFrom
        val ownOn = voice.chat.value.phase != VoicePhase.Off
        val chat = eligibleChat()
        val ready = prefs?.talkHeadsetOutOfView == true && !visible.value && !heldOff && from != null &&
            now() - from < READY_WINDOW_MS && chat != null && !ownOn && !otherVoiceOn() &&
            voice.reading.value.key == null && platform.microphoneAllowed() && platform.canNotify()
        _ready.value = ready
        if (ready) show(chat, from) else hide()
    }

    /** The chat open in Luna, already stored, on the account and profile it was opened for. */
    private fun eligibleChat(): ChatSession? {
        val chat = host.session.value ?: return null
        if (chat.ownerVersion != host.ownerVersion.value) return null
        if (chat.state.value.storedSessionId.isNullOrBlank()) return null
        return chat
    }

    private fun show(chat: ChatSession?, from: Long) {
        val until = from + READY_WINDOW_MS
        val key = "${chat?.state?.value?.storedSessionId}@$until"
        if (shownFor == key) return
        shownFor = key
        platform.showReady(chat?.state?.value?.title, until)
    }

    private fun hide() {
        if (shownFor == null) return
        shownFor = null
        platform.hideReady()
    }

    companion object {
        /** How long after Luna goes out of view, or the last request ends, the button stays ready: 30 minutes. */
        const val READY_WINDOW_MS = 30 * 60_000L

        /** How long a Talk started out of view waits at Ready for the next press before it ends: 5 minutes. */
        const val READY_IDLE_MS = 5 * 60_000L

        private const val TICK_MS = 30_000L
    }
}
