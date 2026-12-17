package dev.hermeskotlin.ui.entry3

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.entry3.Entry3TaskerEvent
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.automation.AutomationThemed
import dev.hermeskotlin.ui.chat.AttachmentPicker
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock

/**
 * The home-screen widget's Camera and Photos (R3-2-7): a new chat opens, and once it's on screen its camera or photo
 * picker opens, as the composer's own buttons do. Only a chat screen shown after the tap takes the request, so the chat
 * that was open before never opens the camera; a request no screen took within a few seconds is dropped.
 */
object Entry3WidgetAttach {
    enum class Kind { Camera, Photos }

    data class Request(val kind: Kind, val atMs: Long)

    val pending = MutableStateFlow<Request?>(null)

    fun ask(kind: Kind) {
        pending.value = Request(kind, now())
    }

    internal fun now(): Long = Clock.System.now().toEpochMilliseconds()

    /** Whether a screen composed at [composedAtMs] takes [request] at [nowMs]. */
    fun takes(request: Request, composedAtMs: Long, nowMs: Long): Boolean =
        composedAtMs >= request.atMs - SLACK_MS && nowMs - request.atMs <= WAIT_MS

    private const val SLACK_MS = 50L
    private const val WAIT_MS = 8_000L
}

/** In the chat screen, beside its attachment picker: takes a widget's Camera or Photos for a new chat shown after the tap. */
@Composable
fun Entry3WidgetAttachEffect(picker: AttachmentPicker, newChat: Boolean, nonce: Any?) {
    if (!newChat) return
    val composedAt = remember(nonce) { Entry3WidgetAttach.now() }
    val current by rememberUpdatedState(picker)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(nonce, lifecycle) {
        // Resumed first: the camera app started before the activity is in front gets lost on some phones.
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            Entry3WidgetAttach.pending.filterNotNull().collect { request ->
                if (!Entry3WidgetAttach.takes(request, composedAt, Entry3WidgetAttach.now())) {
                    if (Entry3WidgetAttach.now() - request.atMs > 8_000L) Entry3WidgetAttach.pending.compareAndSet(request, null)
                    return@collect
                }
                if (!Entry3WidgetAttach.pending.compareAndSet(request, null)) return@collect
                delay(OPEN_DELAY_MS)
                when (request.kind) {
                    Entry3WidgetAttach.Kind.Camera -> current.takePhoto()
                    Entry3WidgetAttach.Kind.Photos -> current.pickPhotos()
                }
            }
        }
    }
}

private const val OPEN_DELAY_MS = 350L

/** A Tasker event's settings, as the host stores them: which event, and a chat (id or title) to listen to, blank for any. */
data class Entry3TaskerEventForm(val event: Entry3TaskerEvent = Entry3TaskerEvent.ReplyFinished, val chat: String = "")

/** Round 3's own windows (picture-in-picture, the floating chat) in the app's theme. */
@Composable
fun Entry3Themed(content: @Composable () -> Unit) = AutomationThemed(content)

/** The Tasker event's settings screen (Tasker's ACTION_EDIT_EVENT), in the app's theme. */
@Composable
fun Entry3TaskerEventScreen(on: Boolean, initial: Entry3TaskerEventForm, onSave: (Entry3TaskerEventForm) -> Unit, onCancel: () -> Unit) {
    AutomationThemed { Entry3TaskerEventContent(on, initial, onSave, onCancel) }
}

@Composable
internal fun Entry3TaskerEventContent(on: Boolean, initial: Entry3TaskerEventForm, onSave: (Entry3TaskerEventForm) -> Unit, onCancel: () -> Unit) {
    var event by remember { mutableStateOf(initial.event) }
    val chat = rememberTextFieldState(initial.chat)
    Column(
        Modifier.fillMaxSize().background(Theme[colors][background]).systemBarsPadding().imePadding()
            .verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(stringResource(Res.string.ea3_tasker_title), style = Theme[typography][title], color = Theme[colors][text])
        if (!on) {
            Text(stringResource(Res.string.ea3_tasker_off), style = Theme[typography][body], color = Theme[colors][textSecondary])
            Button(stringResource(Res.string.common_cancel), onClick = onCancel, variant = ButtonVariant.Ghost)
            return@Column
        }
        Text(stringResource(Res.string.ea3_tasker_pick), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
        Entry3TaskerEvent.entries.forEach { choice ->
            Button(
                choice.label,
                onClick = { event = choice },
                variant = if (choice == event) ButtonVariant.Primary else ButtonVariant.Secondary,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        TextField(chat, Modifier.fillMaxWidth(), label = stringResource(Res.string.ea3_tasker_chat), placeholder = stringResource(Res.string.ea3_tasker_chat_any))
        Text(stringResource(Res.string.ea3_tasker_vars), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(stringResource(Res.string.common_cancel), onClick = onCancel, variant = ButtonVariant.Ghost)
            Button(stringResource(Res.string.ea3_tasker_save), onClick = { onSave(Entry3TaskerEventForm(event, chat.text.toString().trim())) })
        }
    }
}
