package dev.hermeskotlin.wear

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import dev.hermeskotlin.wearlink.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/*
 * The wake phrase on the watch (upstream PR #661, talkwatch4). Off by default. The phone turns it on (Settings › Voice ›
 * Wake phrase on the watch) and sends its phrases; then, with the microphone already allowed, the watch listens for a
 * few seconds ([WatchWakeWindow.WINDOW_MS]) each time Luna comes to the front on it or its screen turns on over Luna,
 * with its own on-device recognizer only ([WatchWakeEngine]). Nothing is recorded or sent before the phrase is heard,
 * and the microphone is let go when the window ends. Heard, the watch asks the phone first ([WakeClaim]), so one
 * utterance starts voice once across the two, then does what its mic button does. Listening with Luna out of view is a
 * second switch on the watch ([WatchWakePrefs.background], WatchWakeService.kt).
 */

/** The watch's wake phrase settings: the phone's (sent with its status) and the watch's own background switch. */
class WatchWakePrefs private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("talkwatch4_wake", Context.MODE_PRIVATE)

    private val _phone = MutableStateFlow(
        WatchWakeSettings(prefs.getBoolean(ON, false), prefs.getString(PHRASES, null)?.split('\n')?.filter { it.isNotBlank() }.orEmpty()),
    )

    /** What the phone last said (off until it says otherwise); kept between launches. */
    val phone: StateFlow<WatchWakeSettings> = _phone.asStateFlow()

    private val _background = MutableStateFlow(prefs.getBoolean(BACKGROUND, false))

    /** Listen out of view too (a microphone service with its own ongoing notification, for a while). Off by default. */
    val background: StateFlow<Boolean> = _background.asStateFlow()

    @Synchronized
    fun fromPhone(settings: WatchWakeSettings) {
        if (_phone.value == settings) return
        _phone.value = settings
        prefs.edit {
            putBoolean(ON, settings.on)
            putString(PHRASES, settings.phrases.joinToString("\n"))
        }
    }

    fun setBackground(on: Boolean) {
        _background.value = on
        prefs.edit { putBoolean(BACKGROUND, on) }
    }

    /** The phrases to listen for now; empty when the phone's switch is off or it set none. */
    fun phrases(): List<String> = _phone.value.takeIf { it.on }?.phrases?.filter { WatchWakeWords.normalize(it).isNotEmpty() }.orEmpty()

    companion object {
        private const val ON = "on"
        private const val PHRASES = "phrases"
        private const val BACKGROUND = "background"

        @Volatile private var instance: WatchWakePrefs? = null

        fun of(context: Context): WatchWakePrefs =
            instance ?: synchronized(this) { instance ?: WatchWakePrefs(context.applicationContext).also { instance = it } }
    }
}

/** How one wake window ended. */
enum class WakeOutcome { Skipped, NotHeard, Refused, Started, Failed }

/**
 * One short wake window: listens with [engine] until [WINDOW_MS] pass or a phrase is heard; heard, asks [claim] (the
 * phone's grant) and, granted, calls [start]. Nothing listens while [ready] says the watch is busy, or without phrases.
 */
class WatchWakeWindow(
    private val engine: WatchWakeEngine,
    private val claim: suspend (background: Boolean) -> Boolean,
    private val now: () -> Long = System::currentTimeMillis,
) {
    suspend fun run(phrases: List<String>, background: Boolean, ready: () -> Boolean, start: () -> Unit, windowMs: Long = WINDOW_MS): WakeOutcome {
        if (phrases.isEmpty() || !ready() || !engine.available()) return WakeOutcome.Skipped
        val deadline = now() + windowMs
        while (true) {
            val left = deadline - now()
            if (left < MIN_LISTEN_MS || !ready()) return WakeOutcome.NotHeard
            val began = now()
            when (engine.listen(phrases, left)) {
                WakeHeard.Heard -> {
                    // The microphone is let go already: what's said with the phrase isn't sent.
                    if (!claim(background)) return WakeOutcome.Refused
                    if (!ready()) return WakeOutcome.Refused
                    start()
                    return WakeOutcome.Started
                }
                WakeHeard.Unavailable -> return WakeOutcome.Skipped
                WakeHeard.Failed -> return WakeOutcome.Failed
                // Ended early (something else was said): listen again for what's left, not in a tight loop.
                WakeHeard.NotHeard -> if (now() - began < MIN_LISTEN_MS) delay(MIN_LISTEN_MS)
            }
        }
    }

    companion object {
        /** How long the window stays open: as the phone's (WakePhraseListener.SCREEN_WINDOW_MS). */
        const val WINDOW_MS = 5_000L
        private const val MIN_LISTEN_MS = 400L
    }
}

