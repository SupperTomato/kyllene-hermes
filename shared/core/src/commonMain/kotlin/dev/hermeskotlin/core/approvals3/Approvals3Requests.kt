package dev.hermeskotlin.core.approvals3

import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.chat.InputRequest
import dev.hermeskotlin.core.chat.SessionWatcher
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject

/** An approval or question waiting somewhere on this gateway: the chat it's in and what it asks. */
data class Approvals3Waiting(
    val chatId: String?,
    val title: String,
    val request: InputRequest,
    val profile: String? = null,
)

/**
 * Where approvals and questions wait, across chats: the chat open in the app, then the ones [SessionWatcher] follows
 * (running chats this phone doesn't have open). For answering away from the chat (the Needs-you board, by voice), each
 * answer is checked against the live request first: one answered elsewhere meanwhile is never answered again.
 */
open class Approvals3Requests(private val host: ChatHost?, private val watcher: SessionWatcher?) {

    /** Every approval and question waiting now, the open chat's first; passwords and logins stay in their chat. */
    open fun waiting(): List<Approvals3Waiting> {
        val seen = HashSet<String>()
        val out = mutableListOf<Approvals3Waiting>()
        host?.session?.value?.state?.value?.let { open ->
            for (request in open.inputRequests) {
                if (request.answerableAway && seen.add(request.id)) {
                    out += Approvals3Waiting(open.storedSessionId, open.title.orEmpty(), request)
                }
            }
        }
        watcher?.chats?.value?.values?.forEach { chat ->
            for (request in chat.requests) {
                if (request.answerableAway && seen.add(request.id)) out += Approvals3Waiting(chat.storedId, chat.title, request, chat.profile)
            }
        }
        return out
    }

    /** The request [requestId] if it still waits. */
    open fun find(requestId: String): Approvals3Waiting? = waiting().firstOrNull { it.request.id == requestId }

    /** Answers [requestId] with [result] if it still waits; false when it's gone or the answer didn't go. */
    open suspend fun answer(requestId: String, result: JsonObject): Boolean {
        val open = host?.session?.value
        val openRequest = open?.state?.value?.inputRequests?.firstOrNull { it.id == requestId }
        return try {
            when {
                open != null && openRequest != null -> {
                    if (InputRequest.pendingControlRefusal(openRequest, result) != null) return false
                    open.answer(openRequest, result)
                }
                watcher?.find(requestId) != null -> {
                    val (_, request) = watcher.find(requestId) ?: return false
                    if (InputRequest.pendingControlRefusal(request, result) != null) return false
                    watcher.answer(requestId, result)
                }
                else -> false
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Sends [text] to chat [chatId] as the user's next words: queued behind the turn still running there, so it's read
     * once the run settles. False when the chat isn't open or followed.
     */
    open suspend fun sendAfter(chatId: String, text: String): Boolean {
        val open = host?.session?.value
        return try {
            if (open != null && open.state.value.storedSessionId == chatId) {
                open.send(text, queue = open.state.value.running)
            } else {
                watcher?.reply(chatId, text) == true
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }
}

/** An approval or a question can be answered away from its chat; a password or a login is typed in the chat only. */
val InputRequest.answerableAway: Boolean get() = this is InputRequest.Approval || this is InputRequest.Clarify
