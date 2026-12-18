package dev.hermeskotlin.core.portal4

import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.rpc.GatewayEvent
import dev.hermeskotlin.core.rpc.RpcException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

// ---- Wire shapes, as tui_gateway/contracts/billing_delegation_pets.py and connectors.py declare them ----

@Serializable
data class BillingCard(val brand: String = "", val last4: String = "", val masked: String = "", val display: String? = null)

@Serializable
data class BillingPaymentMethod(val kind: String = "unknown", val brand: String? = null, val last4: String? = null, val wallet: String? = null)

@Serializable
data class BillingMonthlyCap(@SerialName("limit_display") val limitDisplay: String = "", @SerialName("spent_display") val spentDisplay: String = "")

@Serializable
data class BillingAutoReload(
    val enabled: Boolean = false,
    @SerialName("threshold_usd") val thresholdUsd: String? = null,
    @SerialName("threshold_display") val thresholdDisplay: String = "",
    @SerialName("reload_to_usd") val reloadToUsd: String? = null,
    @SerialName("reload_to_display") val reloadToDisplay: String = "",
)

/** `billing.state`: the Nous account the gateway is signed in to, money as the Portal's own strings. */
@Serializable
data class BillingState(
    val ok: Boolean = false,
    @SerialName("logged_in") val loggedIn: Boolean = false,
    @SerialName("free_tier_account") val freeTier: Boolean = false,
    @SerialName("free_tier_model") val freeTierModel: String? = null,
    @SerialName("org_name") val orgName: String? = null,
    val role: String? = null,
    @SerialName("is_admin") val isAdmin: Boolean? = null,
    @SerialName("can_charge") val canCharge: Boolean? = null,
    @SerialName("balance_display") val balanceDisplay: String? = null,
    @SerialName("charge_presets") val chargePresets: List<String> = emptyList(),
    @SerialName("charge_presets_display") val chargePresetsDisplay: List<String> = emptyList(),
    @SerialName("min_usd") val minUsd: String? = null,
    @SerialName("max_usd") val maxUsd: String? = null,
    val card: BillingCard? = null,
    @SerialName("payment_method") val paymentMethod: BillingPaymentMethod? = null,
    @SerialName("monthly_cap") val monthlyCap: BillingMonthlyCap? = null,
    @SerialName("auto_reload") val autoReload: BillingAutoReload? = null,
    @SerialName("portal_url") val portalUrl: String? = null,
    val error: String? = null,
)

@Serializable
data class SubscriptionCurrent(
    @SerialName("tier_name") val tierName: String? = null,
    @SerialName("monthly_credits") val monthlyCredits: String? = null,
    @SerialName("credits_remaining") val creditsRemaining: String? = null,
    @SerialName("cycle_ends_at") val cycleEndsAt: String? = null,
    @SerialName("pending_downgrade_display") val pendingDowngrade: String? = null,
    @SerialName("cancel_at_period_end") val cancelAtPeriodEnd: Boolean = false,
    @SerialName("cancellation_effective_display") val cancellationDisplay: String? = null,
)

@Serializable
data class SubscriptionTier(
    @SerialName("tier_id") val id: String = "",
    val name: String = "",
    @SerialName("dollars_per_month_display") val priceDisplay: String = "",
    @SerialName("monthly_credits") val monthlyCredits: String? = null,
    @SerialName("is_current") val current: Boolean = false,
)

@Serializable
data class UsageModelWire(
    val available: Boolean = false,
    @SerialName("plan_name") val planName: String? = null,
    @SerialName("renews_display") val renewsDisplay: String? = null,
    @SerialName("total_spendable_display") val totalSpendable: String? = null,
)

/** `subscription.state`: the plan, its credits and the tiers on offer. */
@Serializable
data class SubscriptionState(
    val ok: Boolean = false,
    @SerialName("logged_in") val loggedIn: Boolean = false,
    @SerialName("paid_plan") val paidPlan: Boolean? = null,
    @SerialName("org_name") val orgName: String? = null,
    val role: String? = null,
    val current: SubscriptionCurrent? = null,
    val tiers: List<SubscriptionTier> = emptyList(),
    val usage: UsageModelWire? = null,
    @SerialName("portal_url") val portalUrl: String? = null,
    val error: String? = null,
)

/** A billing write's envelope: `ok`, or a typed `error` (`insufficient_scope` asks for the step-up). */
@Serializable
data class BillingResult(
    val ok: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    @SerialName("portal_url") val portalUrl: String? = null,
    @SerialName("charge_id") val chargeId: String? = null,
    @SerialName("idempotency_key") val idempotencyKey: String? = null,
    val status: String? = null,
    @SerialName("settled_at") val settledAt: String? = null,
    val reason: String? = null,
    val granted: Boolean? = null,
) {
    val needsStepUp: Boolean get() = error == "insufficient_scope" || error == "scope_required" || error == "billing_scope_required"
}

