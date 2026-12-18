package dev.hermeskotlin.ui.connect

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
import com.composables.icons.lucide.CircleHelp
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

@Composable
internal fun ConnectScreen(
    onContinue: (SavedGateway) -> Unit,
    /** Back to the gateway in use, when one is saved (adding another). */
    onCancel: (() -> Unit)? = null,
    /** A backup was restored here: its gateways are saved now, signed out. */
    onBackupRestored: () -> Unit = {},
    viewModel: ConnectViewModel = koinViewModel(),
    backup: BackupViewModel = koinViewModel(),
    firstRun: LunaFirstRun,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val accessSaved by viewModel.accessSaved.collectAsStateWithLifecycle()
    val pangolinSaved by viewModel.pangolinSaved.collectAsStateWithLifecycle()
    val certAlias by viewModel.certAlias.collectAsStateWithLifecycle()
    val fromLink by viewModel.fromLink.collectAsStateWithLifecycle()
    val lan by viewModel.lan.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel) {
        snapshotFlow { viewModel.url.text.toString() }.drop(1).collect { viewModel.onUrlEdited() }
    }
    // A setup link opened from outside while this screen is up, or that brought the app here (ConnectLink.kt).
    LaunchedEffect(viewModel) {
        dev.hermeskotlin.core.gateway.ConnectLinkInbox.pending.collect { link ->
            if (link != null) dev.hermeskotlin.core.gateway.ConnectLinkInbox.take()?.let {
                firstRun.clear()
                viewModel.applyLink(it)
            }
        }
    }

    // No gateway is in use here, so a backup page left open for one closes.
    LaunchedEffect(backup) { backup.bind(null) }
    val importBackup = rememberBackupFilePicker(onPicked = backup::openFile, onError = backup::openFailed)

    // A fresh start (nothing saved, so nothing to go back to) opens on the welcome; a setup link skips it.
    var welcomed by rememberSaveable { mutableStateOf(onCancel != null || firstRun.started) }
    LaunchedEffect(fromLink) { if (fromLink != null) welcomed = true }

    Box(Modifier.fillMaxSize()) {
    if (!welcomed) {
        LunaWelcomeView(
            onStart = {
                firstRun.start()
                welcomed = true
            },
            onRestore = importBackup,
        )
    } else ConnectView(
        firstRun = onCancel == null && firstRun.started,
        url = viewModel.url,
        state = state,
        access = remember(viewModel, accessSaved) {
            AccessToken(viewModel.accessClientId, viewModel.accessClientSecret, accessSaved, viewModel::forgetAccessToken)
        },
        cert = remember(viewModel, certAlias) {
            ClientCert(certAlias, viewModel::pickClientCert, viewModel::clearClientCert)
        },
        pangolin = remember(viewModel, pangolinSaved) {
            PangolinToken(viewModel.pangolinAccessTokenId, viewModel.pangolinAccessTokenSecret, pangolinSaved, viewModel::forgetPangolinAccessToken)
        },
        onTest = viewModel::testConnection,
        onContinue = {
            // A setup link's own-network address and name come along with its address.
            val link = fromLink?.takeIf { link -> link.url == it.url.value }
            firstRun.continueTo(it.url.value, eligible = onCancel == null && !viewModel.hasSavedGateways())
            onContinue(SavedGateway(it.url.value, provider = PASSWORD_PROVIDER, clientCertAlias = certAlias, localUrl = link?.localUrl, name = link?.name))
        },
        onCancel = onCancel,
        // A fresh install can't open Settings yet, so its Import is here; adding a gateway, Settings has it.
        onImportBackup = importBackup.takeIf { onCancel == null },
        others = { dev.hermeskotlin.ui.apiserver.ApiServerConnectSection() },
        setup = {
            ConnectSetupHelpers(fromLink, lan, viewModel::scanned, viewModel::searchLan, viewModel::pickLan)
            // The desktop: signed in from the phone by a QR code (signin4/Signin4PairFromPhone.kt).
            dev.hermeskotlin.ui.signin4.Signin4PairFromPhone(onContinue)
        },
    )
    BackupPages(backup, pushAvailable = koinInject<PushSetup>().available, onRestored = onBackupRestored)
    // endpoints4: an API server's page, opened from its card above (apiserver/ApiServerHost.kt).
    dev.hermeskotlin.ui.apiserver.ApiServerOverlay(reopen = onCancel == null)
    }
}

