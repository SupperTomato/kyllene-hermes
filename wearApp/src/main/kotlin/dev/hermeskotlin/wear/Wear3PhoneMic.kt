package dev.hermeskotlin.wear

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import dev.hermeskotlin.wearlink.Wear3PttPaths
import dev.hermeskotlin.wearlink.Wear3PttPhase
import dev.hermeskotlin.wearlink.Wear3PttPress
import dev.hermeskotlin.wearlink.Wear3PttState
import dev.hermeskotlin.wearlink.WearJson
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

/** What the remote's button sends: the phone's Talk pressed or let go. */
internal enum class Wear3PttCommand { Start, Stop }

/**
 * The Phone mic button's gesture (R3-12-2): hold to talk, letting go sends; a short tap latches it on, and the next
 * tap sends. Times in milliseconds. Not thread-safe: the screen's pointer handler alone uses it.
 */
internal class Wear3PttGesture(private val holdMs: Long = HOLD_MS) {
    private var downAt: Long? = null
    private var latched = false

    /** Whether the phone is asked to listen now (held or latched). */
    val on: Boolean get() = downAt != null || latched

    fun down(now: Long): Wear3PttCommand? {
        if (latched) {
            // The tap that ends a latched recording: its own up does nothing.
            latched = false
            downAt = null
            return Wear3PttCommand.Stop
        }
        downAt = now
        return Wear3PttCommand.Start
    }

    fun up(now: Long): Wear3PttCommand? {
        val since = downAt ?: return null
        downAt = null
        return if (now - since >= holdMs) Wear3PttCommand.Stop else run { latched = true; null }
    }

    /** The phone said nothing is recording (a failure, or it sent on its own): back to idle. */
    fun reset() {
        downAt = null
        latched = false
    }

    companion object {
        /** Held this long, letting go sends; shorter is a tap. */
        const val HOLD_MS = 400L
    }
}

/** The line under the button for what the phone did ([phase]); null for nothing to say. */
internal fun wear3PttLine(phase: Wear3PttPhase?, noAnswer: Boolean): Int? = when {
    noAnswer -> R.string.wear3_ptt_no_answer
    phase == Wear3PttPhase.Recording -> R.string.wear3_ptt_recording
    phase == Wear3PttPhase.Starting -> R.string.wear3_ptt_starting
    phase == Wear3PttPhase.Sending -> R.string.wear3_ptt_sending
    phase == Wear3PttPhase.NoVoiceChat -> R.string.wear3_ptt_no_voice_chat
    phase == Wear3PttPhase.Busy -> R.string.wear3_ptt_busy
    else -> null
}

/** Whether the talk screen shows the Phone mic button (watch Settings › Phone mic remote). */
@Composable
internal fun wear3PhoneMicOn(): Boolean {
    val context = LocalContext.current
    val prefs = remember(context) { Wear3WatchPrefs.of(context) }
    val on by prefs.phoneMic.collectAsState()
    return on
}

/**
 * The Phone mic button: the watch is a push-to-talk remote for the phone's microphone. Pressed, the phone's voice chat
 * listens (through the phone's or the earbuds' microphone); let go, it sends what it heard. Nothing is recorded here.
 */
@Composable
internal fun Wear3PhoneMic(link: WatchLink) {
    val scope = rememberCoroutineScope()
    val gesture = remember { Wear3PttGesture() }
    var on by remember { mutableStateOf(false) }
    var phase by remember { mutableStateOf<Wear3PttPhase?>(null) }
    var pending by remember { mutableStateOf<String?>(null) }
    var noAnswer by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val haptics = Wear3Haptics.of(LocalContext.current)

    LaunchedEffect(link) {
        link.wear3Messages.collect { (path, data) ->
            if (path != Wear3PttPaths.STATE) return@collect
            val state = WearJson.decode<Wear3PttState>(data) ?: return@collect
            if (state.id != pending) return@collect
            noAnswer = false
            phase = state.phase
            haptics.forPtt(state.phase)
            if (state.phase != Wear3PttPhase.Recording && state.phase != Wear3PttPhase.Starting) {
                gesture.reset()
                on = false
            }
        }
    }

    fun send(command: Wear3PttCommand) {
        val id = UUID.randomUUID().toString()
        pending = id
        noAnswer = false
        problem = null
        val path = if (command == Wear3PttCommand.Start) Wear3PttPaths.START else Wear3PttPaths.STOP
        scope.launch {
            problem = link.sendWear3(path, WearJson.encode(Wear3PttPress(id)))
            if (problem != null) {
                gesture.reset()
                on = false
                return@launch
            }
            // An older Kyllene on the phone doesn't know the remote, and never answers.
            delay(ANSWER_WITHIN_MS)
            if (pending == id && phase == null) noAnswer = true
        }
    }

    val label = stringResource(if (on) R.string.wear3_ptt_release else R.string.wear3_ptt_hold)
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(44.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(if (on) colors.primary else colors.surfaceContainer)
                .semantics {
                    role = Role.Button
                    contentDescription = label
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onPress = {
                            gesture.down(System.currentTimeMillis())?.let { phase = null; send(it) }
                            on = gesture.on
                            tryAwaitRelease()
                            gesture.up(System.currentTimeMillis())?.let { send(it) }
                            on = gesture.on
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(label, style = geist(14, FontWeight.Medium, color = if (on) colors.onPrimary else Text1), textAlign = TextAlign.Center)
        }
        val line = problem ?: wear3PttLine(phase, noAnswer)?.let { stringResource(it) }
        if (line != null) {
            Text(line, modifier = Modifier.padding(top = 4.dp), style = geist(12, color = Muted), textAlign = TextAlign.Center)
        }
    }
}

private const val ANSWER_WITHIN_MS = 4_000L
