package dev.hermeskotlin.ui.reach

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.network.GatewayFailure
import dev.hermeskotlin.core.reach.LocalNetworkAccess
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Dialog
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * Asks for Android 17's local-network permission at the moment the app first needs the local network: a short
 * explanation, then the system's own prompt. A refusal says what no longer works and leads to the app's settings.
 * Nothing is asked where the platform doesn't enforce it (Android 16 and older, an app targeting below 37, the
 * desktop), nor for a host that isn't local.
 */
object ReachLocalNetworkPrompt {

    /** One question on screen: [host] is what needs it (null for a search of the network). */
    class Ask internal constructor(val host: String?) {
        internal val answer = CompletableDeferred<Boolean>()
    }

    private val _asking = MutableStateFlow<Ask?>(null)
    val asking: StateFlow<Ask?> = _asking.asStateFlow()

    private val _refused = MutableStateFlow<Refusal?>(null)

    /** The last refusal, until the user closes its message. */
    val refused: StateFlow<Refusal?> = _refused.asStateFlow()

    class Refusal(val host: String?)

    /** Whether a gateway at [host] (the network itself for null) can't be reached until the user allows it. */
    suspend fun needed(host: String?): Boolean {
        val access = access() ?: return false
        if (!access.enforced || access.granted()) return false
        return host == null || access.isLocal(host)
    }

    /**
     * Makes sure the app may reach [host] (null: the local network as a whole), asking when it may not. True when it
     * may; false when the user said no (their message is then shown).
     */
    suspend fun ensure(host: String?): Boolean {
        if (!needed(host)) return true
        // One question at a time: a second caller waits on the same answer.
        val ask = _asking.value ?: Ask(host).also { _asking.value = it }
        return ask.answer.await()
    }

    /** The user answered [ask] (the system's prompt, or Not now). */
    fun answer(ask: Ask, granted: Boolean) {
        if (_asking.value === ask) _asking.value = null
        if (!granted) _refused.value = Refusal(ask.host)
        ask.answer.complete(granted)
    }

    fun closeRefusal() {
        _refused.value = null
    }

    private fun access(): LocalNetworkAccess? =
        runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<LocalNetworkAccess>() }.getOrNull()
}

/** Shows the system's prompt for the local-network permission and says whether it was granted; null where there's none. */
@Composable
internal expect fun rememberReachLocalNetworkRequest(): ((onResult: (Boolean) -> Unit) -> Unit)?

/** Opens this app's page in the system settings (its permissions and battery are one tap in); null on the desktop. */
@Composable
internal expect fun rememberReachAppSettings(): (() -> Unit)?

/**
 * The explanation before the system's prompt, and the message after a refusal. Drawn once over the whole app
 * (ReachOverlay), so any screen can ask with [ReachLocalNetworkPrompt.ensure].
 */
@Composable
internal fun ReachLocalNetworkDialogs() {
    val ask by ReachLocalNetworkPrompt.asking.collectAsState()
    val refused by ReachLocalNetworkPrompt.refused.collectAsState()
    val request = rememberReachLocalNetworkRequest()
    val openSettings = rememberReachAppSettings()
    val current = ask
    Dialog(
        visible = current != null,
        onDismissRequest = { current?.let { ReachLocalNetworkPrompt.answer(it, false) } },
        title = stringResource(Res.string.reach_lnp_title),
        message = current?.host?.let { stringResource(Res.string.reach_lnp_explain_host, it) }
            ?: stringResource(Res.string.reach_lnp_explain_search),
        actions = {
            Button(
                stringResource(Res.string.reach_not_now),
                onClick = { current?.let { ReachLocalNetworkPrompt.answer(it, false) } },
                variant = ButtonVariant.Ghost,
                size = ButtonSize.Small,
            )
            Button(
                stringResource(Res.string.reach_continue),
                onClick = {
                    val asked = current ?: return@Button
                    if (request == null) ReachLocalNetworkPrompt.answer(asked, true)
                    else request { granted -> ReachLocalNetworkPrompt.answer(asked, granted) }
                },
                size = ButtonSize.Small,
            )
        },
    )
    val refusal = refused
    Dialog(
        visible = refusal != null && current == null,
        onDismissRequest = ReachLocalNetworkPrompt::closeRefusal,
        title = stringResource(Res.string.reach_lnp_refused_title),
        message = refusal?.host?.let { stringResource(Res.string.reach_lnp_refused_host, it) }
            ?: stringResource(Res.string.reach_lnp_refused_search),
        actions = {
            Button(stringResource(Res.string.reach_close), onClick = ReachLocalNetworkPrompt::closeRefusal, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            if (openSettings != null) {
                Button(
                    stringResource(Res.string.reach_open_settings),
                    onClick = {
                        ReachLocalNetworkPrompt.closeRefusal()
                        openSettings()
                    },
                    size = ButtonSize.Small,
                )
            }
        },
    )
}

/**
 * The saved gateway's connection stopped because the local network isn't allowed (GatewayConnection refuses at
 * once rather than time out): ask, once per launch, and connect again when it's allowed. The first time the app
 * needs the local network after an update to Android 17 rules is exactly this.
 */
@Composable
internal fun ReachAskOnBlockedConnection() {
    val koin = remember { runCatching { KoinPlatform.getKoinOrNull() }.getOrNull() }
    val connection = remember(koin) { koin?.getOrNull<GatewayConnection>() } ?: return
    val gateways = remember(koin) { koin?.getOrNull<GatewayRepository>() } ?: return
    val state by connection.state.collectAsState()
    val blocked = (state as? ConnectionState.Failed)?.failure == GatewayFailure.LocalNetworkBlocked
    LaunchedEffect(blocked) {
        if (!blocked || ReachLaunchMemory.askedOnConnect) return@LaunchedEffect
        ReachLaunchMemory.askedOnConnect = true
        val host = gateways.current()?.gatewayUrl?.host
        if (ReachLocalNetworkPrompt.ensure(host)) connection.retry()
    }
    // Connected at the public address while at home, because the home-network address was held back: ask once, and
    // move to the home address when it's allowed (the connection picks its address again).
    val connected = state as? ConnectionState.Connected
    val atPublic = connected != null && connected.reachedAt == connected.gateway
    LaunchedEffect(atPublic) {
        if (!atPublic || ReachLaunchMemory.askedForHome) return@LaunchedEffect
        val saved = gateways.current() ?: return@LaunchedEffect
        val home = saved.localGatewayUrl ?: return@LaunchedEffect
        val local = koin?.getOrNull<dev.hermeskotlin.core.gateway.LocalNetwork>() ?: return@LaunchedEffect
        if (!local.onLocalNetwork() || !ReachLocalNetworkPrompt.needed(home.host)) return@LaunchedEffect
        ReachLaunchMemory.askedForHome = true
        if (ReachLocalNetworkPrompt.ensure(home.host)) connection.restartOnNetworkChange()
    }
}

/** What this launch already did by itself, so it isn't done again until the app starts over. */
internal object ReachLaunchMemory {
    var askedOnConnect = false
    var askedForHome = false
}

/** Asks for the local network for [host], then connects the live connection again when it's allowed (a button's tap). */
internal suspend fun reachAllowAndRetry(host: String?) {
    if (!ReachLocalNetworkPrompt.ensure(host)) return
    runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<GatewayConnection>() }.getOrNull()?.retry()
}
