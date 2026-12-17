package dev.hermeskotlin.core.plugins

import dev.hermeskotlin.core.chat.TurnStat
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.network.apiCall
import dev.hermeskotlin.core.network.map
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A turn as the plugin wrote it (`GET /api/plugins/turn-stats/turns`). */
@Serializable
private data class TurnStatsRow(
    @SerialName("ended_at") val endedAt: Double = 0.0,
    val input: Long = 0,
    val output: Long = 0,
    val reasoning: Long = 0,
    val calls: Long = 0,
    val seconds: Double = 0.0,
    val settled: Boolean = false,
)

@Serializable
private data class TurnStatsPage(val turns: List<TurnStatsRow> = emptyList())

/**
 * The gateway's turn-stats plugin's route, read only: what each finished turn of a chat took, kept on the gateway.
 * Hermes counts tokens per session, so without it a reply read back later has no numbers. A gateway without the
 * plugin answers 404, which reads as no turns. Nothing here installs or enables anything on the gateway.
 */
class TurnStatsApi(private val client: HttpClient) {

    /** The chat's finished turns, oldest first; an error or none when the gateway has no plugin or nothing kept. */
    suspend fun turns(url: GatewayUrl, storedSessionId: String, profile: String?): ApiResult<List<TurnStat>> = apiCall {
        client.get(url.resolve("api/plugins/$PLUGIN/turns")) {
            parameter("session_id", storedSessionId)
            profile?.let { parameter("profile", it) }
        }
    }.map { response -> parseTurnStats(response.bodyAsText()) }

    companion object {
        const val PLUGIN = "turn-stats"
    }
}

/** The plugin's page as turns; a `null` field reads as its default, a turn without an end is left out. */
internal fun parseTurnStats(body: String): List<TurnStat> =
    lenientJson.decodeFromString<TurnStatsPage>(body).turns.filter { it.endedAt > 0 }.map {
        TurnStat(
            endedAt = it.endedAt, input = it.input, output = it.output, reasoning = it.reasoning, calls = it.calls,
            seconds = it.seconds.takeIf { s -> s >= 0 } ?: 0.0, settled = it.settled,
        )
    }

private val lenientJson = Json(HermesJson) { coerceInputValues = true }
