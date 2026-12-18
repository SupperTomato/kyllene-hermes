package dev.hermeskotlin.ui.signin4

import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.size
import com.composeunstyled.UnstyledIcon
import com.composables.icons.lucide.X
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.KeyRound
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.accentText
import dev.hermeskotlin.designsystem.accentStroke
import dev.hermeskotlin.designsystem.accentSoft
import dev.hermeskotlin.designsystem.components.DecisionButtons
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.QrCode
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.gateway.ConnectLink
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.connect.ConnectQrCode
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform
import dev.hermeskotlin.core.signin4.*
import dev.hermeskotlin.ui.connect.ConnectQrScanners
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.settings.NavRow
import dev.hermeskotlin.ui.settings.Divider
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.MonitorSmartphone
import dev.hermeskotlin.designsystem.components.Spinner
import dev.hermeskotlin.designsystem.components.Status
import dev.hermeskotlin.designsystem.components.StatusDot
import dev.hermeskotlin.designsystem.code
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.bodySmall
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.well
import dev.hermeskotlin.designsystem.radiusMedium
import dev.hermeskotlin.designsystem.radii
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box

/** Where the phone's part of pairing a computer stands. */
internal sealed interface Signin4PhoneStep {
    data object Start : Signin4PhoneStep
    data object Reaching : Signin4PhoneStep
    data class Compare(val code: String, val computer: String?, val share: Signin4PairShare, val sending: Boolean = false) : Signin4PhoneStep
    data class Sent(val share: Signin4PairShare) : Signin4PhoneStep
    data class Failed(val problem: Problem) : Signin4PhoneStep {
        enum class Problem { NotAPairingCode, Unreachable, Refused }
    }
}

/**
 * The phone's side of pairing a computer for [gateway]: scan the computer's code, reach it with a one-time key, show
 * the code both screens must agree on, and only on the user's Send hand over the sealed sign-in.
 */
internal class Signin4PairPhone(
    private val gateway: SavedGateway,
    private val sender: Signin4PairSender,
    private val credentials: Signin4PairCredentials,
    private val scope: CoroutineScope,
) {
    var step by mutableStateOf<Signin4PhoneStep>(Signin4PhoneStep.Start)
        private set
    private var started: Signin4PairStarted? = null
    private var job: Job? = null

    /** What a scan gave: a computer's pairing code, or anything else (said so). */
    fun scanned(text: String?) {
        if (text == null) return
        val offer = Signin4PairOffer.parse(text) ?: run {
            step = Signin4PhoneStep.Failed(Signin4PhoneStep.Failed.Problem.NotAPairingCode)
            return
        }
        step = Signin4PhoneStep.Reaching
        job?.cancel()
        job = scope.launch {
            val hello = sender.hello(offer)
            if (hello == null) {
                step = Signin4PhoneStep.Failed(Signin4PhoneStep.Failed.Problem.Unreachable)
                return@launch
            }
            started = hello
            step = Signin4PhoneStep.Compare(hello.code, offer.name, credentials.share(gateway))
        }
    }

    /** The user saw the same code on both screens: only now does anything of theirs leave the phone. */
    fun send() {
        val current = step as? Signin4PhoneStep.Compare ?: return
        val hello = started ?: return
        step = current.copy(sending = true)
        job = scope.launch {
            step = when (sender.send(hello, credentials.collect(gateway))) {
                Signin4PairOutcome.Sent -> Signin4PhoneStep.Sent(current.share)
                Signin4PairOutcome.Unreachable -> Signin4PhoneStep.Failed(Signin4PhoneStep.Failed.Problem.Unreachable)
                is Signin4PairOutcome.Refused -> Signin4PhoneStep.Failed(Signin4PhoneStep.Failed.Problem.Refused)
            }
        }
    }

    fun restart() {
        job?.cancel()
        started = null
        step = Signin4PhoneStep.Start
    }
}

