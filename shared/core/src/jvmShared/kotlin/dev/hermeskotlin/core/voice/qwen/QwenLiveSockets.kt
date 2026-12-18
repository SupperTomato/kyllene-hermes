package dev.hermeskotlin.core.voice.qwen

import dev.hermeskotlin.core.voice.LiveCall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * [QwenSockets] over OkHttp: a client of its own, so none of the gateway's cookies, certificates or sign-in go to the
 * Qwen server. The key goes as `Authorization: Bearer`, which DashScope and Luna's proxy both read.
 */
class OkHttpQwenSockets(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build(),
) : QwenSockets {
    override suspend fun open(url: String, key: String?): QwenSocket = suspendCancellableCoroutine { continuation ->
        val messages = Channel<String>(Channel.UNLIMITED)
        val request = Request.Builder().url(url).apply {
            key?.takeIf { it.isNotBlank() }?.let { header("Authorization", "Bearer $it") }
        }.build()
        var opened: OkHttpQwenSocket? = null
        val socket = client.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    val ours = OkHttpQwenSocket(webSocket, messages)
                    opened = ours
                    if (continuation.isActive) continuation.resume(ours) else webSocket.cancel()
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    messages.trySend(text)
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                    messages.close()
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    messages.close()
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    messages.close()
                    if (opened == null && continuation.isActive) {
                        // The status says more than OkHttp's "Expected HTTP 101" does.
                        val why = response?.let { "HTTP ${it.code} ${it.message}".trim() } ?: t.message ?: t.javaClass.simpleName
                        continuation.resumeWithException(IOException(why, t))
                    }
                }
            },
        )
        continuation.invokeOnCancellation { socket.cancel() }
    }
}

private class OkHttpQwenSocket(private val socket: WebSocket, private val messages: Channel<String>) : QwenSocket {
    override val incoming: ReceiveChannel<String> = messages

    override fun send(text: String): Boolean = socket.send(text)

    override fun close() {
        if (!socket.close(1000, null)) socket.cancel()
        messages.close()
    }
}

/** Qwen calls with [sockets] and this device's sound ([audio], one per call). */
class JvmQwenLivePlatform(
    private val sockets: QwenSockets,
    private val audio: () -> QwenAudio,
) : QwenLivePlatform {
    override fun newCall(url: String, key: String?, voice: String?): LiveCall = QwenLiveCall(url, key, voice, sockets, audio())

    override suspend fun check(url: String, key: String?): String? = checkQwenServer(sockets, url, key)
}

/**
 * Opens a session with the server at [url] and closes it: null once it says the session was made, else why not.
 * Nothing is recorded or played.
 */
suspend fun checkQwenServer(sockets: QwenSockets, url: String, key: String?, timeoutMs: Long = CHECK_TIMEOUT_MS): String? {
    val socket = try {
        sockets.open(url, key)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        return friendlyQwenError(e.message)
    }
    try {
        // "" for a session made; null for no answer in time.
        val outcome = withTimeoutOrNull(timeoutMs) {
            for (raw in socket.incoming) {
                when (val event = parseQwenServerEvent(raw)) {
                    is QwenServerEvent.SessionCreated, QwenServerEvent.SessionUpdated -> return@withTimeoutOrNull ""
                    is QwenServerEvent.Failure -> return@withTimeoutOrNull event.message
                    else -> Unit
                }
            }
            friendlyQwenError(null)
        } ?: QwenLiveCall.SETUP_TIMEOUT
        return outcome.ifEmpty { null }
    } finally {
        socket.close()
    }
}

private const val CHECK_TIMEOUT_MS = 8_000L
