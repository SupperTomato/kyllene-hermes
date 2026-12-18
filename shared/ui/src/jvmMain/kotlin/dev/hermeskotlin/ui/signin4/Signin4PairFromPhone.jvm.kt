package dev.hermeskotlin.ui.signin4

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import com.composables.icons.lucide.X
import com.composables.icons.lucide.Check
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
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.flow.MutableStateFlow

/** Desktop: "Sign in from your phone" under the address, and the pairing dialog it opens. */
@Composable
internal actual fun Signin4PairFromPhone(onPaired: (SavedGateway) -> Unit) {
    val credentials = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<Signin4PairCredentials>() }.getOrNull() } ?: return
    var open by remember { mutableStateOf(false) }
    Button(
        text = stringResource(Res.string.port4_signin4_from_phone),
        onClick = { open = true },
        variant = ButtonVariant.Ghost,
        leadingIcon = Lucide.MonitorSmartphone,
        modifier = Modifier.fillMaxWidth(),
    )
    if (!open) return
    val scope = rememberCoroutineScope()
    // A fresh key, session and listener each time it opens; closed with the dialog.
    var attempt by remember { mutableStateOf(0) }
    val receiver = remember(attempt) { runCatching { Signin4PairReceiver(scope, name = signin4ComputerName()) }.getOrNull() }
    DisposableEffect(receiver) { onDispose { receiver?.close() } }
    val state by (receiver?.state ?: remember { MutableStateFlow<Signin4PairState>(Signin4PairState.Failed) }).collectAsState()
    var applying by remember(attempt) { mutableStateOf(false) }
    LaunchedEffect(state) {
        val done = state as? Signin4PairState.Done ?: return@LaunchedEffect
        if (applying) return@LaunchedEffect
        applying = true
        val gateway = runCatching { credentials.apply(done.signIn) }.getOrNull()
        open = false
        if (gateway != null) onPaired(gateway)
    }
    val close = { open = false }
    Dialog(
        visible = true,
        onDismissRequest = close,
        title = stringResource(Res.string.port4_signin4_from_phone),
        actions = {
            Signin4PairDesktopActions(
                state,
                onMatch = { receiver?.confirm(true) },
                onMismatch = { receiver?.confirm(false) },
                onAgain = { attempt++ },
                onClose = close,
            )
        },
    ) {
        Signin4PairDesktopContent(state, receiver?.offer?.toUri(), Modifier.weight(1f, fill = false))
    }
}

/** The computer's name for the phone to show: the host name, when there is one. */
private fun signin4ComputerName(): String? = (
    System.getenv("HOSTNAME")?.takeIf { it.isNotBlank() }
        ?: runCatching { java.io.File("/etc/hostname").readText() }.getOrNull()
        ?: System.getenv("COMPUTERNAME")
    )?.trim()?.substringBefore('.')?.take(40)?.takeIf { it.isNotBlank() && it != "localhost" }

/** The desktop's pairing page for [state], pure for snapshots: the QR code to scan, then the code to compare. */
@Composable
internal fun Signin4PairDesktopContent(state: Signin4PairState, offerUri: String?, modifier: Modifier = Modifier) {
    val scroll = rememberScrollState()
    Column(modifier.fillMaxWidth().signin4ScrollFade(scroll).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (state) {
            Signin4PairState.Waiting -> {
                Signin4Text(stringResource(Res.string.port4_signin4_desk_scan))
                if (offerUri != null) {
                    Surface(Modifier.fillMaxWidth()) {
                        Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                            ConnectQrCode(offerUri, stringResource(Res.string.port4_signin4_desk_qr), Modifier.widthIn(max = 240.dp).fillMaxWidth())
                        }
                    }
                }
                Signin4Text(stringResource(Res.string.port4_signin4_desk_network), tertiary = true)
            }
            is Signin4PairState.Compare -> {
                Signin4Question(stringResource(Res.string.port4_signin4_desk_compare))
                Signin4Code(state.code)
                if (state.confirmed) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Spinner()
                        Signin4Text(stringResource(Res.string.port4_signin4_desk_waiting_phone))
                    }
                } else {
                    Signin4Text(stringResource(Res.string.port4_signin4_desk_compare_detail))
                }
            }
            is Signin4PairState.Done -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Spinner()
                Signin4Text(stringResource(Res.string.port4_signin4_desk_signing_in))
            }
            Signin4PairState.Cancelled -> StatusDot(Status.Warning, stringResource(Res.string.port4_signin4_desk_cancelled))
            Signin4PairState.Failed -> StatusDot(Status.Error, stringResource(Res.string.port4_signin4_desk_failed))
        }
    }
}

@Composable
internal fun RowScope.Signin4PairDesktopActions(
    state: Signin4PairState,
    onMatch: () -> Unit,
    onMismatch: () -> Unit,
    onAgain: () -> Unit,
    onClose: () -> Unit,
) {
    when (state) {
        // The phone's two answers, the same way round and the same weight.
        is Signin4PairState.Compare -> DecisionButtons(
            safe = stringResource(Res.string.port4_signin4_pair_mismatch),
            onSafe = onMismatch,
            confirm = stringResource(Res.string.port4_signin4_desk_match),
            onConfirm = onMatch,
            modifier = Modifier.weight(1f),
            safeIcon = Lucide.X,
            confirmIcon = Lucide.Check,
            confirmEnabled = !state.confirmed,
        )
        Signin4PairState.Cancelled, Signin4PairState.Failed -> {
            Button(text = stringResource(Res.string.port2_common_close), onClick = onClose, variant = ButtonVariant.Ghost)
            Button(text = stringResource(Res.string.port4_signin4_pair_again), onClick = onAgain)
        }
        else -> Button(text = stringResource(Res.string.common_cancel), onClick = onClose, variant = ButtonVariant.Ghost)
    }
}
