package dev.hermeskotlin.core.magpie

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * `GET chats?days=1|7|30`: what each Hermes chat cost through Magpie. The plugin joins Hermes's stored chats
 * (compression and subagent lineages folded into their first session, whose id is the chat's [ChatsChat.id]) with
 * Magpie's request log by the session each request carries. A chat no request carries is an estimate from Hermes's
 * own counts ([ChatsChat.estimate]).
 */
@Serializable
data class ChatsReply(
    val days: Int = 30,
    val chats: List<ChatsChat> = emptyList(),
    val totals: ChatsTotals = ChatsTotals(),
    /** The request log was cut at the plugin's row limit. */
    val truncated: Boolean = false,
    /** How Hermes's requests were picked out of Magpie's log, in the plugin's words. */
    val filter: String = "",
    val unmatched: ChatsUnmatched = ChatsUnmatched(),
    /** Where the last 24 hours of [ChatsChat.activity] start (ISO 8601). */
    @SerialName("day_start") val dayStart: String? = null,
    /** How long one activity slot is, in seconds. */
    @SerialName("activity_slot_s") val activitySlotSeconds: Int = 900,
)

@Serializable
data class ChatsChat(
    val id: String = "",
    val title: String = "",
    /** Where it ran: `local`, `oneshot`, `cli`, `telegram`, `subagent`, `tool`… */
    val source: String = "",
    /** A chat Hermes can open again (not a one-shot, scheduled or subagent run). */
    val openable: Boolean = false,
    @SerialName("started_at") val startedAt: String? = null,
    @SerialName("last_at") val lastAt: String? = null,
    val subagents: Int = 0,
    /** Magpie requests carry this chat; else its numbers are Hermes's own. */
    val matched: Boolean = false,
    val estimate: Boolean = false,
    /** Dollars; null when nothing prices it. */
    val cost: Double? = null,
    /** `magpie` (its requests' sum), `hermes` (Hermes's estimate), `price` (Hermes's tokens at Magpie's prices), `none`. */
    @SerialName("cost_source") val costSource: String = "",
    val requests: Long = 0,
    /** Failed requests; null for an estimate. */
    val errors: Long? = null,
    val tokens: ChatsTokens = ChatsTokens(),
    /** The models that answered, costliest first (at most six); for an estimate, the chat's own model. */
    val models: List<ChatsModel> = emptyList(),
    /** The last 24 hours: `[slot, requests, cost, errors]` per slot with requests. */
    val activity: List<List<Double>> = emptyList(),
) {
    val kind: ChatsCostSource get() = ChatsCostSource.of(costSource, matched)

    /** The slots of [activity] as numbers, odd entries dropped. */
    val slots: List<ChatsSlot>
        get() = activity.mapNotNull { cell ->
            val slot = cell.getOrNull(0)?.toInt() ?: return@mapNotNull null
            ChatsSlot(slot, cell.getOrNull(1)?.toLong() ?: 0, cell.getOrNull(2) ?: 0.0, cell.getOrNull(3)?.toLong() ?: 0)
        }
}

/** One activity slot of a chat's last 24 hours. */
data class ChatsSlot(val slot: Int, val requests: Long, val cost: Double, val errors: Long)

/** How a chat's cost was worked out. */
enum class ChatsCostSource {
    /** The sum of its Magpie requests, as Magpie billed them. */
    Magpie,

    /** Hermes's own estimate (no Magpie requests carry the chat). */
    Hermes,

    /** Hermes's tokens at Magpie's list prices. */
    Price,

    /** Nothing prices it. */
    None;

    companion object {
        fun of(wire: String, matched: Boolean): ChatsCostSource = when (wire.lowercase()) {
            "magpie" -> Magpie
            "hermes" -> Hermes
            "price" -> Price
            "none" -> None
            else -> if (matched) Magpie else None
        }
    }
}

@Serializable
data class ChatsTokens(
    /** New prompt tokens. */
    val fresh: Long = 0,
    /** Prompt tokens read from the cache. */
    val cached: Long = 0,
    @SerialName("cache_write") val cacheWrite: Long = 0,
    val output: Long = 0,
) {
    val total: Long get() = fresh + cached + cacheWrite + output
}

@Serializable
data class ChatsModel(
    val name: String = "",
    val requests: Long = 0,
    /** Null for an estimate's model, which nothing billed. */
    val cost: Double? = null,
)

@Serializable
data class ChatsTotals(
    val chats: Int = 0,
    val matched: Int = 0,
    val estimated: Int = 0,
    /** Over the matched chats. */
    val requests: Long = 0,
    val tokens: Long = 0,
    val cost: Double = 0.0,
    /** The estimated chats' cost together. */
    @SerialName("estimated_cost") val estimatedCost: Double = 0.0,
    val errors: Long = 0,
)

/** Hermes's requests in no chat: without a session, or of a session this Hermes doesn't know. */
@Serializable
data class ChatsUnmatched(
    val requests: Long = 0,
    val cost: Double = 0.0,
    @SerialName("no_session") val noSession: Long = 0,
    @SerialName("other_session") val otherSession: Long = 0,
)

/** How the Chats tab orders its list. */
enum class ChatsSort { Cost, Recent, Tokens, Requests }

/** [chats] in [sort]'s order; ties (and Recent) by the newest activity. */
fun chatsSorted(chats: List<ChatsChat>, sort: ChatsSort): List<ChatsChat> {
    val recent = compareByDescending<ChatsChat> { it.lastAt.orEmpty() }
    return when (sort) {
        ChatsSort.Cost -> chats.sortedWith(compareByDescending<ChatsChat> { it.cost ?: 0.0 }.then(recent))
        ChatsSort.Tokens -> chats.sortedWith(compareByDescending<ChatsChat> { it.tokens.total }.then(recent))
        ChatsSort.Requests -> chats.sortedWith(compareByDescending<ChatsChat> { it.requests }.then(recent))
        ChatsSort.Recent -> chats.sortedWith(recent)
    }
}

/** A model's name without Magpie's `group/` prefix. */
fun chatsModelName(name: String): String = name.removePrefix("group/")

/** "Model A 1.5", "model-a-1-5" and "group/model-a-1-5" are one model for colours and sums. */
fun chatsModelKey(name: String): String = chatsModelName(name).lowercase().filter { it.isLetterOrDigit() }

/** One model over a set of chats: its best display name, cost, requests and in how many chats it answered. */
data class ChatsModelTotal(val name: String, val cost: Double, val requests: Long, val chats: Int)

/**
 * The models of [chats] summed, costliest first (then the most requests). A display name with capitals or spaces
 * ("Model A 1.5") wins over a raw id for the same model.
 */
fun chatsModelTotals(chats: List<ChatsChat>): List<ChatsModelTotal> {
    val sums = LinkedHashMap<String, ChatsModelTotal>()
    for (chat in chats) {
        for (model in chat.models) {
            if (model.name.isBlank()) continue
            val key = chatsModelKey(model.name)
            val prior = sums[key]
            val pretty = { n: String -> n.any { it.isUpperCase() || it == ' ' } }
            val name = when {
                prior == null -> model.name
                pretty(model.name) && !pretty(prior.name) -> model.name
                else -> prior.name
            }
            sums[key] = ChatsModelTotal(
                name = name,
                cost = (prior?.cost ?: 0.0) + (model.cost ?: 0.0),
                requests = (prior?.requests ?: 0) + model.requests,
                chats = (prior?.chats ?: 0) + 1,
            )
        }
    }
    return sums.values.sortedWith(compareByDescending<ChatsModelTotal> { it.cost }.thenByDescending { it.requests })
}

/** The open chat's entry in a [ChatsReply], and whether it was found by the chat's own id. */
data class ChatsMatch(val chat: ChatsChat, val exact: Boolean)

/**
 * The chat of [ids] in this reply: [ids] first is the chat's stored session id, then the other ids it has had
 * (its compression lineage's root and segments, its parent), any of which the plugin may have folded it under.
 * The stored id itself is an exact match; another is the chat it continues. Null when none is listed.
 */
fun ChatsReply.chatsMatch(ids: List<String>): ChatsMatch? {
    val byId = chats.associateBy { it.id }
    ids.filter { it.isNotBlank() }.forEachIndexed { index, id ->
        byId[id]?.let { return ChatsMatch(it, exact = index == 0) }
    }
    return null
}
