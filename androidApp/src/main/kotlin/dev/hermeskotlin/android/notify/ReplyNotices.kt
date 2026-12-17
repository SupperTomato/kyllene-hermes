package dev.hermeskotlin.android.notify

import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.plugins.NextPromptApi
import dev.hermeskotlin.core.settings.NotificationMutes
import dev.hermeskotlin.core.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A finished reply's notification, for a chat open or followed: left out when the chat (or its project) is muted,
 * opened in the chat's own profile, and, once the Next Prompt plugin has made one, posted again (without a second
 * sound) with its suggested reply as a one-tap answer.
 */
class ReplyNotices(
    private val notifications: ChatNotifications,
    private val mutes: NotificationMutes,
    private val settings: SettingsStore,
    private val gateways: GatewayRepository,
    private val nextPrompt: NextPromptApi,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val asking = mutableMapOf<String, Job>()

    /** Whether chat [storedSessionId]'s replies are muted. */
    suspend fun muted(storedSessionId: String, profile: String?): Boolean = mutes.muted(storedSessionId, profile)

    /**
     * Whether a reply in this chat is told, by the Desktop messages rule (Notify3DesktopAway.kt): one to a prompt sent
     * from a computer can wait until the user is away from it. Null tells every reply.
     */
    var desktopRule: (suspend (storedSessionId: String) -> Boolean)? = null

    /** Posts the reply unless the chat is muted; then looks for a suggested reply to offer with it. */
    fun post(storedSessionId: String, title: String?, text: String, failed: Boolean, profile: String? = null) {
        asking.remove(storedSessionId)?.cancel()
        scope.launch {
            if (mutes.muted(storedSessionId, profile)) return@launch
            if (!failed && desktopRule?.invoke(storedSessionId) == false) return@launch
            notifications.postReply(storedSessionId, title, text, failed, profile = profile)
            if (failed || settings.settings.value?.notifySuggestedReplies != true || !notifications.canPost) return@launch
            asking[storedSessionId] = scope.launch {
                val suggestion = suggestion(storedSessionId, profile) ?: return@launch
                // Still the reply in the shade: a new turn, an answer or a swipe took it away otherwise.
                if (!notifications.replyShown(storedSessionId)) return@launch
                notifications.postReply(storedSessionId, title, text, failed, profile = profile, suggestion = suggestion, again = true)
            }
        }
    }

    /** A new turn there: a suggestion still being looked for is old news. */
    fun cancel(storedSessionId: String) {
        asking.remove(storedSessionId)?.cancel()
    }

    private suspend fun suggestion(storedSessionId: String, profile: String?): String? {
        val gateway = gateways.current()?.gatewayUrl ?: return null
        for (wait in SUGGESTION_WAITS_MS) {
            delay(wait)
            when (val result = nextPrompt.state(gateway, storedSessionId, profile)) {
                is ApiResult.Success -> {
                    result.value.suggestion?.text?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
                    if (result.value.error != null) return null
                }
                // No plugin (its route is missing): nothing will come.
                is ApiResult.Failed -> if (result.status == 404) return null
                else -> Unit
            }
        }
        return null
    }

    private companion object {
        /** The plugin makes its suggestion a second or a few after the turn ends: asked for about 40 s. */
        val SUGGESTION_WAITS_MS = List(6) { 2_000L } + List(6) { 5_000L }
    }
}