/** The Cloudflare Access service token fields, and whether one is saved for this address already. */
internal class AccessToken(
    val clientId: TextFieldState,
    val clientSecret: TextFieldState,
    val saved: Boolean,
    val onForget: () -> Unit,
)

/** The client certificate picked for the address typed, shown by its system-store alias. */
internal class ClientCert(
    val alias: String?,
    val onPick: (String) -> Unit,
    val onClear: () -> Unit,
)

/**
 * The address, tested from inside its field; what the test found; help on which address to use and on
 * Cloudflare Access; and, once the gateway answers with a sign-in the app can use, the way on to it.
 */
@Composable
internal fun ConnectView(
    url: TextFieldState,
    state: ConnectUiState,
    access: AccessToken,
    cert: ClientCert,
    onTest: () -> Unit,
    onContinue: (ProbeResult.Reachable) -> Unit,
    onCancel: (() -> Unit)?,
    /** Restores settings and gateways from a backup file; null where Settings offers it. */
    onImportBackup: (() -> Unit)? = null,
    /** Under the address: a setup link's card, Scan a QR code and Search this network (ConnectSetup.kt). */
    setup: (@Composable () -> Unit)? = null,
    /** Luna's first run, step 1 of 3: the steps over the title, and its words. */
    firstRun: Boolean = false,
    /** The Pangolin access token fields (ConnectPangolin.kt); null leaves its help row out. */
    pangolin: PangolinToken? = null,
    /** Other ways to connect, under the help: Hermes's API server (apiserver/ApiServerHost.kt). */
    others: (@Composable () -> Unit)? = null,
) {
    val result = state.result
    val parsed = GatewayUrl.parseOrNull(url.text.toString())
    // A certificate is picked for a host: typing a path or fixing a typo elsewhere keeps the picker (and an import
    // under way), and a pick that finishes after the host changed isn't applied to the new one.
    val host = parsed?.takeIf { !isDesktop || it.value.startsWith("https://") }?.host
    val port = parsed?.port ?: -1
    val currentTarget by rememberUpdatedState(host to port)
    val picker = key(host, port) {
        rememberClientCertPicker(host, port, onPicked = { alias ->
            if (alias != null && currentTarget == (host to port)) cert.onPick(alias)
        })
    }
    LunaOnboardingPage(
        scroll = rememberScrollState(),
        // Adding another gateway: a page with Back to the one in use.
        topBar = onCancel?.let { cancel -> { LunaPageBar(stringResource(Res.string.connect_add_gateway), onBack = cancel, onSearch = null) } },
    ) {
        if (onCancel == null) {
            if (firstRun) LunaFirstRunSteps(1, stringResource(Res.string.luna_onb_step_connect))
            LunaOnboardingHeading(
                stringResource(if (firstRun) Res.string.luna_onb_connect_title else Res.string.connect_welcome),
                stringResource(if (firstRun) Res.string.luna_onb_connect_detail else Res.string.connect_welcome_detail),
            )
        } else {
            Text(
                stringResource(Res.string.connect_add_gateway_detail),
                style = Theme[typography][body],
                color = Theme[colors][textSecondary],
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        }

        // With a keyboard, the page opens ready for the address to be typed.
        val urlFocus = remember { FocusRequester() }
        if (isDesktop) LaunchedEffect(Unit) { urlFocus.requestFocus() }
        val signInReady = result is ProbeResult.Reachable && result.status.authRequired && result.canSignIn
        // The address as it was when tested: Enter again on it, unchanged, goes on to sign in.
        var testedAs by remember { mutableStateOf<String?>(null) }
        val test = {
            testedAs = url.text.toString()
            onTest()
        }
        val enter = {
            if (isDesktop && signInReady && url.text.toString() == testedAs) onContinue(result as ProbeResult.Reachable) else test()
        }
        TextField(
            state = url,
            focusRequester = urlFocus,
            label = stringResource(Res.string.connect_address),
            placeholder = "100.64.0.1:9119",
            supportingText = stringResource(Res.string.connect_address_detail),
            error = state.urlError?.let { urlErrorText(it) },
            leadingIcon = Lucide.Globe,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            onKeyboardAction = { enter() },
        )

        if (result is ProbeResult.Reachable) ResultCard(result)

        // Anything short of a reachable server goes down the stages, with its problem and fix on the first.
        if (result != null && result !is ProbeResult.Reachable) {
            LunaOnboardingGroup(stringResource(Res.string.luna_onb_problem)) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ConnectionChecklist(results = result.serverOnlyResults(), running = false)
                    // Android 17's local network, or a certificate to look at and trust (reach/ReachHooks.kt).
                    dev.hermeskotlin.ui.reach.ReachProbeHelp(result, onRetest = test)
                    if (result is ProbeResult.Unreachable) {
                        Hint(stringResource(Res.string.connect_start_dashboard))
                        CodeLine(DASHBOARD_COMMAND)
                    }
                }
            }
        }

        if (result is ProbeResult.Reachable && result.url.isExposed) {
            LunaOnboardingNotice(Lucide.ShieldAlert, Theme[colors][danger], stringResource(Res.string.connect_exposed))
        }

        // The page's one gold action: check the address, then, once it answers with a sign-in, go on to it.
        if (signInReady) {
            Button(
                text = stringResource(Res.string.connect_continue),
                onClick = { onContinue(result as ProbeResult.Reachable) },
                trailingIcon = Lucide.ArrowRight,
                size = ButtonSize.Large,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            Button(
                text = stringResource(
                    when {
                        state.testing -> Res.string.luna_onb_checking
                        result != null -> Res.string.luna_onb_check_again
                        else -> Res.string.luna_onb_check
                    },
                ),
                onClick = test,
                loading = state.testing,
                enabled = !state.testing,
                leadingIcon = Lucide.PlugZap,
                size = ButtonSize.Large,
                modifier = Modifier.fillMaxWidth(),
                accessibleLabel = stringResource(if (state.testing) Res.string.connect_testing_connection else Res.string.connect_test_connection),
            )
        }

        setup?.invoke()

        LunaOnboardingGroup(stringResource(Res.string.luna_onb_help)) {
            var whatOpen by rememberSaveable { mutableStateOf(false) }
            LunaOnboardingRow(Lucide.CircleHelp, LunaOnbTint.chat, stringResource(Res.string.luna_onb_what_gateway), onClick = { whatOpen = !whatOpen }, expanded = whatOpen)
            if (whatOpen) {
                LunaOnboardingOpened {
                    Hint(stringResource(Res.string.luna_onb_what_gateway_detail))
                    CodeLine(DASHBOARD_COMMAND)
                }
            }
            LunaOnboardingDivider()

            var guideOpen by remember { mutableStateOf(false) }
            LunaOnboardingRow(Lucide.Globe, LunaOnbTint.network, stringResource(Res.string.connect_which_address), onClick = { guideOpen = !guideOpen }, expanded = guideOpen)
            if (guideOpen) LunaOnboardingOpened { AddressGuide() }
            LunaOnboardingDivider()

            var accessOpen by rememberSaveable { mutableStateOf(false) }
            LaunchedEffect(result, state.accessError, access.saved) {
                if (result is ProbeResult.AccessBlocked || state.accessError != null || access.saved) accessOpen = true
            }
            LunaOnboardingRow(Lucide.KeyRound, LunaOnbTint.key, stringResource(Res.string.connect_behind_access), onClick = { accessOpen = !accessOpen }, expanded = accessOpen)
            if (accessOpen) LunaOnboardingOpened { AccessTokenFields(access, state.accessError, test) }
            // A reverse proxy's own user name and password (signin4/Signin4ProxyLogin.kt).
            dev.hermeskotlin.ui.signin4.Signin4ProxyLoginRow(url.text.toString(), result, test)
            if (pangolin != null) ConnectPangolinRow(pangolin, result, state.pangolinError, test)

            if (picker.available) {
                LunaOnboardingDivider()
                var certOpen by rememberSaveable { mutableStateOf(false) }
                LaunchedEffect(result) {
                    if (result is ProbeResult.ClientCertRequired) certOpen = true
                }
                LunaOnboardingRow(Lucide.ShieldCheck, LunaOnbTint.plain, stringResource(Res.string.connect_need_cert), onClick = { certOpen = !certOpen }, expanded = certOpen)
                if (certOpen) LunaOnboardingOpened { ClientCertFields(cert, demanded = result is ProbeResult.ClientCertRequired, onPick = picker::pick) }
            }
        }

        others?.invoke()

        if (onImportBackup != null) {
            Button(
                text = stringResource(Res.string.connect_import_backup),
                onClick = onImportBackup,
                variant = ButtonVariant.Ghost,
                leadingIcon = Lucide.Download,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** What starts a gateway a phone can reach, as the help and an unreachable address show it. */
private const val DASHBOARD_COMMAND = "hermes dashboard --host 0.0.0.0 --port 9119 --no-open"

/** Why the address typed isn't one. */
@Composable
internal fun urlErrorText(error: InvalidGatewayUrlException): String = when (error.problem) {
    InvalidGatewayUrlException.Problem.Required -> stringResource(Res.string.connect_url_required)
    InvalidGatewayUrlException.Problem.Scheme -> stringResource(Res.string.connect_url_scheme, error.detail)
    InvalidGatewayUrlException.Problem.Invalid -> stringResource(Res.string.connect_url_invalid, error.detail)
    InvalidGatewayUrlException.Problem.NoHost -> stringResource(Res.string.connect_url_no_host)
}

@Composable
private fun accessErrorText(problem: AccessTokenProblem): String = when (problem) {
    AccessTokenProblem.HalfFilled -> stringResource(Res.string.connect_access_half_filled)
}

/** The bundled username/password provider (`auth_providers` entry). */
private const val PASSWORD_PROVIDER = "basic"

/** A Cloudflare Access service token, sent with every request to this gateway's address. */
@Composable
private fun AccessTokenFields(access: AccessToken, error: AccessTokenProblem?, onTest: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Hint(stringResource(Res.string.connect_access_hint))
        if (access.saved) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                StatusDot(Status.Ok, stringResource(Res.string.connect_access_saved))
                Button(
                    text = stringResource(Res.string.connect_forget),
                    onClick = access.onForget,
                    variant = ButtonVariant.Ghost,
                    size = ButtonSize.Small,
                )
            }
            Hint(stringResource(Res.string.connect_access_keep))
        }
        TextField(
            state = access.clientId,
            label = stringResource(Res.string.connect_client_id),
            placeholder = "….access",
            error = error?.let { accessErrorText(it) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next),
        )
        TextField(
            state = access.clientSecret,
            label = stringResource(Res.string.connect_client_secret),
            password = true,
            supportingText = stringResource(if (isDesktop) Res.string.connect_client_secret_detail_desktop else Res.string.connect_client_secret_detail),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
            onKeyboardAction = { onTest() },
        )
    }
}

/** A client certificate selected for the proxy at this address. */
@Composable
private fun ClientCertFields(cert: ClientCert, demanded: Boolean, onPick: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Hint(stringResource(if (demanded) Res.string.connect_cert_demanded else Res.string.connect_cert_hint))
        if (cert.alias != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                StatusDot(Status.Ok, cert.alias)
                Button(
                    text = stringResource(if (isDesktop) Res.string.client_cert_clear_selection else Res.string.connect_forget),
                    onClick = cert.onClear,
                    variant = ButtonVariant.Ghost,
                    size = ButtonSize.Small,
                )
            }
            Hint(stringResource(if (isDesktop) Res.string.connect_cert_kept_desktop else Res.string.connect_cert_kept))
        } else {
            Button(
                text = stringResource(Res.string.connect_pick_cert),
                onClick = onPick,
                variant = ButtonVariant.Secondary,
                size = ButtonSize.Small,
            )
        }
    }
}

