package dev.hermeskotlin.core.desktop4

import dev.hermeskotlin.core.admin.AdminRest
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.transport.TransportSsh
import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/** The most text (UTF-8 bytes) sent to the gateway PC: over SSH it travels inside the command, as base64. */
const val HOST_CLIPBOARD_SEND_MAX = 64 * 1024

/** The most text (UTF-8 bytes) taken from the gateway PC's clipboard. */
const val HOST_CLIPBOARD_FETCH_MAX = 256 * 1024

/** Why a clipboard transfer with the gateway PC didn't happen. */
enum class HostClipboardFailure {
    /** Neither way in is there: no luna-screen plugin with clipboard support, and no SSH host with a trusted key. */
    NoWay,

    /** This device's clipboard has no text. */
    PhoneEmpty,

    /** More than [HOST_CLIPBOARD_SEND_MAX] / [HOST_CLIPBOARD_FETCH_MAX]. */
    TooLarge,

    /** No answer from the gateway PC (network, sshd, host key, a timeout). */
    Unreachable,

    /** Nobody is logged in to the gateway PC's graphical session. */
    NoSession,

    /** wl-clipboard (or xclip) isn't installed there. */
    NoTool,

    /** The gateway PC's clipboard is empty. */
    DesktopEmpty,

    /** The gateway PC's clipboard holds something other than text (an image, a file). */
    NotText,

    /** The copy or paste program failed otherwise. */
    Failed,
}

/** A transfer that failed: [detail] is the host's or the connection's own words, when there were any. */
class HostClipboardException(val kind: HostClipboardFailure, val detail: String = "") :
    Exception("${kind.name}${if (detail.isBlank()) "" else ": $detail"}")

/** Which way the text went. */
enum class HostClipboardDirection { ToDesktop, FromDesktop }

/** Which way in a transfer used. */
enum class HostClipboardRoute { Plugin, Ssh }

/** What an SSH command printed and how it ended ([exitCode] null when the host didn't say). */
data class HostClipboardRun(val exitCode: Int?, val output: String, val error: String = "")

/** Runs one command on a gateway's SSH host (JVM side: an exec channel over [TransportSsh], hostClipboardSsh). */
fun interface HostClipboardSsh {
    /** Throws an IOException (or one of the SSH connector's) when the host can't be reached. */
    suspend fun run(ssh: TransportSsh, command: String, maxOutputBytes: Int): HostClipboardRun
}

// --- The commands, over SSH ---
// Adapted from csakos1/delve-app (MIT) lib/terminal/desktop_clipboard.dart.

/** The commands' own exit codes. */
internal const val HOST_CLIP_EXIT_NO_SESSION = 40
internal const val HOST_CLIP_EXIT_NO_TOOL = 41
internal const val HOST_CLIP_EXIT_EMPTY = 43
internal const val HOST_CLIP_EXIT_NOT_TEXT = 45

/**
 * An SSH command gets `XDG_RUNTIME_DIR` from PAM but not the Wayland session's name: the socket in the runtime folder
 * tells it (`wayland-1`; not its lock file or another program's `wayland-1-….sock`). Plain POSIX: the login shell
 * may be zsh or dash.
 */
private const val HOST_CLIP_SESSION =
    "export XDG_RUNTIME_DIR=\"\${XDG_RUNTIME_DIR:-/run/user/\$(id -u)}\"; " +
        "if [ -z \"\${WAYLAND_DISPLAY:-}\" ]; then " +
        "WAYLAND_DISPLAY=\$(ls \"\$XDG_RUNTIME_DIR\" 2>/dev/null | grep -E '^wayland-[0-9]+\$' | head -n 1); " +
        "export WAYLAND_DISPLAY; fi; " +
        "[ -n \"\$WAYLAND_DISPLAY\" ] || exit 40; " +
        "[ -S \"\$XDG_RUNTIME_DIR/\$WAYLAND_DISPLAY\" ] || [ -S \"\$WAYLAND_DISPLAY\" ] || exit 40; "

private fun hostClipPrelude(tool: String) = "${HOST_CLIP_SESSION}command -v $tool >/dev/null 2>&1 || exit $HOST_CLIP_EXIT_NO_TOOL; "