/** Settings › Account on the phone: Sign in a computer, which opens the pairing (none on the desktop or without Koin). */
@Composable
internal fun Signin4PairComputerRow(gateway: SavedGateway?) {
    if (gateway == null || isDesktop) return
    val koin = remember { runCatching { KoinPlatform.getKoinOrNull() }.getOrNull() } ?: return
    val sender = remember { koin.getOrNull<Signin4PairSender>() } ?: return
    val credentials = remember { koin.getOrNull<Signin4PairCredentials>() } ?: return
    var open by remember { mutableStateOf(false) }
    Divider()
    NavRow(
        title = stringResource(Res.string.port4_signin4_pair_row),
        detail = stringResource(Res.string.port4_signin4_pair_row_detail),
        icon = Lucide.MonitorSmartphone,
        onClick = { open = true },
    )
    if (!open) return
    val scope = rememberCoroutineScope()
    val pairing = remember(gateway.url) { Signin4PairPhone(gateway, sender, credentials, scope) }
    val scanner = ConnectQrScanners.scanner
    val close = {
        pairing.restart()
        open = false
    }
    Dialog(
        visible = true,
        onDismissRequest = close,
        title = stringResource(Res.string.port4_signin4_pair_row),
        actions = { Signin4PairPhoneActions(pairing.step, canScan = scanner != null, onScan = { scope.launch { pairing.scanned(scanner?.invoke()) } }, onSend = pairing::send, onRestart = pairing::restart, onClose = close) },
    ) {
        Signin4PairPhoneContent(pairing.step, gateway.label, canScan = scanner != null, Modifier.weight(1f, fill = false))
    }
}

/** The phone's pairing page for [step], pure for snapshots. */
@Composable
internal fun Signin4PairPhoneContent(step: Signin4PhoneStep, gatewayLabel: String, canScan: Boolean, modifier: Modifier = Modifier) {
    // Scrolls on a short screen (the cover), so the answers below always stay in view.
    val scroll = rememberScrollState()
    Column(modifier.fillMaxWidth().signin4ScrollFade(scroll).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (step) {
            Signin4PhoneStep.Start -> {
                Signin4Text(stringResource(Res.string.port4_signin4_pair_phone_start, gatewayLabel))
                Signin4Text(stringResource(Res.string.port4_signin4_pair_phone_nothing_yet), tertiary = true)
                if (!canScan) StatusDot(Status.Warning, stringResource(Res.string.port4_signin4_pair_no_scanner))
            }
            Signin4PhoneStep.Reaching -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Spinner()
                Signin4Text(stringResource(Res.string.port4_signin4_pair_reaching))
            }
            is Signin4PhoneStep.Compare -> {
                Signin4Question(
                    step.computer?.let { stringResource(Res.string.port4_signin4_pair_compare_named, it) }
                        ?: stringResource(Res.string.port4_signin4_pair_compare),
                )
                Signin4Code(step.code)
                Text(stringResource(Res.string.port4_polish5_si_phone_guard), style = Theme[typography][bodySmall], color = Theme[colors][text])
                Signin4Shared(stringResource(signin4ShareText(step.share)))
            }
            is Signin4PhoneStep.Sent -> {
                StatusDot(Status.Ok, stringResource(Res.string.port4_signin4_pair_sent))
                Signin4Text(stringResource(if (step.share == Signin4PairShare.AddressOnly) Res.string.port4_signin4_pair_sent_address else Res.string.port4_signin4_pair_sent_detail))
            }
            is Signin4PhoneStep.Failed -> StatusDot(
                Status.Error,
                stringResource(
                    when (step.problem) {
                        Signin4PhoneStep.Failed.Problem.NotAPairingCode -> Res.string.port4_signin4_pair_not_code
                        Signin4PhoneStep.Failed.Problem.Unreachable -> Res.string.port4_signin4_pair_unreachable
                        Signin4PhoneStep.Failed.Problem.Refused -> Res.string.port4_signin4_pair_refused
                    },
                ),
            )
        }
    }
}

