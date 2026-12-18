package dev.hermeskotlin.ui.assistant

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.sessions.SessionsApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/*
 * The chat picked for the phone's assistant (Settings › Voice › Digital assistant chat), checked on each call-up, after
 * upstream PR #418: a chat the gateway says is gone (deleted, or another
 * account's) is said so in the panel, pointing at Settings, and nothing is sent into a replacement. A read that fails
 * any other way (offline, slow) is no sign the chat is gone: the panel opens it as before.
 */

/** Whether the gateway's answer to reading the picked chat's row says it isn't there for this sign-in. */
internal fun assistantPickedChatGone(result: ApiResult<*>?): Boolean =
    result is ApiResult.Failed && result.status in ASSISTANT_PICKED_GONE

/** Reads the picked chat [sessionId]'s row on [gateway] (a moment at most) and says whether it's gone. */
internal suspend fun assistantPickedChatGone(sessions: SessionsApi, gateway: GatewayUrl, sessionId: String): Boolean {
    val read = try {
        withTimeoutOrNull(ASSISTANT_PICK_CHECK_MS) { sessions.totals(gateway, sessionId) }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
    return assistantPickedChatGone(read)
}

/** Not found, or not this sign-in's to open. */
private val ASSISTANT_PICKED_GONE = setOf(403, 404)

/** How long a call-up waits for the check before it opens the chat anyway. */
private const val ASSISTANT_PICK_CHECK_MS = 2_500L
