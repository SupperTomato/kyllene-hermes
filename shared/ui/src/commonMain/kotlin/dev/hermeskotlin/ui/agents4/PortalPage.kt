package dev.hermeskotlin.ui.agents4

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Coins
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.LogIn
import com.composables.icons.lucide.LogOut
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plug
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.UserRound
import com.composables.icons.lucide.Wallet
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.admin.OAuthStart
import dev.hermeskotlin.core.admin.ProvidersApi
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.ConnectLink
import dev.hermeskotlin.core.gateway.ConnectLinkInbox
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.portal4.BillingResult
import dev.hermeskotlin.core.portal4.BillingState
import dev.hermeskotlin.core.portal4.CloudAgent
import dev.hermeskotlin.core.portal4.CloudAgents
import dev.hermeskotlin.core.portal4.PortalDeviceCode
import dev.hermeskotlin.core.portal4.PortalGatewayApi
import dev.hermeskotlin.core.portal4.PortalPoll
import dev.hermeskotlin.core.portal4.PortalRpc
import dev.hermeskotlin.core.portal4.PortalSignIn
import dev.hermeskotlin.core.portal4.StepUpCode
import dev.hermeskotlin.core.portal4.SubscriptionState
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.admin.AdminHint
import dev.hermeskotlin.ui.admin.AdminItemRow
import dev.hermeskotlin.ui.admin.AdminScaffold
import dev.hermeskotlin.ui.admin.AdminValueRow
import dev.hermeskotlin.ui.admin.LunaHermesNotice
import dev.hermeskotlin.ui.admin.LunaHermesTone
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.ActionRow
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.Section
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * Settings › Account & gateways: the one way in to Nous Portal. Nothing reaches the Portal, from the app or through the
 * gateway, until this row is tapped and its page is open.
 */
@Composable
internal fun PortalSettingsRow() {
    val gateway = rememberConnectedGateway()
    Divider()
    ActionRow(stringResource(Res.string.pt4_settings_row), Lucide.LogIn) { Agents4Pages.open(Agents4Page.Portal(gateway)) }
}

@Composable
internal fun rememberConnectedGateway(): GatewayUrl? {
    val connection = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<GatewayConnection>() }.getOrNull() } ?: return null
    val state by connection.state.collectAsState()
    return (state as? ConnectionState.Connected)?.gateway
}

/** What the gateway's Nous account read came back as. */
internal sealed interface GatewayAccountLoad {
    data object Loading : GatewayAccountLoad
    data object Unsupported : GatewayAccountLoad
    data object NotConnected : GatewayAccountLoad
    data class Failed(val why: String) : GatewayAccountLoad
    data class Ready(val billing: BillingState?, val plan: SubscriptionState?) : GatewayAccountLoad {
        val signedIn: Boolean get() = billing?.loggedIn == true || plan?.loggedIn == true
    }
}

/** The app's own Portal sign-in, for Hermes Cloud. */
internal sealed interface CloudLoad {
    data object SignedOut : CloudLoad
    data class Waiting(val code: PortalDeviceCode) : CloudLoad
    data object Loading : CloudLoad
    data class Ready(val agents: CloudAgents) : CloudLoad
    data class Failed(val why: String) : CloudLoad
}

/** What a page dialog is asking. */
internal sealed interface PortalAsk {
    data class TopUp(val presets: List<Pair<String, String>>, val card: String?) : PortalAsk
    data class ConfirmTopUp(val amount: String, val shown: String, val card: String?) : PortalAsk
    data class AutoRefill(val current: dev.hermeskotlin.core.portal4.BillingAutoReload?) : PortalAsk
    data class ConfirmAutoRefill(val enabled: Boolean, val threshold: String, val reloadTo: String, val card: String?) : PortalAsk
    data class StepUp(val code: StepUpCode?) : PortalAsk
    data class DeleteFirst(val balance: String?, val plan: String?) : PortalAsk
    data class DeleteSecond(val portalUrl: String) : PortalAsk
    data object SwitchAccount : PortalAsk
    data class Message(val words: String, val error: Boolean) : PortalAsk
}

