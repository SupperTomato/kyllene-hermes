package dev.hermeskotlin.core.chats3

import dev.hermeskotlin.core.cache.OfflineCache
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.sessions.SessionListFilter
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.core.sessions.SessionsApi
import dev.hermeskotlin.core.settings.Chats3Prefetch
import dev.hermeskotlin.core.settings.Chats3PrefetchSettings

/** How many newest unpinned chats [Chats3Prefetch.PinnedAndRecent] keeps besides the pinned ones. */
const val PREFETCH_RECENT = 5

/**
 * The chats a background refresh reads under [policy], from the chat [list] as the gateway gave it: every pinned one,
 * and with [Chats3Prefetch.PinnedAndRecent] the five newest others. A chat whose copy here ([savedAt], epoch ms by
 * stored id) is newer than its last activity is skipped: it's up to date.
 */
fun prefetchPlan(list: List<SessionSummary>, policy: Chats3Prefetch, savedAt: Map<String, Long>): List<SessionSummary> {
    if (policy == Chats3Prefetch.Off) return emptyList()
    val live = list.filterNot { it.archived }
    val pinned = live.filter { it.pinned }
    val recent = if (policy == Chats3Prefetch.PinnedAndRecent) {
        live.filterNot { it.pinned }.sortedByDescending { it.activityAt ?: 0.0 }.take(PREFETCH_RECENT)
    } else emptyList()
    return (pinned + recent).distinctBy { it.id }.filter { chat ->
        val saved = savedAt[chat.id] ?: return@filter true
        val active = chat.activityAt?.let { (it * 1000).toLong() } ?: return@filter true
        saved < active
    }
}

/** The policy for how the phone is connected now: [unmetered] (Wi-Fi, Ethernet) or not. */
fun Chats3PrefetchSettings.policyFor(unmetered: Boolean): Chats3Prefetch = if (unmetered) wifi else mobile

/** Whether any background refresh is wanted, so the job is scheduled at all, and whether it needs an unmetered link. */
val Chats3PrefetchSettings.enabled: Boolean get() = wifi != Chats3Prefetch.Off || mobile != Chats3Prefetch.Off
val Chats3PrefetchSettings.wifiOnly: Boolean get() = mobile == Chats3Prefetch.Off

/**
 * Refreshes the device's copy of the chats [prefetchPlan] picks, through the same calls and cache the chat uses when it
 * opens one, so they open with their newest rows when the gateway can't be reached later.
 */
class ChatPrefetcher(private val sessions: SessionsApi, private val cache: OfflineCache) {

    /** Returns how many chats were brought up to date; null when the list couldn't be read. */
    suspend fun run(gateway: GatewayUrl, profile: String?, policy: Chats3Prefetch): Int? {
        if (policy == Chats3Prefetch.Off) return 0
        val list = (sessions.list(gateway, limit = SessionsApi.PAGE_SIZE, profile = profile) as? ApiResult.Success)?.value?.sessions
            ?: return null
        cache.saveList(gateway, profile, SessionListFilter.Recent, list.filterNot { it.archived })
        val saved = cache.savedChats(gateway, profile).toMap()
        var fetched = 0
        for (chat in prefetchPlan(list, policy, saved)) {
            val page = (sessions.messages(gateway, chat.id, limit = ROWS, profile = profile) as? ApiResult.Success)?.value ?: continue
            cache.saveTranscript(gateway, profile, chat.id, page.messages, page.sessionId)
            fetched++
        }
        return fetched
    }

    private companion object {
        const val ROWS = 100
    }
}
