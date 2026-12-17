package dev.hermeskotlin.ui.approvals3

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowRight
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Timer
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.approvals3.Approvals3DangerZh
import dev.hermeskotlin.core.approvals3.Approvals3Deadline
import dev.hermeskotlin.core.approvals3.Approvals3DeadlineClock
import dev.hermeskotlin.core.approvals3.Approvals3TimeoutsSource
import dev.hermeskotlin.core.approvals3.Approvals3ConfirmPolicy
import dev.hermeskotlin.core.approvals3.Approvals3VoiceTriage
import dev.hermeskotlin.core.settings.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import dev.hermeskotlin.core.chat.ApprovalChoice
import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.chat.InputRequest
import dev.hermeskotlin.core.settings.Approvals3Confirm
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform
import kotlin.math.roundToInt

/** An app object from Koin, or null where there's no graph (previews, Settings' compose tests). */
internal inline fun <reified T : Any> approvals3Koin(): T? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<T>() }.getOrNull()

/**
 * Asks for the fingerprint, face or screen lock before an Allow ([Approvals3Confirm]). Android has one; where there's
 * none (the desktop) the setting doesn't show and every Allow goes as before.
 */
interface Approvals3Confirmer {
    /** True once the user proved it's them; false when they cancelled or the check couldn't be made. */
    suspend fun confirm(title: String, detail: String): Boolean
}

/** The chats (live session ids) already confirmed once, for [Approvals3Confirm.FirstInChat]; for the life of the app. */
internal object Approvals3Confirmed {
    val chats: MutableSet<String> = mutableSetOf()
}

/**
 * The live "answers itself in 4:32" line on a waiting approval or question, counting down to the gateway's timeout; it
 * says so once the time has run out. Nothing when the setting is off or the request has no deadline.
 */