/**
 * The Nous Portal page: the Nous account the gateway is signed in to (plan, credits, balance, top-ups, auto-refill,
 * hosted connectors, switching or deleting the account), and Hermes Cloud through Luna's own Portal sign-in. Reads only
 * while it is open; every money step and the account's deletion ask first, showing the amount or what is lost.
 */
@OptIn(kotlin.uuid.ExperimentalUuidApi::class)
@Composable
internal fun PortalPage(gateway: GatewayUrl?, onBack: () -> Unit) {
    val koin = remember { runCatching { KoinPlatform.getKoinOrNull() }.getOrNull() }
    val api = remember(koin) { koin?.getOrNull<PortalGatewayApi>() }
    val signIn = remember(koin) { koin?.getOrNull<PortalSignIn>() }
    val providers = remember(koin) { koin?.getOrNull<ProvidersApi>() }
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var reads by remember { mutableIntStateOf(0) }
    var account by remember { mutableStateOf<GatewayAccountLoad>(GatewayAccountLoad.Loading) }
    var cloud by remember { mutableStateOf<CloudLoad>(CloudLoad.SignedOut) }
    var gatewaySignIn by remember { mutableStateOf<OAuthStart?>(null) }
    var ask by remember { mutableStateOf<PortalAsk?>(null) }
    var busy by remember { mutableStateOf(false) }
    var chargeNote by remember { mutableStateOf<String?>(null) }
    // The write to retry once the billing step-up is granted; held only while its question is up.
    var pendingRetry by remember { mutableStateOf<(() -> Unit)?>(null) }
    val texts = PortalTexts.remember()

    LaunchedEffect(api, reads) {
        if (api == null) {
            account = GatewayAccountLoad.NotConnected
            return@LaunchedEffect
        }
        account = GatewayAccountLoad.Loading
        account = readAccount(api)
    }
    LaunchedEffect(signIn, reads) {
        if (signIn == null || cloud is CloudLoad.Waiting) return@LaunchedEffect
        if (!signIn.signedIn()) {
            cloud = CloudLoad.SignedOut
            return@LaunchedEffect
        }
        cloud = CloudLoad.Loading
        cloud = CloudLoad.Ready(signIn.cloudAgents())
    }
    // The app's device sign-in: polled only while the page is open, at the Portal's own pace, until the code expires.
    val waiting = (cloud as? CloudLoad.Waiting)?.code
    LaunchedEffect(waiting) {
        val code = waiting ?: return@LaunchedEffect
        var interval = code.intervalSeconds
        val deadline = kotlin.time.Clock.System.now().epochSeconds + code.expiresInSeconds
        while (kotlin.time.Clock.System.now().epochSeconds < deadline) {
            delay(interval * 1000)
            val poll = try {
                signIn?.poll(code) ?: return@LaunchedEffect
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                continue
            }
            when (poll) {
                PortalPoll.Pending -> Unit
                PortalPoll.SlowDown -> interval = (interval + 5).coerceAtMost(30)
                is PortalPoll.Done -> {
                    cloud = CloudLoad.Loading
                    cloud = CloudLoad.Ready(signIn?.cloudAgents() ?: CloudAgents.SignInAgain)
                    return@LaunchedEffect
                }
                is PortalPoll.Refused -> {
                    cloud = CloudLoad.Failed(poll.why)
                    return@LaunchedEffect
                }
            }
        }
        cloud = CloudLoad.Failed(texts.expired)
    }
    // The gateway's own Nous sign-in (its provider OAuth), polled while the page is open.
    LaunchedEffect(gatewaySignIn) {
        val started = gatewaySignIn ?: return@LaunchedEffect
        val url = gateway ?: return@LaunchedEffect
        repeat(200) {
            delay(3000)
            when (val poll = providers?.pollOAuth(url, null, NOUS, started.sessionId)) {
                is ApiResult.Success -> when {
                    poll.value.approved -> {
                        gatewaySignIn = null
                        reads++
                        return@LaunchedEffect
                    }
                    !poll.value.pending -> {
                        gatewaySignIn = null
                        ask = PortalAsk.Message(poll.value.errorMessage ?: texts.signInFailed, error = true)
                        return@LaunchedEffect
                    }
                }
                else -> Unit
            }
        }
        gatewaySignIn = null
    }

    fun startGatewaySignIn() {
        val url = gateway ?: return
        scope.launch {
            busy = true
            when (val started = providers?.startOAuth(url, null, NOUS)) {
                is ApiResult.Success -> {
                    gatewaySignIn = started.value
                    (started.value.verificationUrl ?: started.value.authUrl)?.let { runCatching { uri.openUri(it) } }
                }
                is ApiResult.Failed -> ask = PortalAsk.Message(started.message, error = true)
                is ApiResult.Unavailable -> ask = PortalAsk.Message(started.message, error = true)
                else -> ask = PortalAsk.Message(texts.signInFailed, error = true)
            }
            busy = false
        }
    }

    fun runCharge(amount: String, key: String) {
        val a = api ?: return
        scope.launch {
            busy = true
            chargeNote = null
            when (val result = a.charge(amount, key)) {
                is PortalRpc.Ok -> when {
                    result.value.ok && result.value.chargeId != null -> {
                        // Money isn't confirmed by the start: read its status a few times while the page is open.
                        chargeNote = texts.chargePending
                        val id = result.value.chargeId!!
                        repeat(10) {
                            delay(3000)
                            val status = (a.chargeStatus(id) as? PortalRpc.Ok)?.value
                            when (status?.status) {
                                "settled" -> {
                                    chargeNote = texts.chargeSettled
                                    reads++
                                    busy = false
                                    return@launch
                                }
                                "failed" -> {
                                    chargeNote = texts.chargeFailed(status?.reason ?: status?.message.orEmpty())
                                    busy = false
                                    return@launch
                                }
                            }
                        }
                    }
                    result.value.ok -> reads++
                    result.value.needsStepUp -> ask = PortalAsk.StepUp(null).also { pendingRetry = { runCharge(amount, key) } }
                    else -> ask = PortalAsk.Message(billingWords(result.value, texts), error = true)
                }
                is PortalRpc.Refused -> ask = PortalAsk.Message(result.message, error = true)
                else -> ask = PortalAsk.Message(texts.unsupported, error = true)
            }
            busy = false
        }
    }

    fun runAutoRefill(enabled: Boolean, threshold: String, reloadTo: String) {
        val a = api ?: return
        scope.launch {
            busy = true
            when (val result = a.autoReload(enabled, threshold.takeIf { enabled }, reloadTo.takeIf { enabled })) {
                is PortalRpc.Ok -> when {
                    result.value.ok -> reads++
                    result.value.needsStepUp -> ask = PortalAsk.StepUp(null).also { pendingRetry = { runAutoRefill(enabled, threshold, reloadTo) } }
                    else -> ask = PortalAsk.Message(billingWords(result.value, texts), error = true)
                }
                is PortalRpc.Refused -> ask = PortalAsk.Message(result.message, error = true)
                else -> ask = PortalAsk.Message(texts.unsupported, error = true)
            }
            busy = false
        }
    }

    // The billing device check: its URL and code arrive as an event while the call waits for the approval.
    val stepping = ask as? PortalAsk.StepUp
    LaunchedEffect(stepping != null) {
        val a = api ?: return@LaunchedEffect
        if (stepping == null) return@LaunchedEffect
        launch { a.stepUpCodes().collect { code -> if (ask is PortalAsk.StepUp) ask = PortalAsk.StepUp(code) } }
        val result = a.stepUp()
        val granted = (result as? PortalRpc.Ok)?.value?.granted == true
        ask = null
        val retry = pendingRetry
        if (granted) retry?.invoke() else ask = PortalAsk.Message(texts.stepUpNotGranted, error = true)
        pendingRetry = null
    }

    PortalView(
        account = account,
        cloud = cloud,
        gatewaySignIn = gatewaySignIn,
        busy = busy,
        chargeNote = chargeNote,
        onBack = onBack,
        onRefresh = { reads++ },
        onGatewaySignIn = ::startGatewaySignIn,
        onOpen = { runCatching { uri.openUri(it) } },
        onTopUp = { billing ->
            ask = PortalAsk.TopUp(billing.chargePresets.zip(billing.chargePresetsDisplay.ifEmpty { billing.chargePresets }), cardLine(billing))
        },
        onAutoRefill = { billing -> ask = PortalAsk.AutoRefill(billing.autoReload) },
        onConnectors = { if (gateway != null) Agents4Pages.open(Agents4Page.PortalConnectors(gateway)) },
        onSwitchAccount = { ask = PortalAsk.SwitchAccount },
        onDelete = { billing, plan -> ask = PortalAsk.DeleteFirst(billing?.balanceDisplay, plan?.current?.tierName ?: plan?.usage?.planName) },
        onCloudSignIn = {
            scope.launch {
                cloud = CloudLoad.Loading
                cloud = try {
                    CloudLoad.Waiting(signIn!!.startDeviceSignIn()).also { runCatching { uri.openUri(it.code.verificationUriComplete) } }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    CloudLoad.Failed(e.message ?: "")
                }
            }
        },
        onCloudSignOut = { scope.launch { signIn?.signOut(); cloud = CloudLoad.SignedOut } },
        onPickOrg = { org -> scope.launch { cloud = CloudLoad.Loading; cloud = CloudLoad.Ready(signIn?.cloudAgents(org) ?: CloudAgents.SignInAgain) } },
        onConnectAgent = { agent ->
            val url = agent.dashboardUrl ?: return@PortalView
            // The normal sign-in takes it from here: the connect screen opens with the agent's address filled in.
            ConnectLinkInbox.offer(ConnectLink(url = url, name = agent.name))
            Agents4Pages.close()
        },
    )
    PortalDialogs(
        ask = ask,
        onDismiss = { ask = null },
        onTopUp = { amount, shown, card -> ask = PortalAsk.ConfirmTopUp(amount, shown, card) },
        onConfirmTopUp = { amount ->
            ask = null
            runCharge(amount, kotlin.uuid.Uuid.random().toString())
        },
        onAutoRefill = { enabled, threshold, reloadTo -> ask = PortalAsk.ConfirmAutoRefill(enabled, threshold, reloadTo, (account as? GatewayAccountLoad.Ready)?.billing?.let(::cardLine)) },
        onConfirmAutoRefill = { enabled, threshold, reloadTo ->
            ask = null
            runAutoRefill(enabled, threshold, reloadTo)
        },
        onDeleteContinue = {
            val url = ((account as? GatewayAccountLoad.Ready)?.billing?.portalUrl ?: (account as? GatewayAccountLoad.Ready)?.plan?.portalUrl)
                ?.takeIf { it.startsWith("https://") } ?: dev.hermeskotlin.core.portal4.NOUS_PORTAL_ORIGIN
            ask = PortalAsk.DeleteSecond(url)
        },
        onDeleteOpen = { url ->
            ask = null
            runCatching { uri.openUri(url) }
        },
        onSwitchConfirm = {
            ask = null
            val url = gateway ?: return@PortalDialogs
            scope.launch {
                busy = true
                providers?.disconnectOAuth(url, null, NOUS)
                busy = false
                startGatewaySignIn()
            }
        },
        onOpen = { runCatching { uri.openUri(it) } },
    )
}

