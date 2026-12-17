package dev.hermeskotlin.core.magpie

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonTransformingSerializer

// The Routing tab's replies: `/groups` (Magpie's routing groups, what routing saved, member speeds) and `/routing`
// (why Magpie picked the account it did for Hermes's requests today), with the sorting, filtering and grouping the
// tab does on them.

/** `/groups?period=7d|30d|all`: every routing group, the groups Hermes uses, what routing saved and member speeds. */
@Serializable
data class RoutingGroupsReply(
    val period: String = "30d",
    @SerialName("dashboard_url") val dashboardUrl: String = "",
    val scope: RoutingScope = RoutingScope(),
    val hermes: RoutingHermes = RoutingHermes(),
    val savings: RoutingSavings = RoutingSavings(),
    val counts: RoutingCounts = RoutingCounts(),
    /** Provider id to its display name. */
    val names: Map<String, String> = emptyMap(),
    /** A group's `routing` to how that mode picks a member. */
    val routings: Map<String, RoutingMode> = emptyMap(),
    /** A group's `affinity` to how long a chat stays on its account. */
    val stays: Map<String, RoutingStay> = emptyMap(),
    val groups: List<RoutingGroup> = emptyList(),
    val speeds: List<RoutingSpeed> = emptyList(),
) {
    /** The mode [group] routes by, its own id as the label when the reply doesn't describe it. */
    fun modeOf(group: RoutingGroup): RoutingMode =
        routings[group.routing.ifEmpty { "auto" }] ?: RoutingMode(label = group.routing.ifEmpty { "auto" })

    /** How long a chat stays on its account in [group]. */
    fun stayOf(group: RoutingGroup): RoutingStay =
        stays[group.affinity.ifEmpty { "auto" }] ?: RoutingStay(label = group.affinity.ifEmpty { "auto" })

    /** The provider's display name, else its id. */
    fun providerName(provider: String): String = names[provider]?.takeIf { it.isNotBlank() } ?: provider
}

/** Whose request log the Hermes numbers come from, and whether it was cut to the latest [rows]. */
@Serializable
data class RoutingScope(
    val kind: String = "",
    val exact: Boolean = false,
    val rows: Long = 0,
    @SerialName("rows_total") val rowsTotal: Long = 0,
    val capped: Boolean = false,
) {
    /** Hermes's own traffic (with or without its own key), as opposed to another view. */
    val isHermes: Boolean get() = kind == "hermes" || kind == "hermes-before"
}

@Serializable
data class RoutingHermes(
    /** Aliases on Hermes's key that go straight to a model, without a group. */
    val tiers: List<RoutingTier> = emptyList(),
    val subscription: RoutingSubscription = RoutingSubscription(),
    /** Groups Hermes's settings name that Magpie doesn't list. */
    val missing: List<RoutingMissing> = emptyList(),
)

@Serializable
data class RoutingTier(val tier: String = "", val model: String = "")

@Serializable
data class RoutingSubscription(val calls: Long = 0, @SerialName("list_cost") val listCost: Double = 0.0)

@Serializable
data class RoutingMissing(val group: String = "")

/** What the groups' requests cost against each group's priciest member alone. */
@Serializable
data class RoutingSavings(
    val cost: Double = 0.0,
    val alone: Double = 0.0,
    val saved: Double = 0.0,
    val pct: Double = 0.0,
    val calls: Long = 0,
    val unpriced: Long = 0,
    val available: Boolean = false,
    val days: List<RoutingSavingsDay> = emptyList(),
    val top: List<RoutingSavingsTop> = emptyList(),
)

@Serializable
data class RoutingSavingsDay(val day: String = "", val cost: Double = 0.0, val alone: Double = 0.0) {
    /** Saved that day, never below nothing. */
    val saved: Double get() = (alone - cost).coerceAtLeast(0.0)
}

@Serializable
data class RoutingSavingsTop(
    val id: String = "",
    val name: String = "",
    val saved: Double = 0.0,
    val cost: Double = 0.0,
    val alone: Double = 0.0,
    val calls: Long = 0,
    val priciest: String = "",
)

@Serializable
data class RoutingCounts(
    val groups: Int = 0,
    val ready: Int = 0,
    val found: Int = 0,
    /** A mode's label to how many groups (not hidden) route by it. */
    val modes: Map<String, Int> = emptyMap(),
)

