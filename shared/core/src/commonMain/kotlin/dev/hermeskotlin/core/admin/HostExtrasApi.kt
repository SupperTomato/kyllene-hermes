package dev.hermeskotlin.core.admin

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import io.ktor.client.HttpClient
import io.ktor.client.request.parameter
import io.ktor.http.encodeURLPathPart
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** One temperature sensor on a GPU, with the fixed range a bar draws it on and the driver's slowdown point. */
@Serializable
data class GpuSensor(
    val name: String = "",
    val celsius: Double? = null,
    @SerialName("scale_min") val scaleMin: Double = 0.0,
    @SerialName("scale_max") val scaleMax: Double = 110.0,
    @SerialName("slowdown_celsius") val slowdownCelsius: Double? = null,
) {
    /** Where [celsius] sits on the bar, 0 to 1; null without a reading. */
    val fraction: Float? get() = celsius?.let { ((it - scaleMin) / (scaleMax - scaleMin).coerceAtLeast(1.0)).coerceIn(0.0, 1.0).toFloat() }

    /** At or past the slowdown point (or within 5 °C of it). */
    val nearSlowdown: Boolean get() = celsius != null && slowdownCelsius != null && celsius >= slowdownCelsius - 5
}

@Serializable
data class GpuCard(
    val id: String = "",
    val vendor: String = "",
    val index: String = "",
    val name: String = "",
    @SerialName("bus_id") val busId: String = "",
    @SerialName("sampled_at") val sampledAt: Double? = null,
    /** The last good reading, kept while the tool fails. */
    val stale: Boolean = false,
    val sensors: List<GpuSensor> = emptyList(),
)

/** The host's GPUs' temperatures (`GET /gpu`), sampled on the host at most every [refreshSeconds]. */
@Serializable
data class GpuTelemetry(
    @SerialName("checked_at") val checkedAt: Double? = null,
    @SerialName("refresh_seconds") val refreshSeconds: Int = 15,
    val cards: List<GpuCard> = emptyList(),
    val errors: List<String> = emptyList(),
)

/** Whether the host is kept from sleeping, and how (`systemd-inhibit`, `caffeinate`…). */
@Serializable
data class HostAwake(
    val awake: Boolean = false,
    val mechanism: String? = null,
    /** The host has a way to do it; false on a system the plugin can't hold awake. */
    val supported: Boolean = true,
    val error: String? = null,
)

/**
 * The gateway machine itself, through the `kyllene-host` dashboard plugin (a patch in this port's notes; stock Hermes
 * has no such routes): its GPUs' temperatures and keeping it awake. A 404 means the plugin isn't installed, and the
 * app shows nothing for it.
 */
class HostExtrasApi(client: HttpClient) : AdminRest(client) {

    suspend fun gpu(url: GatewayUrl): ApiResult<GpuTelemetry> = getJson(url, path("gpu"), null)

    suspend fun awake(url: GatewayUrl): ApiResult<HostAwake> = getJson(url, path("awake"), null)

    suspend fun setAwake(url: GatewayUrl, awake: Boolean): ApiResult<HostAwake> =
        sendJson<JsonObject, HostAwake>(url, Verb.Post, path("awake"), null, buildJsonObject { put("awake", awake) })

    companion object {
        const val PLUGIN = "kyllene-host"
        private fun path(route: String) = "api/plugins/$PLUGIN/$route"
    }
}