/** The URL and code the gateway's billing step-up asks the user to approve (`billing.step_up.verification`). */
data class StepUpCode(val url: String, val code: String)

@Serializable
data class ConnectorCatalogRow(val slug: String = "", val name: String = "", val description: String = "", val category: String = "")

@Serializable
data class ConnectorAccount(
    @SerialName("connection_id") val connectionId: String = "",
    val connector: String = "",
    val status: String = "",
    @SerialName("status_reason") val statusReason: String? = null,
    val label: String = "",
    val alias: String? = null,
    val active: Boolean = false,
    val disabled: Boolean = false,
)

@Serializable
data class ConnectorRow(
    val connector: String = "",
    val enabled: Boolean = false,
    val connected: Boolean = false,
    @SerialName("connection_status") val connectionStatus: String? = null,
    @SerialName("gateway_disabled_tools") val disabledTools: List<String> = emptyList(),
)

@Serializable
data class ConnectorTool(val slug: String = "", val name: String = "", val description: String = "")

@Serializable
data class ConnectOperationTarget(val name: String = "", val state: String = "", @SerialName("connect_url") val connectUrl: String? = null, val detail: String? = null)

@Serializable
data class ConnectOperation(@SerialName("op_id") val opId: String = "", val settled: Boolean = false, val targets: List<ConnectOperationTarget> = emptyList())

/** A gateway call's outcome: its answer, a gateway without the method, or a refusal with its reason. */
sealed interface PortalRpc<out T> {
    data class Ok<T>(val value: T) : PortalRpc<T>
    data object Unsupported : PortalRpc<Nothing>
    data object NotConnected : PortalRpc<Nothing>
    /** [reason] is the gateway's own code, e.g. `NEEDS_NOUS_AUTH`. */
    data class Refused(val reason: String?, val message: String) : PortalRpc<Nothing>
}

/**
 * The Nous account pages over the gateway's own Portal calls (Hermes Desktop's billing and connectors RPCs:
 * `billing.*`, `subscription.state`, `connectors.*`), so the money and the hosted connectors belong to the Nous
 * account the gateway is signed in to, the one its models and connectors use. Every call is a tap or a page being
 * open; nothing here runs on its own. The source app read the same RPCs (hermes-android's BillingScreen, MIT;
 * hermes-conduit's HostedApps, MIT).
 */
class PortalGatewayApi(private val connection: GatewayConnection) {

    private val connected: ConnectionState.Connected? get() = connection.state.value as? ConnectionState.Connected

    suspend fun billingState() = call("billing.state", BillingState.serializer())

    suspend fun subscriptionState() = call("subscription.state", SubscriptionState.serializer())

    /** A one-off top-up of [amountUsd] (one of the Portal's presets); [idempotencyKey] is reused on a retry. */
    suspend fun charge(amountUsd: String, idempotencyKey: String) = call("billing.charge", BillingResult.serializer()) {
        put("amount_usd", amountUsd)
        put("idempotency_key", idempotencyKey)
    }

    suspend fun chargeStatus(chargeId: String) = call("billing.charge_status", BillingResult.serializer()) { put("charge_id", chargeId) }

    suspend fun autoReload(enabled: Boolean, thresholdUsd: String?, topUpUsd: String?) = call("billing.auto_reload", BillingResult.serializer()) {
        put("enabled", enabled)
        thresholdUsd?.let { put("threshold", it) }
        topUpUsd?.let { put("top_up_amount", it) }
    }

    /** The billing device check (`billing:manage`): the URL and code come as a `billing.step_up.verification` event. */
    suspend fun stepUp() = call("billing.step_up", BillingResult.serializer(), timeoutMs = 600_000)

    /** The step-up's URL and code as the gateway sends them, while the step-up page listens. */
    fun stepUpCodes(): Flow<StepUpCode> {
        val client = connected?.client ?: return emptyFlow()
        return client.events.filter { it.type == "billing.step_up.verification" }.mapNotNull { stepUpCode(it) }
    }

    suspend fun catalog() = callList("connectors.catalog", "connectors", ConnectorCatalogRow.serializer())

    suspend fun accounts() = callList("connectors.accounts", "accounts", ConnectorAccount.serializer())

    suspend fun connectors() = callList("connectors.list", "connectors", ConnectorRow.serializer()) { putJsonObject("owner") { put("type", "account") } }

    /** Starts the hosted sign-in for [slug]: the operation carries the page to open in the browser. */
    suspend fun connect(slug: String) = call("connectors.connect", ConnectOperation.serializer()) {
        putJsonObject("owner") { put("type", "account") }
        put("connectors", buildJsonArray { add(JsonPrimitive(slug)) })
    }

