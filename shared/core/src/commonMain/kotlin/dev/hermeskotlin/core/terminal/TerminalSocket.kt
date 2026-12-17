package dev.hermeskotlin.core.terminal

import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.auth.WsTicket
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.apiCall
import dev.hermeskotlin.core.network.map
import dev.hermeskotlin.core.rpc.HandshakeRejectedException
import dev.hermeskotlin.core.rpc.TransportClosedException
import dev.hermeskotlin.core.rpc.handshakeStatus
import dev.hermeskotlin.core.rpc.ticketProtocols
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.http.HttpHeaders
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readBytes
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.koin.dsl.module

/** A frame from a terminal socket: the program's output (binary) or the gateway's text (metadata, a start failure). */
sealed interface TerminalFrame {
    class Text(val text: String) : TerminalFrame
    class Binary(val bytes: ByteArray) : TerminalFrame
}

/** One terminal socket. [incoming] ends by throwing [TransportClosedException] with the gateway's close code. */
interface TerminalSocket {
    val incoming: Flow<TerminalFrame>
    suspend fun send(text: String)
    suspend fun close(code: Short = CloseReason.Codes.NORMAL.code, reason: String = "")
}

/** Which of the gateway's terminal sockets. */
enum class TerminalKind {
    /** `/api/pty`: Hermes' own terminal UI (`hermes --tui`), resuming a chat when one is named. Ends with its socket. */
    Tui,

    /** `/api/host-terminal`: a login shell on the gateway computer, kept 15 minutes after its socket drops. */
    HostShell,
}

/** How to open a terminal socket. */
data class TerminalDial(
    val kind: TerminalKind,
    val cols: Int,
    val rows: Int,
    val profile: String? = null,
    /** Tui: the chat's session to resume. */
    val resume: String? = null,
    /** HostShell: the shell to attach to again (`terminalId` from its metadata). */
    val attach: String? = null,
    /** HostShell: end the shell [attach] names (`action=close`). */
    val closeShell: Boolean = false,
)

/** The gateway refused a terminal before it opened. */
class TerminalRefusedException(val reason: TerminalRefusal, message: String? = null) : Exception(message ?: reason.name)

enum class TerminalRefusal {
    /** No such socket or ticket route on this gateway (HTTP 404), or its host terminal is off. */
    NotSupported,

    /** The sign-in didn't open it (401 / 4401). */
    SignIn,

    /** The gateway turned it away (403 / 4403 / 4408). */
    Forbidden,

    /** The network or the gateway failed. */
    Unreachable,
}

/**
 * Opens the gateway's terminal sockets with the app's own sign-in: a single-use ticket in the subprotocol list, never
 * in the URL, as its other sockets. The chat's TUI (`/api/pty`) takes the same ticket as the chat socket
 * (`/api/auth/ws-ticket`); the host shell (`/api/host-terminal`) opens only with a ticket minted for it
 * (`POST /api/webapp/socket-ticket?socket=host-terminal`, hermes_cli/web_routers/webapp.py).
 */