internal const val NOUS = "nous"

private suspend fun readAccount(api: PortalGatewayApi): GatewayAccountLoad {
    val billing = api.billingState()
    if (billing is PortalRpc.Unsupported) return GatewayAccountLoad.Unsupported
    if (billing is PortalRpc.NotConnected) return GatewayAccountLoad.NotConnected
    val plan = api.subscriptionState()
    val b = (billing as? PortalRpc.Ok)?.value
    val p = (plan as? PortalRpc.Ok)?.value
    if (b == null && p == null) return GatewayAccountLoad.Failed((billing as? PortalRpc.Refused)?.message.orEmpty())
    return GatewayAccountLoad.Ready(b, p)
}

internal fun cardLine(billing: BillingState): String? =
    billing.card?.let { it.display ?: it.masked.ifBlank { "${it.brand} ${it.last4}".trim() } }?.takeIf { it.isNotBlank() }
        ?: billing.paymentMethod?.let { listOfNotNull(it.brand ?: it.wallet, it.last4?.let { l -> "•••• $l" }).joinToString(" ") }?.takeIf { it.isNotBlank() }

private fun billingWords(result: BillingResult, texts: PortalTexts): String =
    result.message?.takeIf { it.isNotBlank() } ?: result.error ?: texts.signInFailed

