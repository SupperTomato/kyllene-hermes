package dev.hermeskotlin.core.admin

import dev.hermeskotlin.core.chat.boolean
import dev.hermeskotlin.core.chat.int
import dev.hermeskotlin.core.chat.string
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayUrl
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** What `cli.exec` answered: the output and exit code, or why the gateway wouldn't run it. */
data class CliExecResult(val blocked: Boolean, val code: Int, val output: String, val hint: String?)

/**
 * One `hermes <args>` on the gateway's machine (`cli.exec`, tui_gateway/methods_tools.py): run without a terminal,
 * its output captured. The gateway refuses interactive commands (`blocked` with a hint). Never shell syntax: the
 * words go to Hermes's own command line as they are.
 */
class CliExecApi(private val connection: GatewayConnection) {

    suspend fun run(gateway: GatewayUrl, profile: String?, argv: List<String>, timeoutSeconds: Int = TIMEOUT_S): CliExecResult {
        val reply = connection.clientFor(gateway).request("cli.exec", params(argv, profile, timeoutSeconds), timeoutMs = (timeoutSeconds + 30) * 1_000L)
        return parse(reply)
    }

    companion object {
        /** How long the gateway lets a command run, as other clients ask. */
        const val TIMEOUT_S = 120

        internal fun params(argv: List<String>, profile: String?, timeoutSeconds: Int): JsonObject = buildJsonObject {
            put("argv", JsonArray(argv.map(::JsonPrimitive)))
            put("timeout", timeoutSeconds)
            profile?.let { put("profile", it) }
        }

        fun parse(reply: JsonElement?): CliExecResult {
            val obj = reply as? JsonObject
            return CliExecResult(
                blocked = obj.boolean("blocked") == true,
                code = obj.int("code") ?: -1,
                output = obj.string("output").orEmpty(),
                hint = obj.string("hint")?.takeIf { it.isNotBlank() },
            )
        }

        /**
         * A typed command line as words: split on spaces, a quoted part kept whole (`'…'` or `"…"`), and a leading
         * `hermes` dropped, since the gateway adds it. Empty for a blank line.
         */
        fun argv(line: String): List<String> {
            val words = mutableListOf<String>()
            val current = StringBuilder()
            var quote: Char? = null
            var started = false
            for (c in line.trim()) {
                when {
                    quote != null && c == quote -> quote = null
                    quote != null -> current.append(c)
                    c == '"' || c == '\'' -> { quote = c; started = true }
                    c.isWhitespace() -> if (started || current.isNotEmpty()) {
                        words += current.toString()
                        current.clear()
                        started = false
                    }
                    else -> current.append(c)
                }
            }
            if (started || current.isNotEmpty()) words += current.toString()
            return if (words.firstOrNull() == "hermes") words.drop(1) else words
        }
    }
}

/** The browser the agent's tools drive: whether it's attached to a Chrome over CDP, and where. */
data class BrowserCdpState(val connected: Boolean, val url: String?, val messages: List<String>)

/**
 * Attaching the agent's browser tool to a Chrome already running with remote debugging (`browser.manage`,
 * tui_gateway/methods_tools.py): status, connect to a DevTools endpoint, or disconnect.
 */
class BrowserCdpApi(private val connection: GatewayConnection) {

    suspend fun status(gateway: GatewayUrl, profile: String?): BrowserCdpState = call(gateway, profile, "status", null)

    suspend fun connect(gateway: GatewayUrl, profile: String?, url: String): BrowserCdpState = call(gateway, profile, "connect", url.trim())

    suspend fun disconnect(gateway: GatewayUrl, profile: String?): BrowserCdpState = call(gateway, profile, "disconnect", null)

    private suspend fun call(gateway: GatewayUrl, profile: String?, action: String, url: String?): BrowserCdpState =
        parse(connection.clientFor(gateway).request("browser.manage", params(action, url, profile), timeoutMs = 60_000))

    companion object {
        internal fun params(action: String, url: String?, profile: String?): JsonObject = buildJsonObject {
            put("action", action)
            if (action == "connect") put("url", url) else put("url", kotlinx.serialization.json.JsonNull)
            profile?.let { put("profile", it) }
        }

        fun parse(reply: JsonElement?): BrowserCdpState {
            val obj = reply as? JsonObject
            return BrowserCdpState(
                connected = obj.boolean("connected") == true,
                url = obj.string("url")?.takeIf { it.isNotBlank() },
                messages = (obj?.get("messages") as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content },
            )
        }

        /**
         * Whether [url] looks like a DevTools endpoint the gateway can attach to: `ws://`/`wss://` or `http(s)://`
         * with a host, or a bare `host:port`.
         */
        fun plausibleEndpoint(url: String): Boolean {
            val t = url.trim()
            if (t.isEmpty() || t.any { it.isWhitespace() }) return false
            val rest = Regex("^(wss?|https?)://(.+)$").find(t)?.groupValues?.get(2) ?: return Regex("^[A-Za-z0-9.-]+:\\d{2,5}$").matches(t)
            return rest.isNotEmpty() && !rest.startsWith("/")
        }
    }
}
