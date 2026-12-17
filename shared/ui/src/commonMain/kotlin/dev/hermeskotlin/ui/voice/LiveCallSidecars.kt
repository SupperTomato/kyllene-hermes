package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.settings.LiveCalls3Settings
import dev.hermeskotlin.core.voice.GapFocusMode
import dev.hermeskotlin.core.voice.GapMusicFocus
import dev.hermeskotlin.core.voice.GapMusicPolicy
import dev.hermeskotlin.core.voice.GapSignals
import dev.hermeskotlin.core.voice.LiveAudioRouteKind
import dev.hermeskotlin.core.voice.LiveAudioRoutes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile

/*
 * What runs beside a live call on the platform: music in the gaps (R3-13-1), the screen off at the ear (R3-13-9), and
 * the other phone calls that pause it (R3-13-5). The app sets the platform's parts here as it starts (Android:
 * LiveCalls3Android); without them, nothing happens.
 */

/** The screen goes off while the phone is at the ear ([acquire]) until [release]. */
interface LiveProximityLock {
    fun acquire()

    fun release()
}

/** The platform's parts for live calls; all null (none) until the app sets them. */
object LiveCalls3Platform {
    @Volatile var gapFocus: GapMusicFocus? = null
    @Volatile var proximity: LiveProximityLock? = null

    private val _otherCall = MutableStateFlow(false)

    /** A phone call (cellular or another app's) rings or is on. */
    val otherCall: StateFlow<Boolean> = _otherCall.asStateFlow()

    fun setOtherCall(on: Boolean) {
        _otherCall.value = on
    }
}

/** A tap on a live call's standby chip: the live call, wherever it runs, comes back (VoiceController.wakeLive). */
object LiveCallWakes {
    private val listeners = MutableStateFlow(emptyList<() -> Unit>())

    /** Calls [wake] on each tap until the returned action runs. */
    fun listen(wake: () -> Unit): () -> Unit {
        listeners.value = listeners.value + wake
        return { listeners.value = listeners.value.filterNot { it === wake } }
    }

    fun tap() {
        listeners.value.forEach { it() }
    }
}

/** The kind of the route [routes] says is in use, if any. */
internal fun selectedRouteKind(routes: LiveAudioRoutes?): LiveAudioRouteKind? =
    routes?.routes?.firstOrNull { it.id == routes.selectedId }?.kind

/**
 * Runs the call's platform sidecars in [scope] until cancelled: the gap music policy and the proximity lock, from the
 * call's state [chat] and [settings].
 */
internal fun CoroutineScope.liveCallSidecars(chat: StateFlow<VoiceChatState>, settings: LiveCalls3Settings?, now: () -> Long): Job = launch {
    val gap = LiveCalls3Platform.gapFocus.takeIf { settings?.gapMusic == true }
    val proximity = LiveCalls3Platform.proximity.takeIf { settings?.proximity == true }
    if (gap != null) launch { runGapMusic(gap, chat, now) }
    if (proximity != null) launch { runProximity(proximity, chat) }
}

private suspend fun runGapMusic(focus: GapMusicFocus, chat: StateFlow<VoiceChatState>, now: () -> Long) {
    val policy = GapMusicPolicy()
    var applied: GapFocusMode? = null
    try {
        while (kotlinx.coroutines.currentCoroutineContext().isActive) {
            val state = chat.value
            val route = selectedRouteKind(state.audioOutput?.state?.value)
            val mode = policy.update(
                GapSignals(
                    userSpeaking = state.phase == VoicePhase.Listening && state.level >= USER_SPEAKING_LEVEL,
                    remoteSpeaking = state.phase == VoicePhase.Speaking,
                    delegationPending = state.phase == VoicePhase.Thinking || state.working != null || state.calls3.tasks.any { it.running },
                    headset = route == LiveAudioRouteKind.Bluetooth || route == LiveAudioRouteKind.Headset,
                    suspended = state.calls3.otherCall,
                ),
                now(),
            )
            if (mode != applied) {
                focus.set(mode)
                applied = mode
            }
            delay(GAP_POLL_MS)
        }
    } finally {
        focus.set(GapFocusMode.Release)
    }
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
private suspend fun runProximity(lock: LiveProximityLock, chat: StateFlow<VoiceChatState>) {
    var held = false
    try {
        chat.map { it.audioOutput }.distinctUntilChanged()
            .flatMapLatest { output -> output?.state?.map { selectedRouteKind(it) == LiveAudioRouteKind.Earpiece } ?: flowOf(false) }
            .distinctUntilChanged()
            .collect { earpiece ->
                if (earpiece && !held) lock.acquire() else if (!earpiece && held) lock.release()
                held = earpiece
            }
    } finally {
        if (held) lock.release()
    }
}

private const val GAP_POLL_MS = 150L
private const val USER_SPEAKING_LEVEL = 0.05f