@Serializable
data class RoutingMode(
    val label: String = "",
    /** Ranked by a gateway plugin. */
    val plugin: Boolean = false,
    val line: String = "",
    val hint: String = "",
)

@Serializable
data class RoutingStay(val label: String = "", val hint: String = "")

/** One routing group: a model id apps send (`group/<id>`) that Magpie answers from one of its [members]. */
@Serializable
data class RoutingGroup(
    val id: String = "",
    val name: String = "",
    val routing: String = "",
    val affinity: String = "",
    val context: Long = 0,
    val levels: List<String> = emptyList(),
    @Serializable(with = RoutingMembersSerializer::class) val members: List<RoutingMember> = emptyList(),
    /** Hermes's use of the group; null when Hermes neither names nor used it. */
    val hermes: RoutingGroupHermes? = null,
    /** Every app's use of the group in the period. */
    val gateway: RoutingGroupGateway = RoutingGroupGateway(),
    val patterns: Int = 0,
    val ref: String = "",
    val rules: Int = 0,
    val former: List<String> = emptyList(),
    val down: Boolean = false,
    val auto: Boolean = false,
    @SerialName("members_total") val membersTotal: Int = 0,
    val hidden: Boolean = false,
    @SerialName("first_token_s") val firstTokenS: Double = 0.0,
) {
    /** The model id an app sends to use the group. */
    val modelRef: String get() = ref.ifBlank { "group/$id" }
    val roles: List<String> get() = hermes?.roles.orEmpty()
    val namedByHermes: Boolean get() = roles.isNotEmpty()
    val hermesCalls: Long get() = hermes?.calls ?: 0
    val memberCount: Int get() = maxOf(membersTotal, members.size)
    val readyMembers: Int get() = members.count { it.off.isBlank() }
    val ordered: Boolean get() = routing == "order"

    /** Not hidden, and down, a member off or Hermes's requests to it failing. */
    val needsLook: Boolean get() = !hidden && (down || members.any { it.off.isNotBlank() } || (hermes?.errors ?: 0) > 0)

    /** Members that answered Hermes's requests to the group. */
    val usedMembers: List<RoutingMember> get() = members.filter { (it.used?.calls ?: 0) > 0 }
}

/** A group member: a provider's model (`provider/model`), from a bare id or an object. */
@Serializable
data class RoutingMember(
    val id: String = "",
    val provider: String = "",
    val model: String = "",
    /** Accounts or keys the member can use. */
    val accounts: Int = 0,
    /** `plan`, `payg`, `usage`… */
    val billing: String = "",
    /** Hermes's requests it answered. */
    val used: RoutingMemberUse? = null,
    /** Why it's skipped now (`not ready`, `provider switched off`); blank while it's in. */
    val off: String = "",
) {
    /** The provider id: given, else the id up to its first `/`. */
    val providerId: String get() = provider.ifBlank { id.substringBefore('/', "") }

    /** The model: given, else the id after its first `/`. */
    val modelName: String get() = model.ifBlank { id.substringAfter('/') }

    /** Billed as used rather than by a plan. */
    val payAsYouGo: Boolean get() = billing == "payg" || billing == "usage"
}

@Serializable
data class RoutingMemberUse(val calls: Long = 0, val cost: Double = 0.0)

@Serializable
data class RoutingGroupHermes(
    /** Where Hermes's settings name the group: "Main model", "Fallback", "Helper · vision"… */
    val roles: List<String> = emptyList(),
    val calls: Long = 0,
    val cost: Double = 0.0,
    val errors: Long = 0,
    val last: String = "",
    /** Models that answered Hermes's requests to the group but are no longer in it. */
    @SerialName("other_members") val otherMembers: List<RoutingFormerMember> = emptyList(),
)

@Serializable
data class RoutingFormerMember(val id: String = "", val name: String = "", val calls: Long = 0)

@Serializable
data class RoutingGroupGateway(
    val calls: Long = 0,
    val cost: Double = 0.0,
    val alone: Double = 0.0,
    val saved: Double = 0.0,
    val priciest: String = "",
    /** Tokens per day through the group, the last 14 days, every app. */
    @SerialName("tokens_days") val tokensDays: List<Long> = emptyList(),
)

