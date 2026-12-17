package dev.hermeskotlin.core.proactive

import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * What the proactive assistant keeps on this device: when each chat was last on screen, the recaps and summaries it
 * wrote (so each is written once per state of what it sums up), the ideas feed and what the user said of its cards,
 * the tasks ticked in Inbox reports, the panel source's token, and what the home-screen widgets show.
 */
class ProactiveStore(private val kv: KeyValueStore) {
    private val lock = Mutex()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val _widget = MutableStateFlow<ProactiveWidgetSnapshot?>(null)

    /** What the widgets show, as last written; null until read or written once. */
    val widgetFlow: StateFlow<ProactiveWidgetSnapshot?> = _widget.asStateFlow()

    private suspend fun <T> read(key: String, serializer: KSerializer<T>): T? =
        kv.get(key)?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }

    private suspend fun <T> write(key: String, serializer: KSerializer<T>, value: T) = kv.put(key, json.encodeToString(serializer, value))

    private val longs = MapSerializer(String.serializer(), Long.serializer())
    private val summaries = MapSerializer(String.serializer(), ProactiveSummary.serializer())

    /** When the chat [chatKey] was last on screen here, epoch ms. */
    suspend fun seen(chatKey: String): Long? = lock.withLock { read(SEEN, longs)?.get(chatKey) }

    /** The chat [chatKey] is on screen at [at]: the newest [SEEN_KEPT] are kept. */
    suspend fun markSeen(chatKey: String, at: Long) = lock.withLock {
        val all = (read(SEEN, longs).orEmpty() + (chatKey to at))
        write(SEEN, longs, all.entries.sortedByDescending { it.value }.take(SEEN_KEPT).associate { it.key to it.value })
    }

    suspend fun recap(chatKey: String): ProactiveSummary? = lock.withLock { read(RECAPS, summaries)?.get(chatKey) }

    suspend fun putRecap(chatKey: String, recap: ProactiveSummary) = lock.withLock {
        val all = read(RECAPS, summaries).orEmpty() + (chatKey to recap)
        write(RECAPS, summaries, all.entries.sortedByDescending { it.value.tried }.take(RECAPS_KEPT).associate { it.key to it.value })
    }

    suspend fun overview(gateway: String): ProactiveSummary? = lock.withLock { read("$OVERVIEW$gateway", ProactiveSummary.serializer()) }

    suspend fun putOverview(gateway: String, summary: ProactiveSummary?) = lock.withLock {
        if (summary == null) kv.remove("$OVERVIEW$gateway") else write("$OVERVIEW$gateway", ProactiveSummary.serializer(), summary)
    }

    suspend fun ideas(gateway: String): ProactiveIdeasState = lock.withLock { read("$IDEAS$gateway", ProactiveIdeasState.serializer()) } ?: ProactiveIdeasState()

    suspend fun putIdeas(gateway: String, state: ProactiveIdeasState) = lock.withLock { write("$IDEAS$gateway", ProactiveIdeasState.serializer(), state) }

    /** The task lines ticked in the Inbox report [runKey], by their index among the report's tasks. */
    suspend fun ticks(runKey: String): Map<Int, Boolean> = lock.withLock { read("$TICKS$runKey", MapSerializer(Int.serializer(), Boolean.serializer())) }.orEmpty()

    suspend fun putTicks(runKey: String, ticks: Map<Int, Boolean>) = lock.withLock {
        write("$TICKS$runKey", MapSerializer(Int.serializer(), Boolean.serializer()), ticks)
    }

    /** Until when (epoch ms) the check-ins on [gateway] were paused from the app, to resume them after; 0 for none. */
    suspend fun checkInsPausedUntil(gateway: String): Long = kv.get("$PAUSED$gateway")?.toLongOrNull() ?: 0

    suspend fun setCheckInsPausedUntil(gateway: String, until: Long) =
        if (until <= 0) kv.remove("$PAUSED$gateway") else kv.put("$PAUSED$gateway", until.toString())

    /** The Bearer token sent to a panels web address; kept in the device's store, never in the settings or backups. */
    suspend fun panelToken(): String? = kv.get(PANEL_TOKEN)?.takeIf { it.isNotBlank() }

    suspend fun setPanelToken(token: String?) = if (token.isNullOrBlank()) kv.remove(PANEL_TOKEN) else kv.put(PANEL_TOKEN, token.trim())

    suspend fun widget(): ProactiveWidgetSnapshot? = lock.withLock { read(WIDGET, ProactiveWidgetSnapshot.serializer()) }.also { _widget.value = it }

    /** Changes what the widgets show with [change], from what was kept. */
    suspend fun updateWidget(change: (ProactiveWidgetSnapshot) -> ProactiveWidgetSnapshot): ProactiveWidgetSnapshot = lock.withLock {
        val next = change(read(WIDGET, ProactiveWidgetSnapshot.serializer()) ?: ProactiveWidgetSnapshot())
        write(WIDGET, ProactiveWidgetSnapshot.serializer(), next)
        _widget.value = next
        next
    }

    private companion object {
        const val SEEN = "proactive.seen"
        const val RECAPS = "proactive.recaps"
        const val OVERVIEW = "proactive.overview."
        const val IDEAS = "proactive.ideas."
        const val TICKS = "proactive.ticks."
        const val PANEL_TOKEN = "proactive.panelToken"
        const val WIDGET = "proactive.widget"
        const val PAUSED = "proactive.checkInsPaused."
        const val SEEN_KEPT = 400
        const val RECAPS_KEPT = 80
    }
}

/** A chat as the store keys it: the gateway, the profile and its stored id. */
fun proactiveChatKey(gateway: String, profile: String?, sessionId: String): String = "$gateway|${profile.orEmpty()}|$sessionId"

/** What the home-screen widgets show: the brief's rows and the pinned panel, as last read in the app. */
@Serializable
data class ProactiveWidgetSnapshot(
    val headline: String? = null,
    val rows: List<ProactiveWidgetRow> = emptyList(),
    /** When the brief was written, epoch ms. */
    val briefAt: Long = 0,
    val panel: ProactivePanel? = null,
    /** When the panel was read, epoch ms. */
    val panelAt: Long = 0,
)

/** One row of the brief widget; [warn] draws it in the warning colour (overdue). */
@Serializable
data class ProactiveWidgetRow(val text: String, val detail: String? = null, val warn: Boolean = false)
