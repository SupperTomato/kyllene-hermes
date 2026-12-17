package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.cache.OfflineCache
import dev.hermeskotlin.core.chat.extractReplyMedia
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.media.MediaType
import dev.hermeskotlin.core.sessions.SessionListFilter
import dev.hermeskotlin.core.sessions.SessionMessage
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * One audio clip Hermes sent in a reply: [name] at [source] (a gateway path or a link) in chat [sessionId] ([chatTitle]),
 * sent at [at] (epoch seconds; null when the row has no time). [key] tells it apart across chats.
 */
data class RecentAudioItem(
    val key: String,
    val sessionId: String,
    val chatTitle: String?,
    val name: String,
    val source: String,
    val at: Double?,
)

/**
 * The audio replies of the most recently active chats, newest first (after hermes-wristbound's AudioInbox, MIT): the
 * [maxSessions] chats last active, the last [maxRows] rows of each, the clips in Hermes's replies (never the user's own
 * recordings), at most [maxItems]. [rows] gives a chat's rows as this device last saw them.
 */
fun recentAudioItems(
    sessions: List<SessionSummary>,
    rows: (String) -> List<SessionMessage>?,
    maxSessions: Int = 12,
    maxRows: Int = 60,
    maxItems: Int = 30,
): List<RecentAudioItem> = sessions
    .sortedByDescending { it.lastActive ?: it.startedAt ?: 0.0 }
    .take(maxSessions)
    .flatMap { session ->
        rows(session.id).orEmpty().takeLast(maxRows)
            .filter { it.role == "assistant" && !it.isHidden }
            .flatMap { row ->
                extractReplyMedia(row.text).second
                    .filter { it.mediaType == MediaType.Audio }
                    .map { clip ->
                        RecentAudioItem(
                            key = "${session.id}\n${row.id ?: row.timestamp ?: 0}\n${clip.source}",
                            sessionId = session.id,
                            chatTitle = session.title?.takeIf { it.isNotBlank() },
                            name = clip.name,
                            source = clip.source,
                            at = row.timestamp ?: session.lastActive,
                        )
                    }
            }
    }
    .distinctBy { it.key }
    .sortedByDescending { it.at ?: 0.0 }
    .take(maxItems)

/** [gateway]'s recent audio for [profile], from the chats saved on this device, so it shows at once and offline. */
suspend fun recentAudio(cache: OfflineCache, gateway: GatewayUrl, profile: String?): List<RecentAudioItem> {
    val sessions = cache.savedList(gateway, profile, SessionListFilter.Recent)?.sessions.orEmpty()
    val recent = sessions.sortedByDescending { it.lastActive ?: it.startedAt ?: 0.0 }.take(12)
    val rows = recent.associate { it.id to cache.savedTranscript(gateway, profile, it.id)?.rows }
    return recentAudioItems(recent, { rows[it] })
}

/** The recent-audio clips already played, so the rest show as new; kept on this device, at most [max]. */
class RecentAudioHeard(private val store: KeyValueStore, private val max: Int = 300) {
    private val mutex = Mutex()
    private var loaded = false
    private val _heard = MutableStateFlow<List<String>>(emptyList())
    val heard: StateFlow<List<String>> = _heard.asStateFlow()

    suspend fun refresh(): List<String> = mutex.withLock { load() }

    suspend fun played(key: String) = mutex.withLock {
        val now = load().filter { it != key } + key
        _heard.value = now.takeLast(max)
        runCatching { store.put(KEY, Json.encodeToString(ListSerializer(String.serializer()), _heard.value)) }
    }

    private suspend fun load(): List<String> {
        if (!loaded) {
            loaded = true
            _heard.value = runCatching { store.get(KEY)?.let { Json.decodeFromString(ListSerializer(String.serializer()), it) } }.getOrNull().orEmpty()
        }
        return _heard.value
    }

    companion object {
        const val KEY = "voice_output3.recent_audio_heard"
    }
}