@Composable
internal fun Approvals3Countdown(request: InputRequest) {
    if (!LocalAppSettings.current.approvals3.countdown) return
    val clock = remember { approvals3Koin<Approvals3DeadlineClock>() } ?: return
    val source = remember { approvals3Koin<Approvals3TimeoutsSource>() }
    LaunchedEffect(Unit) { source?.ensure() }
    val timeouts by clock.timeouts.collectAsState()
    val deadline = remember(request.id, timeouts) { clock.deadline(request) } ?: return
    var now by remember { mutableLongStateOf(clock.nowMillis()) }
    LaunchedEffect(deadline) {
        while (true) {
            now = clock.nowMillis()
            if (now >= deadline) break
            delay(1_000 - now % 1_000)
        }
    }
    val left = Approvals3Deadline.remainingText(deadline, now)
    val approval = request is InputRequest.Approval
    val words = when {
        left == null -> stringResource(Res.string.approvals3_countdown_expired)
        approval -> stringResource(Res.string.approvals3_countdown_deny, left)
        else -> stringResource(Res.string.approvals3_countdown_skip, left)
    }
    val urgent = left == null || deadline - now < URGENT_MS
    val tint = Theme[colors][if (urgent) warning else textTertiary]
    Row(
        Modifier
            .clip(CircleShape)
            .background(Theme[colors][if (urgent) warningSoft else surface3])
            .padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UnstyledIcon(Lucide.Timer, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
        Text(words, style = Theme[typography][caption], color = tint)
    }
}

private const val URGENT_MS = 60_000L

/** Whether the app shows its words in Chinese: the string table of that language says so. */
@Composable
internal fun approvals3Chinese(): Boolean = stringResource(Res.string.approvals3_reason_language) == "zh"

/** The gateway's reason for an approval, in Chinese with the app in Chinese (Settings › Approvals and calls). */
@Composable
internal fun approvals3Reason(reason: String): String {
    val chinese = approvals3Chinese()
    return if (chinese && LocalAppSettings.current.approvals3.translateReasons) Approvals3DangerZh.translate(reason) else reason
}

/**
 * What an approval card's choice goes through: an Allow asks for the fingerprint, face or screen lock first when
 * Settings › Approvals and calls › Confirm Allow says so, and goes only once that's passed. Deny never asks.
 */
@Composable
internal fun rememberApprovals3Allow(): (ApprovalChoice, () -> Unit) -> Unit {
    val mode = LocalAppSettings.current.approvals3Phone.confirmAllow
    val scope = rememberCoroutineScope()
    val title = stringResource(Res.string.approvals3_confirm_title)
    val detail = stringResource(Res.string.approvals3_confirm_detail)
    return remember(mode, title, detail) {
        { choice, proceed ->
            val chat = approvals3Koin<ChatHost>()?.session?.value?.state?.value?.runtimeSessionId
            if (!Approvals3ConfirmPolicy.needs(mode, choice, chat, Approvals3Confirmed.chats)) {
                proceed()
            } else {
                val confirmer = approvals3Koin<Approvals3Confirmer>()
                if (confirmer == null) {
                    proceed()
                } else {
                    scope.launch {
                        if (confirmer.confirm(title, detail)) {
                            chat?.let { Approvals3Confirmed.chats += it }
                            proceed()
                        }
                    }
                }
            }
        }
    }
}

/**
 * A destructive action (signing out, removing a gateway) behind the fingerprint or screen lock while Confirm Allow is
 * on; fail-closed: with no prompt to show, nothing happens. Off, it goes as before.
 */
@Composable
internal fun rememberApprovals3Danger(): (() -> Unit) -> Unit {
    val mode = LocalAppSettings.current.approvals3Phone.confirmAllow
    val scope = rememberCoroutineScope()
    val title = stringResource(Res.string.approvals3_confirm_title)
    val detail = stringResource(Res.string.approvals3_danger_detail)
    return remember(mode, title, detail) {
        { action ->
            val confirmer = approvals3Koin<Approvals3Confirmer>()
            if (mode == Approvals3Confirm.Off || confirmer == null) {
                action()
            } else {
                scope.launch { if (confirmer.confirm(title, detail)) action() }
            }
        }
    }
}

/** Asks for the fingerprint or screen lock for a change that loosens safety, when the check is on; then [proceed]. */
internal suspend fun approvals3ConfirmLoosening(mode: Approvals3Confirm, proceed: suspend () -> Unit) {
    val confirmer = approvals3Koin<Approvals3Confirmer>()
    if (!Approvals3ConfirmPolicy.needsForApprovalsOff(mode) || confirmer == null) return proceed()
    if (confirmer.confirm(getString(Res.string.approvals3_confirm_off_title), getString(Res.string.approvals3_confirm_detail))) proceed()
}

/**
 * "Allow once" as a slider (Settings › Approvals and calls › Slide to approve): drag the handle to the end to allow;
 * let go early and it springs back. A screen reader gets a plain Approve action.
 */
@Composable
internal fun Approvals3SlideToApprove(enabled: Boolean, onApprove: () -> Unit, modifier: Modifier = Modifier) {
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val shape = RoundedCornerShape(24.dp)
    val said = stringResource(Res.string.approvals3_slide_spoken)
    val approve = stringResource(Res.string.approvals3_slide_action)
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(48.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(shape)
            .background(Theme[colors][surface3])
            .border(1.dp, Theme[colors][warningSoft], shape)
            .semantics(mergeDescendants = true) {
                contentDescription = said
                if (enabled) onClick(approve) { onApprove(); true }
            },
    ) {
        val handle = 56.dp
        val travel = maxWidth - handle - 8.dp
        val travelPx = with(LocalDensity.current) { travel.toPx() }
        var fired by remember { mutableStateOf(false) }
        Box(
            Modifier.fillMaxHeight().width(handle + 4.dp + travel * progress.value.coerceIn(0f, 1f))
                .clip(shape).background(Theme[colors][warningSoft]),
        )
        Text(
            stringResource(Res.string.approvals3_slide_label),
            style = Theme[typography][label].copy(fontWeight = FontWeight.SemiBold),
            color = Theme[colors][text],
            modifier = Modifier.align(Alignment.Center).padding(start = 40.dp)
                .graphicsLayer { alpha = (1f - progress.value * 2.2f).coerceIn(0f, 1f) },
        )
        Box(
            Modifier
                .offset { IntOffset((4.dp.toPx() + travelPx * progress.value).roundToInt(), 4.dp.roundToPx()) }
                .size(handle, 40.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Theme[colors][inverse])
                .pointerInput(travelPx, enabled) {
                    if (!enabled) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragEnd = { if (!fired) scope.launch { progress.animateTo(0f, tween(SPRING_BACK_MS)) } },
                        onDragCancel = { if (!fired) scope.launch { progress.animateTo(0f, tween(SPRING_BACK_MS)) } },
                    ) { change, amount ->
                        change.consume()
                        if (fired) return@detectHorizontalDragGestures
                        val next = (progress.value + amount / travelPx).coerceIn(0f, 1f)
                        scope.launch { progress.snapTo(next) }
                        if (next >= SLIDE_DONE) {
                            fired = true
                            onApprove()
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            UnstyledIcon(Lucide.ArrowRight, contentDescription = null, tint = Theme[colors][onInverse], modifier = Modifier.size(20.dp))
        }
    }
}

private const val SLIDE_DONE = 0.96f
private const val SPRING_BACK_MS = 320

/** "Edit" on an approval card: denies the command and puts it in the composer, to say what to do instead. */
@Composable
internal fun Approvals3EditButton(enabled: Boolean, onClick: () -> Unit) {
    Button(
        stringResource(Res.string.approvals3_edit),
        onClick = onClick,
        variant = ButtonVariant.Ghost,
        size = ButtonSize.Small,
        enabled = enabled,
        accessibleLabel = stringResource(Res.string.approvals3_edit_spoken),
    )
}

/**
 * Before words said in the voice chat go to Hermes: an answer about the approvals and questions waiting, while
 * Settings › Approvals and calls › Answer by voice is on (core/approvals3/Approvals3VoiceTriage.kt); null otherwise.
 */
internal suspend fun approvals3VoiceReply(text: String): String? {
    val settings = approvals3Koin<SettingsStore>()?.settings?.value ?: return null
    if (!settings.approvals3.voiceTriage) return null
    return approvals3Koin<Approvals3VoiceTriage>()?.reply(text)
}

/**
 * Turning approvals Off from the chat's shield asks first, saying what Off allows; with Confirm Allow on, the
 * fingerprint or screen lock is asked too. Manual and Smart stay one tap.
 */
@Composable
internal fun Approvals3ModeOffDialog(visible: Boolean, onDismiss: () -> Unit, onConfirm: suspend () -> Unit) {
    val mode = LocalAppSettings.current.approvals3Phone.confirmAllow
    val scope = rememberCoroutineScope()
    Dialog(
        visible = visible,
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.approvals3_off_title),
        message = stringResource(Res.string.approvals3_off_message),
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost)
            Button(stringResource(Res.string.approvals3_off_confirm), variant = ButtonVariant.Danger, onClick = {
                onDismiss()
                scope.launch { approvals3ConfirmLoosening(mode) { onConfirm() } }
            })
        },
    )
}

/** A missed call's Call back, asked from outside the chat screen (a notification, the recent calls): the app opens it. */
object Approvals3CallBacks {
    data class Request(val chatId: String, val title: String?, val profile: String?, val gateway: String?)

    private val pending = MutableStateFlow<Request?>(null)

    fun ask(chatId: String, title: String?, profile: String?, gateway: String?) {
        pending.value = Request(chatId, title, profile, gateway)
    }

    /** Hands a Call back for chat [chatId] to [onCall] once, while that chat is on screen. */
    @Composable
    fun Effect(chatId: String?, onCall: (Request) -> Unit) {
        LaunchedEffect(chatId) {
            if (chatId == null) return@LaunchedEffect
            pending.collect { request ->
                if (request != null && request.chatId == chatId && pending.compareAndSet(request, null)) onCall(request)
            }
        }
    }
}