/**
 * The watch's half of one start per utterance: a [WakeClaim] to the phone, answered by a [WakeGrant]. No answer in
 * time (an older phone, out of reach) is a no: the watch doesn't start.
 */
class WatchWakeClaims(private val send: suspend (path: String, data: ByteArray) -> String?) {
    private var waiting: Pair<String, CompletableDeferred<Boolean>>? = null

    suspend fun claim(background: Boolean): Boolean {
        val id = UUID.randomUUID().toString()
        val answer = CompletableDeferred<Boolean>()
        waiting = id to answer
        try {
            if (send(WatchWakePaths.CLAIM, WearJson.encode(WakeClaim(id, background))) != null) return false
            return withTimeoutOrNull(ANSWER_MS) { answer.await() } == true
        } finally {
            if (waiting?.first == id) waiting = null
        }
    }

    /** The phone's answer; one for another claim changes nothing. */
    fun answer(grant: WakeGrant) {
        waiting?.takeIf { it.first == grant.id }?.second?.complete(grant.granted)
    }

    private companion object {
        const val ANSWER_MS = 2_500L
    }
}

/** The microphone may be used already: the wake phrase never asks for it. */
internal fun wakeMicAllowed(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

/**
 * The window in the app: each time Luna comes to the front on the watch, or its screen turns on over Luna (both resume
 * the screen), once nothing else uses the microphone. [talk] is what the mic button does; [busy] tells the watch is
 * recording, in a call, answering or reading a reply. Leaving the screen ends the window.
 */
class WatchWakeForeground(
    private val context: Context,
    private val link: WatchLink,
    private val busy: () -> Boolean,
    private val talk: () -> Unit,
    private val engine: WatchWakeEngine = AndroidWatchWakeEngine(context),
) : DefaultLifecycleObserver {
    private var window: Job? = null

    override fun onResume(owner: LifecycleOwner) {
        val prefs = WatchWakePrefs.of(context)
        val phrases = prefs.phrases()
        if (phrases.isEmpty() || !wakeMicAllowed(context)) return
        window?.cancel()
        window = (owner as? androidx.activity.ComponentActivity)?.lifecycleScope?.launch {
            // Raise to talk or an assistant call-up goes first; the window opens only over an idle screen.
            delay(SETTLE_MS)
            link.micInUse = true
            try {
                WatchWakeWindow(engine, link::claimWake).run(phrases, background = false, ready = { !busy() }, start = talk)
            } finally {
                link.micInUse = false
            }
        }
    }

    override fun onPause(owner: LifecycleOwner) = cancel()

    /** Ends the window now (the mic button, a call): the microphone is let go. */
    fun cancel() {
        window?.cancel()
        window = null
    }

    private companion object {
        const val SETTLE_MS = 350L
    }
}


/** Watch Settings › Listen out of view: shown once the phone turned the wake phrase on (talkwatch4). */
@androidx.compose.runtime.Composable
internal fun WatchWakeBackgroundRow() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = androidx.compose.runtime.remember(context) { WatchWakePrefs.of(context) }
    val phone by prefs.phone.collectAsState()
    val background by prefs.background.collectAsState()
    if (!phone.on) return
    val available = androidx.compose.runtime.remember(context) { AndroidWatchWakeEngine(context).available() }
    WatchWakeBackgroundSwitch(background && available, available) { on ->
        if (!available) return@WatchWakeBackgroundSwitch
        prefs.setBackground(on)
        if (on) WatchWakeService.inView(context) else WatchWakeService.stop(context)
    }
}

/** The row itself, drawn from plain values (the snapshot test draws it too). */
@androidx.compose.runtime.Composable
internal fun WatchWakeBackgroundSwitch(on: Boolean, available: Boolean, onChange: (Boolean) -> Unit) {
    VoiceSwitch(
        androidx.compose.ui.res.stringResource(R.string.port4_talkwatch4_wake_background),
        androidx.compose.ui.res.stringResource(if (available) R.string.port4_talkwatch4_wake_background_detail else R.string.port4_talkwatch4_wake_unavailable),
        on,
        onChange,
        // Without on-device recognition nothing can listen out of view: shown, but not to be turned on.
        enabled = available,
    )
}
