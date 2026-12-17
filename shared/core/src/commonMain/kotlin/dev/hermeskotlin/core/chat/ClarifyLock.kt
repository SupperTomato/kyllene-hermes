package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.rpc.JsonRpcClient
import dev.hermeskotlin.core.rpc.RpcException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/*
 * Answering a batch clarify request this device didn't receive (it was asked while another client held the chat, and
 * came back in a resume's `open_requests`): the gateway's `clarify.lock` (tui_gateway/methods_prompt.py,
 * gateway/session_clarify_lock.py) locks one question's answer at a time, as Hermes Desktop's batch card and the TUI's
 * panel do, and the lock that answers the last question resolves the request. A request received here is answered
 * with the response frame, as before.
 */

/** How locking a batch clarify's answers went. */
internal sealed interface ClarifyLockOutcome {
    /** Every question is locked: the request is answered. */
    data object Done : ClarifyLockOutcome

    /** These question ids are still open (another client changed the batch, or a lock failed part way). */
    data class Remaining(val questionIds: List<String>) : ClarifyLockOutcome

    /** The wait already ended (a timeout, a cancel) while the card still showed; nothing to answer now. */
    data object Expired : ClarifyLockOutcome

    /** The gateway has no `clarify.lock` (older than the verb): the answer goes as a response frame instead. */
    data object Unsupported : ClarifyLockOutcome
}

/**
 * Locks each of [request]'s answers from [answers] (`InputAnswers.clarify`'s `answers`, by question id), in order; an
 * answer left out goes as skipped (`""`). Stops at an expired request, and reports what the last lock left open.
 */
internal suspend fun lockClarifyAnswers(client: JsonRpcClient, request: InputRequest.Clarify, answers: JsonObject): ClarifyLockOutcome {
    var remaining: List<String>? = null
    var first = true
    for (question in request.questions) {
        val qid = question.qid ?: continue
        val result = try {
            client.request(
                "clarify.lock",
                buildJsonObject {
                    put("request_id", request.id)
                    put("question_id", qid)
                    put("answer", answers[qid] ?: JsonPrimitive(""))
                },
            ) as? JsonObject
        } catch (e: RpcException) {
            if (first && e.code == CLARIFY_LOCK_MISSING) return ClarifyLockOutcome.Unsupported
            throw e
        }
        first = false
        if (result.string("status") == "expired") return ClarifyLockOutcome.Expired
        remaining = (result?.get("remaining") as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
    }
    return remaining?.takeIf { it.isNotEmpty() }?.let { ClarifyLockOutcome.Remaining(it) } ?: ClarifyLockOutcome.Done
}

/** Whether [result] answers [request] by `clarify.lock`: a batch whose answers came, not a cancel of every question. */
internal fun locksClarify(request: InputRequest, result: JsonObject): Boolean =
    request is InputRequest.Clarify && request.batch && request.delivery == InputRequestDelivery.ServerRequest &&
        result["answers"] is JsonObject

/** JSON-RPC's method-not-found. */
private const val CLARIFY_LOCK_MISSING = -32601