/** How fast a member answers: in this view's requests (p50, p90, row_*) and Magpie's typical value (ttft, tps, n). */
@Serializable
data class RoutingSpeed(
    val member: String = "",
    val hermes: Boolean = false,
    val groups: List<String> = emptyList(),
    @SerialName("p50_ms") val p50Ms: Double = 0.0,
    @SerialName("p90_ms") val p90Ms: Double = 0.0,
    @SerialName("row_tps") val rowTps: Double = 0.0,
    @SerialName("row_n") val rowN: Long = 0,
    @SerialName("ttft_ms") val ttftMs: Double = 0.0,
    val tps: Double = 0.0,
    val n: Long = 0,
) {
    val providerId: String get() = member.substringBefore('/', "")
    val modelName: String get() = member.substringAfter('/')

    /** Tokens per second here, else Magpie's typical value; null when neither is known. */
    val tokensPerSecond: Double? get() = rowTps.takeIf { it > 0 } ?: tps.takeIf { it > 0 }
}

/** Members come as bare ids (`"provider/model"`) or objects; both as [RoutingMember]. */
internal object RoutingMembersSerializer : JsonTransformingSerializer<List<RoutingMember>>(ListSerializer(RoutingMember.serializer())) {
    override fun transformDeserialize(element: JsonElement): JsonElement {
        val list = element as? JsonArray ?: return JsonArray(emptyList())
        return JsonArray(
            list.mapNotNull { item ->
                when (item) {
                    is JsonObject -> item
                    is JsonPrimitive -> if (item.isString) JsonObject(mapOf("id" to item)) else null
                    else -> null
                }
            },
        )
    }
}

/** Which groups the list shows. */
enum class RoutingFilter { Hermes, Used, Attention, All }

/** How the list is ordered. */
enum class RoutingSort { Hermes, Gateway, Saved, Members, Name }

/** Whether [group] belongs under [filter]. */
fun routingMatches(group: RoutingGroup, filter: RoutingFilter): Boolean = when (filter) {
    RoutingFilter.Hermes -> group.hermes != null
    RoutingFilter.Used -> group.hermes != null || group.gateway.calls > 0
    RoutingFilter.Attention -> group.needsLook
    RoutingFilter.All -> true
}

/** How many groups each filter shows. */
fun routingFilterCounts(groups: List<RoutingGroup>): Map<RoutingFilter, Int> =
    RoutingFilter.entries.associateWith { filter -> groups.count { routingMatches(it, filter) } }

/** Whether [group] has [query] (lower-cased, trimmed) in its name, id, model id or a member's name, model or id. */
fun routingSearchHit(group: RoutingGroup, query: String, names: Map<String, String> = emptyMap()): Boolean {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return true
    val fields = listOf(group.name, group.id, group.modelRef) + group.members.flatMap { m ->
        listOf(names[m.providerId] ?: m.providerId, m.modelName, m.id)
    }
    return fields.any { it.lowercase().contains(q) }
}

private fun sortKey(group: RoutingGroup, sort: RoutingSort): List<Double> {
    val g = group.gateway
    return when (sort) {
        RoutingSort.Hermes -> listOf(if (group.namedByHermes) 0.0 else 1.0, -group.hermesCalls.toDouble(), -g.calls.toDouble())
        RoutingSort.Gateway -> listOf(-g.calls.toDouble(), -group.hermesCalls.toDouble())
        RoutingSort.Saved -> listOf(-g.saved, -g.calls.toDouble())
        RoutingSort.Members -> listOf(-group.memberCount.toDouble(), -g.calls.toDouble())
        RoutingSort.Name -> emptyList()
    }
}

/** The groups [filter] and [query] let through, ordered by [sort], ties by name. */
fun routingGroupList(
    groups: List<RoutingGroup>,
    filter: RoutingFilter,
    sort: RoutingSort,
    query: String = "",
    names: Map<String, String> = emptyMap(),
): List<RoutingGroup> {
    val byKey = Comparator<Pair<List<Double>, RoutingGroup>> { (a, x), (b, y) ->
        a.indices.firstNotNullOfOrNull { i -> a[i].compareTo(b.getOrElse(i) { 0.0 }).takeIf { it != 0 } }
            ?: x.name.lowercase().compareTo(y.name.lowercase())
    }
    return groups
        .filter { routingMatches(it, filter) && routingSearchHit(it, query, names) }
        .map { sortKey(it, sort) to it }
        .sortedWith(byKey)
        .map { it.second }
}

