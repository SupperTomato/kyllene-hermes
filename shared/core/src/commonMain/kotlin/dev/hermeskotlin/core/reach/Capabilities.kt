package dev.hermeskotlin.core.reach

import dev.hermeskotlin.core.gateway.GatewayStatus
import dev.hermeskotlin.core.gateway.HermesVersion
import dev.hermeskotlin.core.push.PushApi
import dev.hermeskotlin.core.push.PushPluginReply
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/** How far a feature works on this connection. */
enum class ReachCapabilityState { Available, Limited, Unavailable, Unknown }

/** The client features the capability page lists, each worked out from what the gateway says about itself. */
enum class ReachFeature {
    LiveChat, HermesVersion, AgentRunning, Keepalive, LiveLists, SharedStop, PasswordSignIn, BrowserSignIn,
    SessionTokenSignIn, PushPlugin, PhoneTools, Inbox, Magpie, Suggestions, ReplyTimings,
}

/** Why a feature is in its state, in words the page picks by this. */
enum class ReachReason {
    Works, NotConnected, OlderThanTested, NewerOrTested, VersionUnknown, AgentStopped, NotOffered, NotSignInMethod,
    PluginMissing, PluginTooOld, CouldNotCheck,
}

data class ReachCapability(val feature: ReachFeature, val state: ReachCapabilityState, val reason: ReachReason, val detail: String? = null)

/**
 * What works on this connection and why not, from the gateway's own words: `/api/status` ([status]), the
 * `gateway.ready` handshake ([ready], null while not connected), its dashboard plugins ([plugins], null when they
 * couldn't be listed) and the herald-push plugin's `info` ([push]; [pushChecked] false when it couldn't be asked).
 * Only read-only answers go in; nothing here changes the gateway.
 */
fun reachCapabilities(
    status: GatewayStatus?,
    ready: JsonObject?,
    plugins: List<String>?,
    push: PushPluginReply?,
    pushChecked: Boolean,
): List<ReachCapability> {
    val out = mutableListOf<ReachCapability>()
    fun add(feature: ReachFeature, state: ReachCapabilityState, reason: ReachReason, detail: String? = null) {
        out += ReachCapability(feature, state, reason, detail)
    }
    fun readyFlag(key: String): Boolean? = (ready?.get(key) as? JsonPrimitive)?.booleanOrNull
    val connected = ready != null

    add(ReachFeature.LiveChat, if (connected) ReachCapabilityState.Available else ReachCapabilityState.Unavailable, if (connected) ReachReason.Works else ReachReason.NotConnected)

    val version = status?.version
    when {
        version == null -> add(ReachFeature.HermesVersion, ReachCapabilityState.Unknown, ReachReason.VersionUnknown)
        HermesVersion.isUnsupported(version) -> add(ReachFeature.HermesVersion, ReachCapabilityState.Limited, ReachReason.OlderThanTested, version)
        else -> add(ReachFeature.HermesVersion, ReachCapabilityState.Available, ReachReason.NewerOrTested, version)
    }

    when {
        status == null -> add(ReachFeature.AgentRunning, ReachCapabilityState.Unknown, ReachReason.CouldNotCheck)
        status.gatewayRunning -> add(ReachFeature.AgentRunning, ReachCapabilityState.Available, ReachReason.Works, status.gatewayState)
        else -> add(ReachFeature.AgentRunning, ReachCapabilityState.Unavailable, ReachReason.AgentStopped, status.gatewayState)
    }

    fun handshake(feature: ReachFeature, key: String) = when {
        !connected -> add(feature, ReachCapabilityState.Unknown, ReachReason.NotConnected)
        readyFlag(key) == true -> add(feature, ReachCapabilityState.Available, ReachReason.Works)
        else -> add(feature, ReachCapabilityState.Unavailable, ReachReason.NotOffered)
    }
    handshake(ReachFeature.Keepalive, "heartbeat")
    handshake(ReachFeature.LiveLists, "change_events")
    handshake(ReachFeature.SharedStop, "session_authority")

    fun signIn(feature: ReachFeature, offered: Boolean?) = when (offered) {
        null -> add(feature, ReachCapabilityState.Unknown, ReachReason.CouldNotCheck)
        true -> add(feature, ReachCapabilityState.Available, ReachReason.Works)
        false -> add(feature, ReachCapabilityState.Unavailable, ReachReason.NotSignInMethod)
    }
    if (status?.authRequired != false) {
        signIn(ReachFeature.PasswordSignIn, status?.supportsPasswordLogin)
        signIn(ReachFeature.BrowserSignIn, status?.supportsNativeSignIn)
        signIn(ReachFeature.SessionTokenSignIn, status?.supportsSessionToken)
    }

    // herald-push carries Notifications anywhere, the phone tools and the Inbox, each from its own version.
    fun pushFeature(feature: ReachFeature, minimum: String) = when {
        !pushChecked -> add(feature, ReachCapabilityState.Unknown, if (connected) ReachReason.CouldNotCheck else ReachReason.NotConnected)
        push == null -> add(feature, ReachCapabilityState.Unavailable, ReachReason.PluginMissing)
        !push.versionAtLeast(minimum) -> add(feature, ReachCapabilityState.Limited, ReachReason.PluginTooOld, push.version)
        else -> add(feature, ReachCapabilityState.Available, ReachReason.Works, push.version)
    }
    pushFeature(ReachFeature.PushPlugin, PushApi.MIN_PLUGIN_VERSION)
    pushFeature(ReachFeature.PhoneTools, PushApi.MIN_PHONE_PLUGIN_VERSION)
    pushFeature(ReachFeature.Inbox, INBOX_PLUGIN_VERSION)

    fun dashboardPlugin(feature: ReachFeature, name: String) = when {
        plugins == null -> add(feature, ReachCapabilityState.Unknown, ReachReason.CouldNotCheck)
        name in plugins -> add(feature, ReachCapabilityState.Available, ReachReason.Works)
        else -> add(feature, ReachCapabilityState.Unavailable, ReachReason.PluginMissing)
    }
    dashboardPlugin(ReachFeature.Magpie, "magpie-stats")
    dashboardPlugin(ReachFeature.Suggestions, "next-prompt")
    dashboardPlugin(ReachFeature.ReplyTimings, "turn-stats")
    return out
}

/** The herald-push version the Inbox needs (InboxApi.MIN_PLUGIN_VERSION). */
private val INBOX_PLUGIN_VERSION: String get() = dev.hermeskotlin.core.inbox.InboxApi.MIN_PLUGIN_VERSION