/** Words the page's code needs outside composition, read once while composing. */
internal class PortalTexts(
    val expired: String,
    val signInFailed: String,
    val chargePending: String,
    val chargeSettled: String,
    val chargeFailedFormat: String,
    val unsupported: String,
    val stepUpNotGranted: String,
) {
    fun chargeFailed(why: String) = chargeFailedFormat.replace("%1\$s", why)

    companion object {
        @Composable
        fun remember() = PortalTexts(
            expired = stringResource(Res.string.pt4_code_expired),
            signInFailed = stringResource(Res.string.pt4_sign_in_failed),
            chargePending = stringResource(Res.string.pt4_charge_pending),
            chargeSettled = stringResource(Res.string.pt4_charge_settled),
            chargeFailedFormat = stringResource(Res.string.pt4_charge_failed, "%1\$s"),
            unsupported = stringResource(Res.string.pt4_unsupported),
            stepUpNotGranted = stringResource(Res.string.pt4_step_up_refused),
        )
    }
}

/** The page as drawn, apart from its reads, so snapshots can draw it from sample data. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PortalView(
    account: GatewayAccountLoad,
    cloud: CloudLoad,
    gatewaySignIn: OAuthStart?,
    busy: Boolean,
    chargeNote: String?,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onGatewaySignIn: () -> Unit,
    onOpen: (String) -> Unit,
    onTopUp: (BillingState) -> Unit,
    onAutoRefill: (BillingState) -> Unit,
    onConnectors: () -> Unit,
    onSwitchAccount: () -> Unit,
    onDelete: (BillingState?, SubscriptionState?) -> Unit,
    onCloudSignIn: () -> Unit,
    onCloudSignOut: () -> Unit,
    onPickOrg: (String) -> Unit,
    onConnectAgent: (CloudAgent) -> Unit,
) {
    AdminScaffold(stringResource(Res.string.pt4_title), onBack, loading = account is GatewayAccountLoad.Loading || busy, onRefresh = onRefresh) {
        AdminHint(stringResource(Res.string.pt4_intro))
        Section(stringResource(Res.string.pt4_account_section)) {
            when (account) {
                GatewayAccountLoad.Loading -> AdminValueRow(stringResource(Res.string.pt4_account_section), stringResource(Res.string.pt4_reading))
                GatewayAccountLoad.NotConnected -> AdminValueRow(stringResource(Res.string.pt4_account_section), stringResource(Res.string.pt4_not_connected))
                GatewayAccountLoad.Unsupported -> AdminValueRow(stringResource(Res.string.pt4_account_section), stringResource(Res.string.pt4_unsupported))
                is GatewayAccountLoad.Failed -> AdminValueRow(stringResource(Res.string.pt4_account_section), account.why.ifBlank { stringResource(Res.string.pt4_sign_in_failed) }, valueColor = Theme[colors][danger])
                is GatewayAccountLoad.Ready -> if (!account.signedIn) {
                    GatewaySignedOut(gatewaySignIn, onGatewaySignIn, onOpen)
                } else {
                    AccountRows(account, chargeNote, onTopUp, onAutoRefill, onConnectors, onSwitchAccount, onDelete)
                }
            }
        }
        Section(stringResource(Res.string.pt4_cloud_section)) {
            CloudRows(cloud, onCloudSignIn, onCloudSignOut, onPickOrg, onConnectAgent, onOpen)
        }
    }
}

@Composable
private fun ColumnScope.GatewaySignedOut(started: OAuthStart?, onSignIn: () -> Unit, onOpen: (String) -> Unit) {
    AdminItemRow(stringResource(Res.string.pt4_gateway_signed_out), stringResource(Res.string.pt4_gateway_signed_out_detail), icon = Lucide.UserRound)
    if (started != null) {
        CodeBlock(started.userCode, started.verificationUrl ?: started.authUrl, onOpen)
    } else {
        Buttons { Button(stringResource(Res.string.pt4_gateway_sign_in), onClick = onSignIn, variant = ButtonVariant.Primary, size = ButtonSize.Small, leadingIcon = Lucide.LogIn) }
    }
}

@Composable
private fun ColumnScope.AccountRows(
    account: GatewayAccountLoad.Ready,
    chargeNote: String?,
    onTopUp: (BillingState) -> Unit,
    onAutoRefill: (BillingState) -> Unit,
    onConnectors: () -> Unit,
    onSwitchAccount: () -> Unit,
    onDelete: (BillingState?, SubscriptionState?) -> Unit,
) {
    val billing = account.billing
    val plan = account.plan
    val org = listOfNotNull(billing?.orgName ?: plan?.orgName, (billing?.role ?: plan?.role)?.lowercase()).joinToString(" · ")
    if (org.isNotBlank()) AdminValueRow(stringResource(Res.string.pt4_org), org)
    val tier = plan?.current?.tierName ?: plan?.usage?.planName ?: if (billing?.freeTier == true) stringResource(Res.string.pt4_free_tier) else null
    if (tier != null) {
        Divider()
        AdminValueRow(stringResource(Res.string.pt4_plan), listOfNotNull(tier, plan?.current?.monthlyCredits?.let { stringResource(Res.string.pt4_monthly_credits, it) }).joinToString(" · "))
    }
    val credits = plan?.current?.creditsRemaining ?: plan?.usage?.totalSpendable
    if (credits != null) {
        Divider()
        AdminValueRow(stringResource(Res.string.pt4_credits_left), listOfNotNull(credits, plan?.usage?.renewsDisplay?.let { stringResource(Res.string.pt4_renews, it) }).joinToString(" · "))
    }
    plan?.current?.pendingDowngrade?.let { Divider(); AdminValueRow(stringResource(Res.string.pt4_plan_change), it) }
    val ending = plan?.current?.takeIf { it.cancelAtPeriodEnd }?.cancellationDisplay
    if (ending != null) {
        Divider()
        AdminValueRow(stringResource(Res.string.pt4_plan_ends), ending)
    }
    billing?.freeTierModel?.let { Divider(); AdminValueRow(stringResource(Res.string.pt4_included_model), it) }
    if (billing != null && !billing.freeTier) {
        Divider()
        AdminValueRow(stringResource(Res.string.pt4_balance), billing.balanceDisplay ?: "—")
        cardLine(billing)?.let { Divider(); AdminValueRow(stringResource(Res.string.pt4_payment), it) }
        Divider()
        val auto = billing.autoReload
        AdminValueRow(
            stringResource(Res.string.pt4_auto_refill),
            if (auto?.enabled == true) stringResource(Res.string.pt4_auto_refill_on, auto.thresholdDisplay, auto.reloadToDisplay) else stringResource(Res.string.pt4_auto_refill_off),
        )
        billing.monthlyCap?.let { Divider(); AdminValueRow(stringResource(Res.string.pt4_monthly_cap), "${it.spentDisplay} / ${it.limitDisplay}") }
    }
    chargeNote?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][accentText], modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) }
    Buttons {
        if (billing != null && !billing.freeTier && billing.canCharge != false && billing.chargePresets.isNotEmpty()) {
            Button(stringResource(Res.string.pt4_top_up), onClick = { onTopUp(billing) }, variant = ButtonVariant.Secondary, size = ButtonSize.Small, leadingIcon = Lucide.Coins)
        }
        if (billing != null && !billing.freeTier && billing.isAdmin != false) {
            Button(stringResource(Res.string.pt4_auto_refill), onClick = { onAutoRefill(billing) }, variant = ButtonVariant.Secondary, size = ButtonSize.Small, leadingIcon = Lucide.Wallet)
        }
        Button(stringResource(Res.string.pt4_connectors), onClick = onConnectors, variant = ButtonVariant.Secondary, size = ButtonSize.Small, leadingIcon = Lucide.Plug)
    }
    Divider()
    ActionRow(stringResource(Res.string.pt4_switch_account), Lucide.RefreshCw, onSwitchAccount)
    Divider()
    ActionRow(stringResource(Res.string.pt4_delete_account), Lucide.Trash2) { onDelete(billing, plan) }
}

@Composable
private fun ColumnScope.CloudRows(
    cloud: CloudLoad,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onPickOrg: (String) -> Unit,
    onConnect: (CloudAgent) -> Unit,
    onOpen: (String) -> Unit,
) {
    when (cloud) {
        CloudLoad.SignedOut -> {
            AdminItemRow(stringResource(Res.string.pt4_cloud_signed_out), stringResource(Res.string.pt4_cloud_signed_out_detail), icon = Lucide.Info)
            Buttons { Button(stringResource(Res.string.pt4_cloud_sign_in), onClick = onSignIn, variant = ButtonVariant.Primary, size = ButtonSize.Small, leadingIcon = Lucide.LogIn) }
        }
        is CloudLoad.Waiting -> CodeBlock(cloud.code.userCode, cloud.code.verificationUriComplete, onOpen)
        CloudLoad.Loading -> AdminValueRow(stringResource(Res.string.pt4_cloud_section), stringResource(Res.string.pt4_reading))
        is CloudLoad.Failed -> {
            AdminValueRow(stringResource(Res.string.pt4_cloud_section), cloud.why.ifBlank { stringResource(Res.string.pt4_sign_in_failed) }, valueColor = Theme[colors][danger])
            Buttons { Button(stringResource(Res.string.pt4_cloud_sign_in), onClick = onSignIn, variant = ButtonVariant.Secondary, size = ButtonSize.Small, leadingIcon = Lucide.LogIn) }
        }
        is CloudLoad.Ready -> when (val agents = cloud.agents) {
            CloudAgents.SignInAgain -> {
                AdminItemRow(stringResource(Res.string.pt4_cloud_again), null, icon = Lucide.Info)
                Buttons { Button(stringResource(Res.string.pt4_cloud_sign_in), onClick = onSignIn, variant = ButtonVariant.Primary, size = ButtonSize.Small, leadingIcon = Lucide.LogIn) }
            }
            is CloudAgents.Failed -> AdminValueRow(stringResource(Res.string.pt4_cloud_section), agents.why, valueColor = Theme[colors][danger])
            is CloudAgents.PickOrg -> {
                AdminHint(stringResource(Res.string.pt4_cloud_pick_org))
                agents.orgs.forEachIndexed { i, org ->
                    if (i > 0) Divider()
                    AdminItemRow(org.name, org.role.lowercase()) {
                        Button(stringResource(Res.string.pt4_cloud_choose), onClick = { onPickOrg(org.slug ?: org.id) }, variant = ButtonVariant.Secondary, size = ButtonSize.Small)
                        PillEnd()
                    }
                }
            }
            is CloudAgents.Listed -> {
                if (agents.agents.isEmpty()) AdminValueRow(stringResource(Res.string.pt4_cloud_section), stringResource(Res.string.pt4_cloud_none))
                agents.agents.forEachIndexed { i, agent ->
                    if (i > 0) Divider()
                    AdminItemRow(
                        agent.name,
                        if (agent.connectable) agent.dashboardUrl!!.removePrefix("https://") else stringResource(Res.string.pt4_cloud_provisioning),
                        extra = agent.status.lowercase(),
                    ) {
                        if (agent.connectable) {
                            Button(stringResource(Res.string.pt4_cloud_connect), onClick = { onConnect(agent) }, variant = ButtonVariant.Secondary, size = ButtonSize.Small)
                            PillEnd()
                        }
                    }
                }
            }
        }
    }
    if (cloud is CloudLoad.Ready || cloud is CloudLoad.Failed) {
        Divider()
        ActionRow(stringResource(Res.string.pt4_cloud_sign_out), Lucide.LogOut, onSignOut)
    }
}

/** A device sign-in's code, big enough to read off and type, with its page. */
@Composable
private fun ColumnScope.CodeBlock(userCode: String?, url: String?, onOpen: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(Res.string.pt4_code_hint), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
        if (!userCode.isNullOrBlank()) {
            Text(userCode, style = Theme[typography][code].copy(fontWeight = FontWeight.SemiBold, fontSize = 22.sp), color = Theme[colors][text])
        }
        if (!url.isNullOrBlank() && url.startsWith("https://")) {
            Button(stringResource(Res.string.pt4_open_sign_in), onClick = { onOpen(url) }, variant = ButtonVariant.Secondary, size = ButtonSize.Small, leadingIcon = Lucide.ExternalLink)
        }
        Text(stringResource(Res.string.pt4_code_waiting), style = Theme[typography][caption], color = Theme[colors][textTertiary])
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Buttons(content: @Composable RowScope.() -> Unit) {
    FlowRow(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        content()
    }
}
