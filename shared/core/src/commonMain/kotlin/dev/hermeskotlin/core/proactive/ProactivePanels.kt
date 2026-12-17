package dev.hermeskotlin.core.proactive

import dev.hermeskotlin.core.files.FolderContents
import dev.hermeskotlin.core.files.GatewayFolders
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.media.MediaApi
import dev.hermeskotlin.core.network.ApiResult
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * Home panels: small glanceable tiles that agents, skills and cron jobs publish as one JSON file each
 * ($HERMES_HOME/panels/<id>.json, the home-dashboard plugin's convention): a stat with a trend, a list, a table, text
 * or a progress bar, with when it was updated and when it goes stale. Read from the plugin's route, straight from the
 * folder through the gateway's file routes, or from a web address the user gives. The schema is reimplemented from a
 * published description; invalid panels are skipped, never fatal.
 */

@Serializable
data class ProactivePanelItem(val label: String, val value: String? = null, val url: String? = null)

@Serializable
data class ProactivePanel(
    val id: String,
    val title: String,
    /** stat, list, table, text or progress. */
    val kind: String,
    val subtitle: String? = null,
    /** When it was written, epoch ms; 0 when it didn't say. */
    val updatedAt: Long = 0,
    val value: String? = null,
    val unit: String? = null,
    val trend: String? = null,
    val items: List<ProactivePanelItem> = emptyList(),
    val columns: List<String> = emptyList(),
    val rows: List<List<String>> = emptyList(),
    val text: String? = null,
    /** 0 to 1, for a progress panel. */
    val progress: Double? = null,
    val url: String? = null,
    val source: String? = null,
    val profile: String? = null,
    val staleAfterMinutes: Double? = null,
) {
    /** Past its [staleAfterMinutes] at [now] (epoch ms): drawn dimmed and marked stale. */
    fun stale(now: Long): Boolean = staleAfterMinutes != null && updatedAt > 0 && now - updatedAt > staleAfterMinutes * 60_000

    /** A trend that starts with + reads as up, with - as down; null when it says neither. */
    val trendUp: Boolean? get() = trend?.trim()?.let { if (it.startsWith("+")) true else if (it.startsWith("-") || it.startsWith("−")) false else null }

    /** One line for the widget: the value with its unit and trend, else the first item, else the text. */
    val glance: String get() = when (kind) {
        "stat" -> listOfNotNull(value, unit).joinToString(" ") + (trend?.let { "  $it" } ?: "")
        "progress" -> "${((progress ?: 0.0) * 100).toInt()}%" + (subtitle?.let { " · $it" } ?: "")
        "list" -> items.take(3).joinToString(" · ") { listOfNotNull(it.label, it.value).joinToString(": ") }
        "table" -> rows.firstOrNull()?.joinToString(" · ").orEmpty()
        else -> text?.lineSequence()?.firstOrNull().orEmpty()
    }

    companion object {
        val KINDS = setOf("stat", "list", "table", "text", "progress")
    }
}

private val PANEL_ID = Regex("[a-z0-9][a-z0-9._-]{0,63}")

/** The panels in a body: `{"panels": [...]}`, `{"data": [...]}` or a bare list; one panel object alone counts too. */
fun parseProactivePanels(body: String): List<ProactivePanel> {
    val root = runCatching { Json.parseToJsonElement(body) }.getOrNull() ?: return emptyList()
    val list = when (root) {
        is JsonArray -> root
        is JsonObject -> (root["panels"] as? JsonArray) ?: (root["data"] as? JsonArray) ?: JsonArray(listOf(root))
        else -> return emptyList()
    }
    return list.mapNotNull { (it as? JsonObject)?.let(::panelOf) }.distinctBy { it.id }
}

internal fun panelOf(o: JsonObject): ProactivePanel? {
    val id = o.str("id")?.takeIf { PANEL_ID.matches(it) } ?: return null
    val title = o.str("title")?.take(80) ?: return null
    val kind = o.str("kind")?.lowercase()?.takeIf { it in ProactivePanel.KINDS } ?: return null
    val value = (o["value"] as? JsonPrimitive)?.content?.takeIf { it != "null" }
    val explicit = o["progress"].num() ?: if (kind == "progress") value?.toDoubleOrNull() else null
    val progress = explicit?.let { if (it > 1.0) it / 100.0 else it }?.coerceIn(0.0, 1.0)
    return ProactivePanel(
        id = id,
        title = title,
        kind = kind,
        subtitle = o.str("subtitle"),
        updatedAt = proactiveTimeMillis(o["updated_at"]),
        value = value,
        unit = o.str("unit"),
        trend = ((o["trend"] ?: o["delta"]) as? JsonPrimitive)?.content?.takeIf { it != "null" && it.isNotBlank() },
        items = (o["items"] as? JsonArray).orEmpty().take(50).mapNotNull { item ->
            val i = item as? JsonObject ?: return@mapNotNull null
            val label = i.str("label") ?: return@mapNotNull null
            ProactivePanelItem(label, (i["value"] as? JsonPrimitive)?.content?.takeIf { it != "null" }, webLink(i.str("url")))
        },
        columns = (o["columns"] as? JsonArray).orEmpty().take(8).map { (it as? JsonPrimitive)?.content.orEmpty() },
        rows = (o["rows"] as? JsonArray).orEmpty().take(50).mapNotNull { row ->
            (row as? JsonArray)?.take(8)?.map { cell -> (cell as? JsonPrimitive)?.content?.takeIf { it != "null" }.orEmpty() }
        },
        text = o.str("text"),
        progress = progress,
        url = webLink(o.str("url") ?: o.str("link")),
        source = o.str("source"),
        profile = o.str("profile"),
        staleAfterMinutes = o["stale_after_minutes"].num(),
    )
}

/** Only http(s) links are kept. */
private fun webLink(url: String?): String? = url?.takeIf { it.startsWith("https://") || it.startsWith("http://") }

/** An ISO 8601 time (with `Z` or an offset), or epoch seconds or milliseconds, as epoch ms; 0 when it can't be read. */
fun proactiveTimeMillis(value: JsonElement?): Long {
    val raw = (value as? JsonPrimitive)?.content?.trim() ?: return 0
    raw.toDoubleOrNull()?.let { n -> return if (n > 1e12) n.toLong() else (n * 1000).toLong() }
    return runCatching { kotlin.time.Instant.parse(raw).toEpochMilliseconds() }.getOrDefault(0)
}

/** Where the panels came from, and what went wrong if none came. */
sealed interface ProactivePanelsResult {
    data class Loaded(val panels: List<ProactivePanel>, val from: ProactivePanelSource) : ProactivePanelsResult

    /** Nothing answered: the plugin isn't installed, the folder isn't there, and no address is set. */
    data object NoSource : ProactivePanelsResult

    data class Failed(val message: String) : ProactivePanelsResult
}

/**
 * Reads panels. [plugin] is the dashboard plugin route (signed in as any gateway call); [folder] lists and reads the
 * gateway folder; [url] reads a web address with an optional Bearer token. Auto tries the plugin, then the folder.
 */
class ProactivePanelsReader(
    private val plugin: suspend (GatewayUrl) -> ApiResult<String>,
    private val folderList: suspend (GatewayUrl, String) -> FolderContents?,
    private val readText: suspend (GatewayUrl, String) -> String?,
    private val url: suspend (String, String?) -> ApiResult<String>,
) {
    suspend fun read(gateway: GatewayUrl, source: ProactivePanelSource, folder: String, address: String, token: String?): ProactivePanelsResult {
        if (source == ProactivePanelSource.Url) {
            if (address.isBlank()) return ProactivePanelsResult.NoSource
            return when (val got = url(address.trim(), token)) {
                is ApiResult.Success -> ProactivePanelsResult.Loaded(parseProactivePanels(got.value), ProactivePanelSource.Url)
                is ApiResult.Failed -> ProactivePanelsResult.Failed("${got.status} ${got.message}")
                is ApiResult.Unavailable -> ProactivePanelsResult.Failed(got.message)
                else -> ProactivePanelsResult.Failed(got.toString())
            }
        }
        if (source == ProactivePanelSource.Plugin || source == ProactivePanelSource.Auto) {
            when (val got = plugin(gateway)) {
                is ApiResult.Success -> return ProactivePanelsResult.Loaded(parseProactivePanels(got.value), ProactivePanelSource.Plugin)
                is ApiResult.Unavailable -> if (source == ProactivePanelSource.Plugin) return ProactivePanelsResult.Failed(got.message)
                else -> if (source == ProactivePanelSource.Plugin) return ProactivePanelsResult.NoSource
            }
        }
        val listed = folderList(gateway, folder) ?: return ProactivePanelsResult.NoSource
        if (listed.problem != null) return ProactivePanelsResult.NoSource
        val files = listed.entries.filter { !it.dir && it.name.endsWith(".json") }.take(MAX_FILES)
        val panels = files.mapNotNull { file -> readText(gateway, file.path)?.let(::parseProactivePanels)?.firstOrNull() }
        return ProactivePanelsResult.Loaded(panels, ProactivePanelSource.Folder)
    }

    companion object {
        const val PLUGIN_ROUTE = "api/plugins/home-dashboard/panels"
        private const val MAX_FILES = 40

        /** The reader the app uses: the gateway's signed-in client for its own routes, [outside] for a web address. */
        fun forGateway(client: HttpClient, outside: HttpClient, folders: GatewayFolders, media: MediaApi): ProactivePanelsReader = ProactivePanelsReader(
            plugin = { gateway -> getText(client, gateway.resolve(PLUGIN_ROUTE), null) },
            folderList = { gateway, dir -> runCatching { folders.list(gateway, null, dir) }.getOrNull() },
            readText = { gateway, path -> (media.readText(gateway, path) as? ApiResult.Success)?.value?.takeIf { !it.binary }?.text },
            url = { address, token -> getText(outside, address, token) },
        )

        private suspend fun getText(client: HttpClient, address: String, token: String?): ApiResult<String> = try {
            val response = client.get(address) { token?.let { header("Authorization", "Bearer $it") } }
            if (response.status.isSuccess()) ApiResult.Success(response.bodyAsText())
            else ApiResult.Failed(response.status.value, response.status.description)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ApiResult.Unavailable(e.message ?: "Couldn't reach it")
        }
    }
}