/** A gateway that answered: a check, its version, what's next, then what it said under a hairline. */
@Composable
private fun ResultCard(result: ProbeResult.Reachable) {
    val status = result.status
    val signInReady = status.authRequired && result.canSignIn
    Surface(Modifier.fillMaxWidth()) {
        Column(Modifier.semantics(mergeDescendants = true) { }) {
            Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                TintedIcon(Lucide.Check, LunaOnbTint.voice)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        status.version?.let { stringResource(Res.string.connect_reachable_version, it) } ?: stringResource(Res.string.connect_reachable),
                        style = Theme[typography][body].copy(fontWeight = FontWeight.Medium),
                        color = Theme[colors][textColor],
                    )
                    // An older Hermes still connects, but parts of the app won't work on it.
                    if (result.unsupportedVersion) {
                        Text(stringResource(Res.string.hermes_unsupported_version), style = Theme[typography][bodySmall], color = Theme[colors][warning])
                    }
                    if (signInReady) {
                        Text(stringResource(Res.string.connect_tested_next), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
                    }
                }
            }
            val line = Theme[colors][stroke]
            Column(
                Modifier
                    .fillMaxWidth()
                    .drawBehind { drawLine(line, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) }
                    .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                InfoRow(
                    stringResource(Res.string.connect_agent_gateway),
                    stringResource(if (status.gatewayRunning) Res.string.connect_running else Res.string.connect_stopped),
                )
                InfoRow(
                    stringResource(Res.string.check_stage_sign_in),
                    stringResource(
                        when {
                            !status.authRequired -> Res.string.connect_sign_in_not_required
                            status.supportsPasswordLogin && status.supportsNativeSignIn -> Res.string.connect_sign_in_password_or_browser
                            status.supportsPasswordLogin -> Res.string.connect_sign_in_password
                            status.supportsNativeSignIn -> Res.string.connect_sign_in_browser
                            else -> Res.string.connect_sign_in_unsupported
                        },
                    ),
                )
                if (status.profiles.isNotEmpty()) InfoRow(stringResource(Res.string.connect_profiles), status.profiles.joinToString())

                if (!result.canSignIn) {
                    StatusDot(Status.Warning, stringResource(Res.string.connect_no_sign_in), Modifier.padding(top = 4.dp))
                    Hint(stringResource(Res.string.connect_no_sign_in_detail))
                } else if (!status.authRequired) {
                    StatusDot(Status.Warning, stringResource(Res.string.connect_auth_off), Modifier.padding(top = 4.dp))
                    Hint(stringResource(Res.string.connect_auth_off_detail))
                }
            }
        }
    }
}

@Composable
private fun InfoRow(name: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(name, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
        Text(
            value,
            style = Theme[typography][bodySmall],
            color = Theme[colors][textColor],
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun Hint(message: String) {
    Text(message, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
}

@Composable
private fun CodeLine(command: String) {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Box(
        Modifier
            .fillMaxWidth()
            .background(Theme[colors][well], shape)
            .border(1.dp, Theme[colors][stroke], shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        // One line that scrolls, so a flag never wraps away from its value.
        CopyableOnDesktop {
            Text(command, style = Theme[typography][code], color = Theme[colors][textColor], singleLine = true, modifier = Modifier.horizontalScroll(rememberScrollState()))
        }
    }
}