/** What the phone will hand over, said before Send. */
internal fun signin4ShareText(share: Signin4PairShare) = when (share) {
    Signin4PairShare.SessionToken -> Res.string.port4_signin4_pair_share_token
    Signin4PairShare.Session -> Res.string.port4_signin4_pair_share_session
    Signin4PairShare.AddressOnly -> Res.string.port4_signin4_pair_share_address
}

@Composable
internal fun RowScope.Signin4PairPhoneActions(
    step: Signin4PhoneStep,
    canScan: Boolean,
    onScan: () -> Unit,
    onSend: () -> Unit,
    onRestart: () -> Unit,
    onClose: () -> Unit,
) {
    when (step) {
        Signin4PhoneStep.Start -> {
            Button(text = stringResource(Res.string.common_cancel), onClick = onClose, variant = ButtonVariant.Ghost)
            if (canScan) Button(text = stringResource(Res.string.port4_signin4_pair_scan), onClick = onScan, leadingIcon = Lucide.QrCode)
        }
        Signin4PhoneStep.Reaching -> Button(text = stringResource(Res.string.common_cancel), onClick = onRestart, variant = ButtonVariant.Ghost)
        // Both answers weigh the same, full width at the panel's foot where the thumb is: the code decides, not the button.
        is Signin4PhoneStep.Compare -> DecisionButtons(
            safe = stringResource(Res.string.port4_signin4_pair_mismatch),
            onSafe = onClose,
            confirm = stringResource(Res.string.port4_signin4_pair_send),
            onConfirm = onSend,
            modifier = Modifier.weight(1f),
            safeIcon = Lucide.X,
            confirmIcon = Lucide.Check,
            safeEnabled = !step.sending,
            confirming = step.sending,
        )
        is Signin4PhoneStep.Sent -> Button(text = stringResource(Res.string.port2_common_close), onClick = onClose)
        is Signin4PhoneStep.Failed -> {
            Button(text = stringResource(Res.string.port2_common_close), onClick = onClose, variant = ButtonVariant.Ghost)
            Button(text = stringResource(Res.string.port4_signin4_pair_again), onClick = onRestart)
        }
    }
}

/** The six digits, large and spaced on a well, the same on both screens. */
@Composable
internal fun Signin4Code(digits: String) {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Box(
        Modifier
            .fillMaxWidth()
            .background(Theme[colors][well], shape)
            .border(1.dp, Theme[colors][stroke], shape)
            .padding(vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            digits,
            style = Theme[typography][code].copy(fontSize = 34.sp, lineHeight = 42.sp, letterSpacing = 6.sp, fontWeight = FontWeight.SemiBold),
            color = Theme[colors][text],
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { contentDescription = digits.replace(" ", "").toList().joinToString(" ") },
        )
    }
}

/** The question the code answers, a step above the notes around it. */
@Composable
internal fun Signin4Question(message: String) {
    Text(message, style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
}

/** What leaves the device on the confirm, in plain words on a tinted block so it isn't read past. */
@Composable
internal fun Signin4Shared(message: String) {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Row(
        Modifier
            .fillMaxWidth()
            .background(Theme[colors][accentSoft], shape)
            .border(1.dp, Theme[colors][accentStroke], shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        UnstyledIcon(Lucide.KeyRound, contentDescription = null, tint = Theme[colors][accentText], modifier = Modifier.padding(top = 1.dp).size(18.dp))
        Text(message, style = Theme[typography][bodySmall], color = Theme[colors][text], modifier = Modifier.weight(1f))
    }
}

/** A soft fade at the foot while more scrolls below, so a cut line reads as more to come, not a clash. */
internal fun Modifier.signin4ScrollFade(scroll: ScrollState): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        if (scroll.canScrollForward) {
            val fade = 28.dp.toPx().coerceAtMost(size.height / 3)
            drawRect(
                Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = size.height - fade, endY = size.height),
                topLeft = Offset(0f, size.height - fade),
                blendMode = BlendMode.DstIn,
            )
        }
    }

@Composable
internal fun Signin4Text(message: String, tertiary: Boolean = false) {
    Text(message, style = Theme[typography][bodySmall], color = Theme[colors][if (tertiary) textTertiary else textSecondary])
}