/** The groups Hermes uses: those its settings name first, then by its requests. */
fun routingHermesGroups(groups: List<RoutingGroup>): List<RoutingGroup> =
    groups.filter { it.hermes != null }.sortedWith(compareBy<RoutingGroup> { if (it.namedByHermes) 0 else 1 }.thenByDescending { it.hermesCalls })

/**
 * A group's roles for a line of pills: the plain ones as they are, a single helper as "Helper: task", more
 * helpers counted in [helpers] for the caller to word.
 */
data class RoutingRoleSummary(val roles: List<String>, val helpers: Int, val helperTasks: List<String>)

fun routingRoleSummary(roles: List<String>): RoutingRoleSummary {
    val helpers = roles.filter { it.startsWith("Helper") }
    val plain = roles.filterNot { it.startsWith("Helper") }
    return if (helpers.size == 1) {
        RoutingRoleSummary(plain + helpers[0].replace("Helper · ", "Helper: "), 0, helpers)
    } else {
        RoutingRoleSummary(plain, helpers.size, helpers)
    }
}

/** Groups renamed since they were made, at most [max]. */
fun routingRenamed(groups: List<RoutingGroup>, max: Int = 12): List<RoutingGroup> = groups.filter { it.former.isNotEmpty() }.take(max)

/** `/routing`: how Magpie chose the account for each of Hermes's requests today, in its own words. */
@Serializable
data class RoutingDecisionsReply(
    val day: String = "",
    /** The gateway keeps only its latest [gatewayRows] routes for today, so counts cover those. */
    val truncated: Boolean = false,
    @SerialName("gateway_rows") val gatewayRows: Long = 0,
    val filter: RoutingDecisionFilter? = null,
    val counts: RoutingDecisionCounts? = null,
    /** Accounts picked first today, with how often. */
    val accounts: List<RoutingAccountPick> = emptyList(),
    /** Latest first. */
    val decisions: List<RoutingDecision> = emptyList(),
)

@Serializable
data class RoutingDecisionFilter(val exact: Boolean = false, val how: String = "")

@Serializable
data class RoutingDecisionCounts(
    val requests: Long = 0,
    val choices: Long = 0,
    val rerouted: Long = 0,
    val retries: Long = 0,
    val errors: Long = 0,
    val canceled: Long = 0,
)

@Serializable
data class RoutingAccountPick(val who: String = "", val requests: Long = 0)

@Serializable
data class RoutingDecision(
    val id: String = "",
    val time: String = "",
    val model: String = "",
    @SerialName("served_model") val servedModel: String = "",
    val group: String = "",
    val routing: String = "",
    val chosen: String = "",
    @SerialName("served_by") val servedBy: String = "",
    val reason: String = "",
    val candidates: List<RoutingCandidate> = emptyList(),
    val retries: Int = 0,
    val rerouted: Boolean = false,
    val status: Int = 0,
    val ms: Double = 0.0,
    @SerialName("ttft_ms") val ttftMs: Double = 0.0,
    val error: String = "",
    val canceled: Boolean = false,
) {
    /** The group, else the model asked for. */
    val target: String get() = group.ifBlank { model }

    /** Who answered: the account that served, else the one chosen; blank for nobody. */
    val answeredBy: String get() = servedBy.ifBlank { chosen }

    val succeeded: Boolean get() = status in 200..299
}

/** An account Magpie weighed for a request, best first. */
@Serializable
data class RoutingCandidate(
    val who: String = "",
    val model: String = "",
    /** Percent of its allowance used, when [known]. */
    val used: Double = 0.0,
    val known: Boolean = false,
    val renews: String = "",
    val resting: Boolean = false,
    val note: String = "",
)

/** Decisions with the same chosen account and the same reason apart from its numbers. */
data class RoutingReasonGroup(val reason: String, val decisions: List<RoutingDecision>)

private val NUMBERS = Regex("""[\d.,]+\s*(s|min|h|d|%)?""")

/** [decisions] grouped by reason ([RoutingReasonGroup]), in the order each reason first appears. */
fun routingReasonGroups(decisions: List<RoutingDecision>): List<RoutingReasonGroup> =
    decisions.groupBy { it.chosen + "|" + it.reason.replace(NUMBERS, "#") }
        .values
        .map { RoutingReasonGroup(it.first().reason, it) }