    suspend fun operationStatus(opId: String) = call("connectors.operation.status", ConnectOperation.serializer()) { put("op_id", opId) }

    suspend fun rename(connectionId: String, alias: String) = call("connectors.accounts.rename", ConnectorAccount.serializer()) {
        put("connection_id", connectionId)
        put("alias", alias)
    }

    suspend fun remove(connectionId: String) = call("connectors.accounts.remove", JsonObject.serializer()) { put("connection_id", connectionId) }

    suspend fun tools(slug: String) = callList("connectors.tools", "tools", ConnectorTool.serializer()) { put("slug", slug) }

    /** The policy's current revision (a write must name it) and the tools switched off per connector. */
    suspend fun policy(): PortalRpc<ConnectorPolicy> = when (val raw = raw("connectors.policy.get")) {
        is PortalRpc.Ok -> PortalRpc.Ok(ConnectorPolicy.parse(raw.value))
        is PortalRpc.Refused -> raw
        PortalRpc.Unsupported -> PortalRpc.Unsupported
        PortalRpc.NotConnected -> PortalRpc.NotConnected
    }

    /** Switches [connector]'s [disabledTools] off (all others on), against [revision]. */
    suspend fun setDisabledTools(connector: String, disabledTools: List<String>, revision: String) = raw("connectors.policy.set") {
        putJsonObject("change") {
            put("type", "tools")
            put("connector", connector)
            put("disabled_tools", buildJsonArray { disabledTools.forEach { add(JsonPrimitive(it)) } })
        }
        put("expected_revision", revision)
    }

    private suspend fun <T> call(method: String, serializer: KSerializer<T>, timeoutMs: Long = 30_000, params: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {}): PortalRpc<T> =
        when (val raw = raw(method, timeoutMs, params)) {
            is PortalRpc.Ok -> runCatching { PortalRpc.Ok(HermesJson.decodeFromJsonElement(serializer, raw.value)) }
                .getOrElse { PortalRpc.Refused(null, it.message ?: "unreadable answer") }
            is PortalRpc.Refused -> raw
            PortalRpc.Unsupported -> PortalRpc.Unsupported
            PortalRpc.NotConnected -> PortalRpc.NotConnected
        }

    private suspend fun <T> callList(method: String, key: String, serializer: KSerializer<T>, params: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {}): PortalRpc<List<T>> =
        when (val raw = raw(method, 30_000, params)) {
            is PortalRpc.Ok -> PortalRpc.Ok(((raw.value as? JsonObject)?.get(key) as? JsonArray).orEmpty().mapNotNull { runCatching { HermesJson.decodeFromJsonElement(serializer, it) }.getOrNull() })
            is PortalRpc.Refused -> raw
            PortalRpc.Unsupported -> PortalRpc.Unsupported
            PortalRpc.NotConnected -> PortalRpc.NotConnected
        }

    private suspend fun raw(method: String, timeoutMs: Long = 30_000, params: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {}): PortalRpc<JsonElement> {
        val client = connected?.client ?: return PortalRpc.NotConnected
        return try {
            PortalRpc.Ok(client.request(method, buildJsonObject(params), timeoutMs))
        } catch (e: CancellationException) {
            throw e
        } catch (e: RpcException) {
            if (e.code == METHOD_NOT_FOUND) PortalRpc.Unsupported else PortalRpc.Refused(e.reason, e.message)
        } catch (e: Exception) {
            PortalRpc.Refused(null, e.message ?: "")
        }
    }

    companion object {
        private const val METHOD_NOT_FOUND = -32601

        fun stepUpCode(event: GatewayEvent): StepUpCode? {
            val payload = event.payload as? JsonObject ?: return null
            val url = (payload["verification_url"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.startsWith("https://") } ?: return null
            val code = (payload["user_code"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            return StepUpCode(url, code)
        }
    }
}

/** `connectors.policy.get`: the effective policy's revision and the tools switched off, per connector. */
data class ConnectorPolicy(val revision: String, val mode: String, val disabledTools: Map<String, List<String>>) {
    companion object {
        fun parse(result: JsonElement): ConnectorPolicy {
            val effective = (result as? JsonObject)?.get("effective") as? JsonObject
            fun str(key: String) = (effective?.get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()
            val mode = str("mode")
            val tools = (effective?.get("tools") as? JsonObject).orEmpty().mapValues { (_, v) ->
                (v as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            }
            // In `allow` mode the lists name the tools that are on; only `deny` (and unrestricted) lists what's off.
            return ConnectorPolicy(str("revision"), mode, if (mode == "deny") tools else emptyMap())
        }
    }
}
