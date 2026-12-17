package dev.hermeskotlin.ui.settings

import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.map
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.core.sessions.SessionsApi

/**
 * The chats offered for the phone's assistant on [gateway]: with no [query] the latest ones, as the Call Hermes picker
 * lists them; with one, what the gateway's search finds (titles and words said in them), one row per chat.
 */
internal suspend fun assistantEntryChats(sessions: SessionsApi, gateway: SavedGateway, query: String): ApiResult<List<SessionSummary>> =
    if (query.isBlank()) sessions.list(gateway.gatewayUrl, limit = ASSISTANT_CHATS).map { it.sessions }
    else sessions.search(gateway.gatewayUrl, query.trim(), limit = ASSISTANT_CHATS).map { found -> found.distinctBy { it.id } }

/** How many chats the assistant's picker lists at once. */
private const val ASSISTANT_CHATS = 50
