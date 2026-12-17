package dev.hermeskotlin.ui.assistant

import dev.hermeskotlin.core.settings.AppSettings

/**
 * Where the phone's assistant answers on one gateway: as [profile] (null: the gateway's launch profile), in the stored
 * chat [sessionId], or in a new chat each call-up when null.
 */
internal data class AssistantRoute(val profile: String?, val sessionId: String?)

/**
 * The assistant's route on the saved gateway [gatewayUrl] (its `SavedGateway.url`), with [picked] the profile Kyllene
 * is on there. Settings › Voice › Digital assistant chat may name a chat, which the assistant always opens (in the
 * launch profile, where the picker lists chats, as Call Hermes does), or a bot, which answers in a new chat each time
 * (the voice assistant profile set up from Settings is one). Nothing picked, or a pick that isn't valid: a new chat as
 * the profile Kyllene is on, as before.
 */
internal fun assistantRoute(settings: AppSettings?, gatewayUrl: String, picked: String?): AssistantRoute {
    val target = settings?.assistantTargets?.get(gatewayUrl)?.takeIf { it.valid } ?: return AssistantRoute(picked, null)
    return when {
        target.sessionId != null -> AssistantRoute(null, target.sessionId)
        target.profile != null -> AssistantRoute(target.profile, null)
        else -> AssistantRoute(picked, null)
    }
}