/**
 * Puts [text] on the gateway PC's clipboard. wl-copy stays in the background to serve it: with its output left on the
 * channel the command never ends, hence the redirect. The type is named, or wl-copy would guess one from the text.
 * The text goes as base64 inside single quotes, so nothing in it is read by the shell.
 */
@OptIn(ExperimentalEncodingApi::class)
fun hostClipboardSendCommand(text: String): String =
    hostClipPrelude("wl-copy") +
        "printf %s '${Base64.encode(text.encodeToByteArray())}' | base64 -d | wl-copy -t text/plain >/dev/null 2>&1"

/**
 * Prints the gateway PC's clipboard when it offers text, at most [max] bytes and one more (so too much shows).
 * Without the look at the types, wl-paste would print an image's bytes with exit 0.
 */
fun hostClipboardFetchCommand(max: Int = HOST_CLIPBOARD_FETCH_MAX): String =
    hostClipPrelude("wl-paste") +
        "t=\$(wl-paste -l 2>&1) || { case \"\$t\" in *\"Nothing is copied\"*) exit 43 ;; esac; " +
        "printf '%s\\n' \"\$t\" >&2; exit 44; }; " +
        "printf '%s\\n' \"\$t\" | grep -q '^text/plain' || exit 45; " +
        "wl-paste -n | head -c ${max + 1}"

/** What an SSH command's exit code says went wrong; null when it went through. */
internal fun hostClipboardCheck(run: HostClipboardRun) {
    val kind = when (run.exitCode) {
        null, 0 -> null
        HOST_CLIP_EXIT_NO_SESSION -> HostClipboardFailure.NoSession
        HOST_CLIP_EXIT_NO_TOOL -> HostClipboardFailure.NoTool
        HOST_CLIP_EXIT_EMPTY -> HostClipboardFailure.DesktopEmpty
        HOST_CLIP_EXIT_NOT_TEXT -> HostClipboardFailure.NotText
        else -> HostClipboardFailure.Failed
    } ?: return
    val said = run.error.lineSequence().firstOrNull()?.trim().orEmpty()
    throw HostClipboardException(kind, said.ifEmpty { "exit ${run.exitCode}" })
}

// --- The plugin route ---

/** What the `luna-screen` plugin says of the gateway PC's clipboard (`GET /health`, version 2 on). */
@Serializable
data class HostClipboardHealth(
    val status: String = "",
    /** `wayland` or `x11` when the plugin can reach the gateway PC's clipboard; `unavailable`, or empty before version 2. */
    val clipboard: String = "",
    val version: Int = 0,
) {
    val supported: Boolean get() = clipboard == "wayland" || clipboard == "x11"
}

@Serializable
data class HostClipboardText(val text: String = "")

/**
 * The gateway PC's clipboard through the `luna-screen` gateway plugin's `/clipboard` routes (server-patches/
 * port4-desktop4, on top of port4-screen4's Copy plugin). A plugin without them answers 404, or a health without
 * `clipboard`, and the app says what's missing.
 */
class HostClipboardPluginApi(client: HttpClient) : AdminRest(client) {
    suspend fun health(url: GatewayUrl): ApiResult<HostClipboardHealth> = getJson(url, path("health"), null)

    suspend fun read(url: GatewayUrl): ApiResult<HostClipboardText> = getJson(url, path("clipboard"), null)

    suspend fun write(url: GatewayUrl, text: String): ApiResult<JsonObject> =
        sendJson<JsonObject, JsonObject>(url, Verb.Post, path("clipboard"), null, buildJsonObject { put("text", text) })

    companion object {
        private fun path(route: String) = "api/plugins/luna-screen/$route"
    }
}

/** How each way in answers, for the page to say what's there. */
data class HostClipboardWays(val plugin: Boolean, val ssh: Boolean)

/**
 * Text between this device's clipboard and the gateway PC's, one tap at a time (nothing moves by itself: the PC's
 * clipboard may hold a password). Through the `luna-screen` plugin's clipboard routes when the gateway has them,
 * else over the gateway's SSH way in (a host whose key the user trusted) with wl-copy and wl-paste, as delve's DA1
 * does. Nothing is kept on disk.
 */
