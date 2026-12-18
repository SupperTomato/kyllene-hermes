package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.rpc.JsonRpcClient
import dev.hermeskotlin.core.rpc.RpcException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/*
 * Pulling a chat to this device (`session.takeover`): when `prompt.submit` is refused because another Hermes client
 * (Hermes Desktop, the TUI, another phone) holds the chat's turn lease (SESSION_NOT_OWNED), the user can move the
 * lease here, after a confirmation, and their message goes again. The other client is told (`session.taken_over`).
 * Stock Hermes has no such method: it comes with the gateway patch in
 * server-patches/port4-chatextras4/session-takeover. A gateway without it answers -32601, and the app then only says
 * that pulling a chat needs that update. Behaviour and error reasons follow dresar/hermes-apk's pull-session
 * (legacy-flutter/lib/store.dart, desktop-plugin/pull-session/plugin.js; MIT).
 */

/** What the gateway said to a pull. */
sealed interface TakeoverOutcome {
    /** The chat is this device's now ([from]: the surface that held it, e.g. "desktop"; [already]: it was ours). */
    data class Pulled(val from: String?, val already: Boolean) : TakeoverOutcome

    /** A dry run: it can be pulled from [from]; [busy] when that client is running a turn now. */
    data class Available(val from: String?, val busy: Boolean) : TakeoverOutcome

    /** The holder is in the middle of a turn ([from]); stop it there first. */
    data class Busy(val from: String?) : TakeoverOutcome

    /** The other client started a new turn while this one asked. */
    data object Raced : TakeoverOutcome

    /** The gateway runs as many chats as it allows. */
    data object AtCapacity : TakeoverOutcome

    /** The holder is another Hermes process the gateway can't take the chat from (a terminal `hermes chat`). */
    data class Elsewhere(val from: String?) : TakeoverOutcome

    /** The gateway has no `session.takeover` (stock Hermes). */
    data object Unsupported : TakeoverOutcome

    /** Any other failure, with the gateway's words. */
    data class Failed(val message: String) : TakeoverOutcome
}

/** The JSON-RPC call; [dryRun] only asks whether and from where it could be pulled. */
internal suspend fun requestTakeover(client: JsonRpcClient, runtimeId: String, dryRun: Boolean): TakeoverOutcome {
    val result = try {
        client.request(
            "session.takeover",
            buildJsonObject {
                put("session_id", runtimeId)
                if (dryRun) put("dry_run", true)
            },
        ) as? JsonObject
    } catch (e: RpcException) {
        return takeoverRefusal(e.code, e.reason, e.message, holderOf(e))
    }
    return takeoverResult(result, dryRun)
}

/** Reads a successful answer. */
internal fun takeoverResult(result: JsonObject?, dryRun: Boolean): TakeoverOutcome {
    val from = result.string("holder_surface")?.takeIf { it.isNotBlank() }
    return when (result.string("status")) {
        "already" -> TakeoverOutcome.Pulled(from, already = true)
        "available" -> TakeoverOutcome.Available(from, busy = result.boolean("busy") == true)
        else -> if (dryRun) TakeoverOutcome.Available(from, busy = false) else TakeoverOutcome.Pulled(from, already = false)
    }
}

/** Reads a refusal: [code], the machine-readable [reason] in its data, and the holder's surface. */
internal fun takeoverRefusal(code: Int, reason: String?, message: String?, holder: String?): TakeoverOutcome = when {
    code == METHOD_NOT_FOUND -> TakeoverOutcome.Unsupported
    reason == "TAKEOVER_BUSY" -> TakeoverOutcome.Busy(holder)
    reason == "TAKEOVER_RACED" -> TakeoverOutcome.Raced
    reason == "TAKEOVER_FOREIGN" -> TakeoverOutcome.Elsewhere(holder)
    reason == "MAX_CONCURRENT_SESSIONS" || reason == "SESSION_CAP" -> TakeoverOutcome.AtCapacity
    else -> TakeoverOutcome.Failed(message?.lineSequence()?.firstOrNull()?.takeIf { it.isNotBlank() } ?: "Couldn't pull the chat.")
}

private fun holderOf(e: RpcException): String? =
    (e.data?.get("holder_surface") as? JsonPrimitive)?.takeIf { it.isString }?.content

/** JSON-RPC's method-not-found. */
private const val METHOD_NOT_FOUND = -32601

/** Key of the notice a `session.taken_over` raises, so a second one replaces it. */
const val TAKEN_OVER_NOTICE_KEY = "chatextras4-taken-over"

/**
 * `session.taken_over`, sent by the patched gateway to the client that lost the chat: a notice says where it went.
 * Messages typed here then meet the usual "open on another device" refusal, which offers to pull it back.
 */
internal fun ChatState.withTakenOver(type: String, payload: JsonObject?): ChatState {
    if (type != "session.taken_over") return this
    val by = runCatching { payload.string("by_surface") }.getOrNull()?.let(::surfaceName)
    val text = if (by != null) "This chat moved to $by. Send a message to pull it back here."
    else "This chat moved to another device. Send a message to pull it back here."
    val notice = GatewayNotice(TAKEN_OVER_NOTICE_KEY, text, GatewayNotice.Level.Info, GatewayNotice.Kind.Sticky)
    return copy(notices = notices.filterNot { it.key == TAKEN_OVER_NOTICE_KEY } + notice)
}

/** A gateway surface name as said in a sentence. */
fun surfaceName(surface: String?): String? = when (surface?.lowercase()) {
    null, "", "unknown" -> null
    "desktop" -> "Hermes Desktop"
    "tui", "cli" -> "a Hermes terminal"
    "mobile", "phone", "android", "luna" -> "a phone"
    "gateway", "bot", "telegram", "discord", "slack" -> "a messaging bot"
    "dashboard", "web" -> "the Hermes dashboard"
    else -> surface.take(40)
}
