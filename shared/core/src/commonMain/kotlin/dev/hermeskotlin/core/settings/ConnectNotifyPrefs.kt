package dev.hermeskotlin.core.settings

import dev.hermeskotlin.core.push.NtfyClient

/**
 * [raw] as an ntfy server Notifications anywhere can use: an `https://` origin without a trailing slash, the only
 * kind the gateway's herald-push plugin takes. Null when it isn't one; blank is ntfy.sh, also null.
 */
fun normalizedPushServer(raw: String): String? {
    val trimmed = raw.trim().trimEnd('/')
    return trimmed.takeIf { it.isNotEmpty() && NtfyClient.validServer(it) }
}

/** The ntfy server Notifications anywhere uses: [AppSettings.pushServer] when it's a usable one, else ntfy.sh. */
fun AppSettings.pushServerOrDefault(): String = normalizedPushServer(pushServer) ?: NtfyClient.DEFAULT_SERVER

/**
 * How [AppSettings.mutedChats] names a chat: its gateway and stored id. Not its profile: a stored id is one chat's
 * on a gateway, and a bot's chat is muted from the chat list's profile but notified under the bot's.
 */
@Suppress("UNUSED_PARAMETER")
fun mutedChatKey(gateway: String, profile: String?, storedSessionId: String): String = "$gateway#$storedSessionId"

/** How [AppSettings.mutedProjects] names a project: its gateway, profile and project id. */
fun mutedProjectKey(gateway: String, profile: String?, projectId: String): String =
    "$gateway#${profile.orEmpty()}#$projectId"

/** Whether notifications for this chat are muted, on its own or through its [projectId]. */
fun AppSettings.isChatMuted(gateway: String, profile: String?, storedSessionId: String, projectId: String? = null): Boolean =
    mutedChatKey(gateway, profile, storedSessionId) in mutedChats ||
        (projectId != null && mutedProjectKey(gateway, profile, projectId) in mutedProjects)

/** [AppSettings] with the chat muted ([muted]) or not. */
fun AppSettings.withChatMuted(gateway: String, profile: String?, storedSessionId: String, muted: Boolean): AppSettings {
    val key = mutedChatKey(gateway, profile, storedSessionId)
    return copy(mutedChats = if (muted) (mutedChats - key) + key else mutedChats - key)
}

/** [AppSettings] with the project muted ([muted]) or not. */
fun AppSettings.withProjectMuted(gateway: String, profile: String?, projectId: String, muted: Boolean): AppSettings {
    val key = mutedProjectKey(gateway, profile, projectId)
    return copy(mutedProjects = if (muted) (mutedProjects - key) + key else mutedProjects - key)
}