class HostClipboard(
    private val plugin: HostClipboardPluginApi?,
    private val ssh: HostClipboardSsh?,
    /** The SSH way in saved for a gateway (ReachStore's transport settings), if any. */
    private val sshOf: suspend (gateway: String) -> TransportSsh?,
) {
    /** The SSH host to use for [gateway]: one with a trusted key. */
    suspend fun sshFor(gateway: String): TransportSsh? = runCatching { sshOf(gateway) }
        .getOrNull()?.takeIf { it.hostKey != null && it.host.isNotBlank() && ssh != null }

    /** Whether the plugin route answers with clipboard support. */
    suspend fun pluginSupported(url: GatewayUrl): Boolean {
        val api = plugin ?: return false
        return (api.health(url) as? ApiResult.Success)?.value?.supported == true
    }

    suspend fun ways(gateway: String, url: GatewayUrl): HostClipboardWays =
        HostClipboardWays(plugin = pluginSupported(url), ssh = sshFor(gateway) != null)

    /** Puts [text] on the gateway PC's clipboard; the way it went. Throws [HostClipboardException]. */
    suspend fun send(gateway: String, url: GatewayUrl, text: String): HostClipboardRoute {
        if (text.isEmpty()) throw HostClipboardException(HostClipboardFailure.PhoneEmpty)
        if (text.encodeToByteArray().size > HOST_CLIPBOARD_SEND_MAX) {
            throw HostClipboardException(HostClipboardFailure.TooLarge, "${HOST_CLIPBOARD_SEND_MAX / 1024}")
        }
        if (pluginSupported(url)) {
            pluginOutcome(plugin!!.write(url, text))
            return HostClipboardRoute.Plugin
        }
        val host = sshFor(gateway) ?: throw HostClipboardException(HostClipboardFailure.NoWay)
        hostClipboardCheck(runSsh(host, hostClipboardSendCommand(text), 4096))
        return HostClipboardRoute.Ssh
    }

    /** The text on the gateway PC's clipboard, and the way it came. Throws [HostClipboardException]. */
    suspend fun fetch(gateway: String, url: GatewayUrl): Pair<String, HostClipboardRoute> {
        val (text, route) = if (pluginSupported(url)) {
            pluginOutcome(plugin!!.read(url)).text to HostClipboardRoute.Plugin
        } else {
            val host = sshFor(gateway) ?: throw HostClipboardException(HostClipboardFailure.NoWay)
            val run = runSsh(host, hostClipboardFetchCommand(), HOST_CLIPBOARD_FETCH_MAX + 1)
            hostClipboardCheck(run)
            run.output to HostClipboardRoute.Ssh
        }
        if (text.encodeToByteArray().size > HOST_CLIPBOARD_FETCH_MAX) {
            throw HostClipboardException(HostClipboardFailure.TooLarge, "${HOST_CLIPBOARD_FETCH_MAX / 1024}")
        }
        if (text.isEmpty()) throw HostClipboardException(HostClipboardFailure.DesktopEmpty)
        return text to route
    }

    private suspend fun runSsh(host: TransportSsh, command: String, max: Int): HostClipboardRun = try {
        ssh!!.run(host, command, max)
    } catch (e: CancellationException) {
        throw e
    } catch (e: HostClipboardException) {
        throw e
    } catch (e: Exception) {
        throw HostClipboardException(HostClipboardFailure.Unreachable, e.message.orEmpty())
    }

    private fun <T> pluginOutcome(result: ApiResult<T>): T = when (result) {
        is ApiResult.Success -> result.value
        is ApiResult.Failed -> hostClipboardPluginFailure(result.status).let { kind ->
            throw HostClipboardException(kind, if (kind == HostClipboardFailure.TooLarge) "${HOST_CLIPBOARD_FETCH_MAX / 1024}" else result.message)
        }
        is ApiResult.Unavailable -> throw HostClipboardException(HostClipboardFailure.Unreachable, result.message)
        else -> throw HostClipboardException(HostClipboardFailure.Unreachable, result.toString())
    }
}

/** The plugin's HTTP statuses, as the SSH commands' exit codes say the same things. */
internal fun hostClipboardPluginFailure(status: Int): HostClipboardFailure = when (status) {
    409 -> HostClipboardFailure.NoSession
    501 -> HostClipboardFailure.NoTool
    422 -> HostClipboardFailure.DesktopEmpty
    415 -> HostClipboardFailure.NotText
    413 -> HostClipboardFailure.TooLarge
    404 -> HostClipboardFailure.NoWay
    else -> HostClipboardFailure.Failed
}
