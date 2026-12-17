package dev.hermeskotlin.core.sessions

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.apiCall
import dev.hermeskotlin.core.network.map
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.http.encodeURLPathPart
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Clock

/**
 * What `GET /api/sessions/{id}` says about a chat's latest activity. A turn that runs in another Hermes process on the
 * same profile (Hermes Desktop's own backend, the CLI) stamps [lastActivityAt] and [lastActivityDescription] in the
 * shared session store, and clears the description when it ends; this gateway's socket hears nothing of it.
 */
@Serializable
data class SessionActivity(
    @SerialName("last_activity_at") val lastActivityAt: Double? = null,
    @SerialName("last_activity_description") val lastActivityDescription: String? = null,
    @SerialName("message_count") val messageCount: Int? = null,
)

/**
 * A turn running elsewhere: what it said it is doing, and how many messages the chat had when last read. Its stamp's
 * time is left out, so a turn that only stamps again reads as the same.
 */
data class ElsewhereTurn(val description: String, val messageCount: Int?)

/**
 * The turn [activity] shows running, or null: a description is stamped and its stamp is under [ELSEWHERE_STALE_SECONDS]
 * old at [nowSeconds] (a process that died mid-turn leaves its last description behind).
 */
fun elsewhereTurn(activity: SessionActivity, nowSeconds: Double): ElsewhereTurn? {
    val description = activity.lastActivityDescription?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val at = activity.lastActivityAt ?: return null
    if (nowSeconds - at > ELSEWHERE_STALE_SECONDS) return null
    return ElsewhereTurn(description, activity.messageCount)
}

/** How old a stamped activity can be and still count as a running turn: a long tool call stamps none for a while. */
const val ELSEWHERE_STALE_SECONDS = 900.0

/** Reads a stored chat's activity, for [ElsewhereTurns]. */
class SessionActivityApi(private val client: HttpClient) {
    suspend fun activity(url: GatewayUrl, sessionId: String, profile: String? = null): ApiResult<SessionActivity> =
        apiCall {
            client.get(url.resolve("api/sessions/${sessionId.encodeURLPathPart()}")) {
                if (profile != null) parameter("profile", profile)
            }
        }.map { it.body<SessionActivity>() }
}

/**
 * Follows a stored chat for a turn that another Hermes process runs. While the chat is idle here ([runningHere] false),
 * it reads the chat's activity every [idleMillis]; once a turn shows, every [busyMillis] until it ends. Emits the turn
 * (null when there is none), and only when it changes.
 */
class ElsewhereTurns(
    private val api: SessionActivityApi,
    private val clock: Clock = Clock.System,
    private val busyMillis: Long = BUSY_MILLIS,
    private val idleMillis: Long = IDLE_MILLIS,
) {
    fun follow(url: GatewayUrl, sessionId: String, profile: String?, runningHere: () -> Boolean): Flow<ElsewhereTurn?> = flow {
        var turn: ElsewhereTurn? = null
        while (true) {
            if (runningHere()) {
                turn = null
            } else {
                val read = api.activity(url, sessionId, profile)
                // A read that fails keeps what was known, so one dropped poll doesn't flash the line away.
                if (read is ApiResult.Success) turn = elsewhereTurn(read.value, clock.now().toEpochMilliseconds() / 1000.0)
                else if (read is ApiResult.Failed) turn = null
            }
            emit(turn)
            delay(if (turn != null) busyMillis else idleMillis)
        }
    }.distinctUntilChanged()

    companion object {
        const val BUSY_MILLIS = 4_000L
        const val IDLE_MILLIS = 30_000L
    }
}