class TerminalGateway(
    private val mintTicket: suspend (GatewayUrl, TerminalKind) -> ApiResult<String>,
    private val dial: suspend (GatewayUrl, TerminalDial, String) -> TerminalSocket,
) {
    suspend fun open(url: GatewayUrl, how: TerminalDial): TerminalSocket {
        val ticket = when (val minted = mintTicket(url, how.kind)) {
            is ApiResult.Success -> minted.value
            ApiResult.SessionExpired, ApiResult.InvalidCredentials -> throw TerminalRefusedException(TerminalRefusal.SignIn)
            is ApiResult.Failed -> throw TerminalRefusedException(
                when (minted.status) {
                    404, 405 -> TerminalRefusal.NotSupported
                    401 -> TerminalRefusal.SignIn
                    403 -> TerminalRefusal.Forbidden
                    else -> TerminalRefusal.Unreachable
                },
                minted.message,
            )
            is ApiResult.Unavailable -> throw TerminalRefusedException(TerminalRefusal.Unreachable, minted.message)
            ApiResult.RateLimited -> throw TerminalRefusedException(TerminalRefusal.Unreachable)
        }
        return try {
            dial(url, how, ticket)
        } catch (e: CancellationException) {
            throw e
        } catch (e: HandshakeRejectedException) {
            throw TerminalRefusedException(
                when (e.status) {
                    404 -> TerminalRefusal.NotSupported
                    401 -> TerminalRefusal.SignIn
                    else -> TerminalRefusal.Forbidden
                },
            )
        } catch (e: TerminalRefusedException) {
            throw e
        } catch (e: Exception) {
            throw TerminalRefusedException(TerminalRefusal.Unreachable, e.message)
        }
    }

    companion object {
        /** The resize message both sockets take in place of input (`_RESIZE_RE`, never written to the program). */
        fun resizeFrame(cols: Int, rows: Int): String = "\u001b[RESIZE:$cols;$rows]"

        /** Host-shell metadata frames start with this (`web_host_terminal.META_PREFIX`). */
        const val META_PREFIX = "\u0000HERMES_TERMINAL_META:"
    }
}

/** Mints the ticket [kind] needs: the chat socket's for the TUI, a host-terminal one for the shell. */
internal suspend fun mintTerminalTicket(client: HttpClient, auth: AuthApi, url: GatewayUrl, kind: TerminalKind): ApiResult<String> =
    when (kind) {
        TerminalKind.Tui -> auth.mintWsTicket(url).map { it.ticket }
        TerminalKind.HostShell -> apiCall {
            client.post(url.resolve("api/webapp/socket-ticket")) { parameter("socket", "host-terminal") }
        }.map { it.body<WsTicket>().ticket }
    }

/** Dials [how] on [url] with [ticket] in the subprotocol list. */
internal suspend fun HttpClient.openTerminalSocket(url: GatewayUrl, how: TerminalDial, ticket: String): TerminalSocket {
    val path = if (how.kind == TerminalKind.Tui) "api/pty" else "api/host-terminal"
    val session = try {
        webSocketSession(url.siblingSocketUrl(path)) {
            how.profile?.takeIf { it.isNotBlank() }?.let { parameter("profile", it) }
            when (how.kind) {
                TerminalKind.Tui -> how.resume?.takeIf { it.isNotBlank() }?.let { parameter("resume", it) }
                TerminalKind.HostShell -> {
                    parameter("cols", how.cols)
                    parameter("rows", how.rows)
                    how.attach?.let { parameter("attach", it) }
                    if (how.closeShell) parameter("action", "close")
                }
            }
            header(HttpHeaders.SecWebSocketProtocol, ticketProtocols(ticket))
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val status = handshakeStatus(e.message)
        throw if (status != null) HandshakeRejectedException(status, e) else e
    }
    return KtorTerminalSocket(session)
}

private class KtorTerminalSocket(private val session: DefaultClientWebSocketSession) : TerminalSocket {
    override val incoming: Flow<TerminalFrame> = flow {
        for (frame in session.incoming) {
            when (frame) {
                is Frame.Text -> emit(TerminalFrame.Text(frame.readText()))
                is Frame.Binary -> emit(TerminalFrame.Binary(frame.readBytes()))
                else -> Unit
            }
        }
        val reason = runCatching { session.closeReason.await() }.getOrNull()
        throw TransportClosedException(reason?.code, reason?.message?.ifBlank { null })
    }

    override suspend fun send(text: String) = session.send(Frame.Text(text))

    override suspend fun close(code: Short, reason: String) = session.close(CloseReason(code, reason))
}

/** The terminal's gateway client, over the app's HTTP client and sign-in. */
val terminalCoreModule = module {
    single {
        val client = get<HttpClient>()
        val auth = get<AuthApi>()
        TerminalGateway(
            mintTicket = { url, kind -> mintTerminalTicket(client, auth, url, kind) },
            dial = { url, how, ticket -> client.openTerminalSocket(url, how, ticket) },
        )
    }
}
