package dev.hermeskotlin.ui.signin4

import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import com.composables.icons.lucide.CircleHelp
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.ui.settings.LunaPageBar
import dev.hermeskotlin.core.push.PushSetup
import org.koin.compose.koinInject
import androidx.compose.foundation.layout.fillMaxSize
import com.composables.icons.lucide.Download
import dev.hermeskotlin.ui.backup.BackupPages
import dev.hermeskotlin.ui.backup.BackupViewModel
import dev.hermeskotlin.ui.backup.rememberBackupFilePicker
import dev.hermeskotlin.designsystem.components.handCursor
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.ArrowRight
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.KeyRound
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.PlugZap
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.ShieldAlert
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.rememberHoverIndication
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.gateway.InvalidGatewayUrlException
import dev.hermeskotlin.core.gateway.ProbeResult
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.gateway.serverOnlyResults
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.code
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Spinner
import dev.hermeskotlin.designsystem.components.Status
import dev.hermeskotlin.designsystem.components.StatusDot
import dev.hermeskotlin.designsystem.components.Surface
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.designsystem.label
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusSmall
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.success
import dev.hermeskotlin.designsystem.successSoft
import dev.hermeskotlin.designsystem.surface3
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textMuted
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.warning
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.components.ScreenHeader
import dev.hermeskotlin.ui.components.ScreenScaffold
import dev.hermeskotlin.ui.components.rememberClientCertPicker
import dev.hermeskotlin.ui.CopyableOnDesktop
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.flow.drop
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import dev.hermeskotlin.core.signin4.ProxyBasicLogin
import dev.hermeskotlin.core.signin4.ProxyBasicLogins
import dev.hermeskotlin.core.signin4.signin4ProxyLoginAllowedFor
import dev.hermeskotlin.ui.connect.LunaOnboardingDivider
import dev.hermeskotlin.ui.connect.LunaOnboardingRow
import dev.hermeskotlin.ui.connect.LunaOnboardingOpened
import dev.hermeskotlin.ui.connect.LunaOnbTint
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import org.koin.mp.KoinPlatform
import dev.hermeskotlin.designsystem.components.Dialog
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.NavRow
import com.composables.icons.lucide.Lock

/**
 * The connect screen's "Behind a proxy with a password?": the user name and password a reverse proxy in front of the
 * gateway asks for with HTTP basic auth, kept for this address only (signin4/ProxyBasicAuth.kt). It opens by itself
 * when the check finds the proxy asking ([ProbeResult.ProxyLoginRequired]); Save checks the address again with it.
 */
@Composable
internal fun Signin4ProxyLoginRow(address: String, result: ProbeResult?, onRetest: () -> Unit) {
    val logins = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<ProxyBasicLogins>() }.getOrNull() } ?: return
    val scope = rememberCoroutineScope()
    var open by rememberSaveable { mutableStateOf(false) }
    var saved by remember(address) { mutableStateOf<String?>(null) }
    LaunchedEffect(address) { saved = logins.get(address)?.username }
    LaunchedEffect(result) { if (result is ProbeResult.ProxyLoginRequired) open = true }
    LunaOnboardingDivider()
    LunaOnboardingRow(Lucide.Lock, LunaOnbTint.key, stringResource(Res.string.port4_signin4_proxy_row), onClick = { open = !open }, expanded = open)
    if (!open) return
    LunaOnboardingOpened {
        Signin4ProxyLoginFields(
            address = address,
            demanded = result as? ProbeResult.ProxyLoginRequired,
            savedUser = saved,
            onSave = { user, pass ->
                scope.launch {
                    if (logins.set(address, ProxyBasicLogin(user, pass))) saved = user.trim()
                    onRetest()
                }
            },
            onForget = {
                scope.launch {
                    logins.set(address, null)
                    saved = null
                }
            },
        )
    }
}

/** The proxy login's fields, pure for snapshots: what the proxy said, the saved login, and why one can't be sent. */
@Composable
internal fun Signin4ProxyLoginFields(
    address: String,
    demanded: ProbeResult.ProxyLoginRequired?,
    savedUser: String?,
    onSave: (String, String) -> Unit,
    onForget: () -> Unit,
) {
    val user = remember { TextFieldState() }
    val pass = remember { TextFieldState() }
    val allowed = remember(address) { signin4ProxyLoginAllowedFor(address) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            when {
                demanded == null -> stringResource(Res.string.port4_signin4_proxy_hint)
                demanded.realm.isNotBlank() -> stringResource(Res.string.port4_signin4_proxy_asks_realm, demanded.realm)
                else -> stringResource(Res.string.port4_signin4_proxy_asks)
            },
            style = Theme[typography][bodySmall],
            color = Theme[colors][textSecondary],
        )
        if (savedUser != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                StatusDot(
                    if (demanded?.loginSent == true) Status.Error else Status.Ok,
                    stringResource(if (demanded?.loginSent == true) Res.string.port4_signin4_proxy_saved_refused else Res.string.port4_signin4_proxy_saved, savedUser),
                    Modifier.weight(1f, fill = false),
                )
                Button(
                    text = stringResource(Res.string.connect_forget),
                    onClick = onForget,
                    variant = ButtonVariant.Ghost,
                    size = ButtonSize.Small,
                )
            }
        }
        if (!allowed) {
            StatusDot(Status.Warning, stringResource(Res.string.port4_signin4_proxy_https_only))
            return@Column
        }
        TextField(
            state = user,
            label = stringResource(Res.string.port4_signin4_proxy_user),
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next),
        )
        TextField(
            state = pass,
            label = stringResource(Res.string.port4_signin4_proxy_password),
            password = true,
            supportingText = stringResource(Res.string.port4_signin4_proxy_kept),
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Go),
            onKeyboardAction = {
                if (user.text.isNotBlank()) {
                    onSave(user.text.toString(), pass.text.toString())
                    pass.clearText()
                }
            },
        )
        Button(
            text = stringResource(Res.string.port4_signin4_proxy_save),
            onClick = {
                onSave(user.text.toString(), pass.text.toString())
                pass.clearText()
            },
            enabled = user.text.isNotBlank(),
            variant = ButtonVariant.Secondary,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * Settings, the gateway's group: its saved proxy login, to change or forget, once one is saved (the connect screen is
 * where a first one is entered, when the proxy asks).
 */
@Composable
internal fun Signin4ProxyLoginSettingsRow(gateway: SavedGateway?) {
    if (gateway == null) return
    val logins = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<ProxyBasicLogins>() }.getOrNull() } ?: return
    val scope = rememberCoroutineScope()
    var saved by remember(gateway.url) { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(gateway.url, open) { saved = logins.get(gateway.url)?.username }
    val user = saved ?: return
    Divider()
    NavRow(
        title = stringResource(Res.string.port4_signin4_proxy_settings),
        detail = stringResource(Res.string.port4_signin4_proxy_saved, user),
        icon = Lucide.Lock,
        onClick = { open = true },
    )
    if (!open) return
    Dialog(
        visible = true,
        onDismissRequest = { open = false },
        title = stringResource(Res.string.port4_signin4_proxy_settings),
        actions = { Button(text = stringResource(Res.string.port2_common_close), onClick = { open = false }) },
    ) {
        Signin4ProxyLoginFields(
            address = gateway.url,
            demanded = null,
            savedUser = user,
            onSave = { name, pass -> scope.launch { logins.set(gateway.url, ProxyBasicLogin(name, pass)); open = false } },
            onForget = { scope.launch { logins.set(gateway.url, null); open = false } },
        )
    }
}
