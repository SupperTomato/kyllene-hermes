package dev.hermeskotlin.ui.sessions

import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.sessions.SessionSummary

/**
 * Another signed-in gateway's chat list, as the sidebar last read it: its rows and the profile they are of.
 * No live socket is held for it, so its rows have no running, waiting or read marks; they are opened by switching
 * to that gateway. After upstream PR #742.
 */
data class GatewayChats(
    val gateway: SavedGateway,
    val profile: String?,
    val sessions: List<SessionSummary> = emptyList(),
    val loading: Boolean = true,
)

/** Another gateway's chat as the list shows it: the gateway it is on, its profile and the chat there. */
internal data class ForeignChat(val gateway: SavedGateway, val profile: String?, val session: SessionSummary) {
    /** The id the row is listed under, carrying its gateway so the same chat id on two gateways can't clash. */
    val key: String get() = foreignKey(gateway.url, session.id)
}

private const val FOREIGN_SEPARATOR = "\u001f"

/** The id a chat of [gatewayUrl] is listed under, apart from the bound gateway's rows. */
internal fun foreignKey(gatewayUrl: String, id: String): String = "gw:$gatewayUrl$FOREIGN_SEPARATOR$id"

/**
 * The rows the list shows for the other gateways' chats, each copied under its own key, and by that key the
 * gateway and the chat it stands for. A chat listed twice (a gateway listed twice by mistake) is shown once.
 * Their pins are the other gateway's: here they sit with the recent chats, not in this gateway's Pinned.
 */
internal fun foreignRows(lists: List<GatewayChats>): Pair<List<SessionSummary>, Map<String, ForeignChat>> {
    val byKey = LinkedHashMap<String, ForeignChat>()
    for (list in lists) for (session in list.sessions) {
        val chat = ForeignChat(list.gateway, list.profile, session)
        if (chat.key !in byKey) byKey[chat.key] = chat
    }
    val rows = byKey.values.map { chat -> chat.session.copy(id = chat.key, pinned = false) }
    return rows to byKey
}

/**
 * The bound gateway's chats and the other gateways' interleaved by activity, newest first; with none of the others,
 * the bound gateway's own order stands as it came.
 */
internal fun interleaveForeign(own: List<SessionSummary>, foreign: List<SessionSummary>): List<SessionSummary> =
    if (foreign.isEmpty()) own else (own + foreign).sortedByDescending { it.activityAt ?: Double.NEGATIVE_INFINITY }

/** "gateway · profile", where a chat is, for the rows once more than one gateway is listed. */
internal fun chatOrigin(gatewayLabel: String, profile: String?): String = "$gatewayLabel \u00B7 ${profile ?: "default"}"

/** A row's light line after its title: where the chat is, then its project; null when neither is said. */
internal fun withOrigin(origin: String?, label: String?): String? = listOfNotNull(origin, label).joinToString(" \u00B7 ").ifEmpty { null }

/** Something on another signed-in gateway to open: the app switches to that gateway and opens it there. */
sealed interface ChatAway {
    val gateway: SavedGateway

    /** One of its chats, as its list gave it (its own id, not the row's key). */
    data class Chat(override val gateway: SavedGateway, val session: SessionSummary) : ChatAway

    /** One of its bots, by profile, from the Bots roster's other gateways: its Bot Chat opens there. */
    data class Bot(override val gateway: SavedGateway, val profile: String, val label: String) : ChatAway
}
