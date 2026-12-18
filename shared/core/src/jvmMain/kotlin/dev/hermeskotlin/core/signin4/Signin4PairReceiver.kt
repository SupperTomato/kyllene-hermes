package dev.hermeskotlin.core.signin4

import dev.hermeskotlin.core.network.HermesJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.SecureRandom

/** Where a computer's pairing stands, as its screen shows it. */
sealed interface Signin4PairState {
    /** The QR code is up; no phone has answered yet. */
    data object Waiting : Signin4PairState

    /**
     * A phone answered: both screens show [code]. [confirmed] once this computer's user said the codes match;
     * [received] once the phone's user did too and its sealed sign-in arrived.
     */
    data class Compare(val code: String, val confirmed: Boolean = false, val received: Boolean = false) : Signin4PairState

    /** Both confirmed and the sign-in opened. */
    data class Done(val signIn: Signin4PairSignIn) : Signin4PairState

    /** The codes didn't match, the user closed it, or it timed out. */
    data object Cancelled : Signin4PairState

    /** What came couldn't be opened (not sealed for this pairing). */
    data object Failed : Signin4PairState
}

/**
 * The computer's side of pairing: a one-time key pair and session, a small HTTP listener on every network address for
 * the phone's two messages ([SIGNIN4_PAIR_PATH]), and the state the screen follows. Only the first phone to say hello
 * is heard; its sealed sign-in is opened only after [confirm] said the codes match. It stops listening when it ends
 * ([close], a mismatch, [lifetimeMs]).
 */
class Signin4PairReceiver(
    scope: CoroutineScope,
    /** The computer's name the phone shows; null shows none. */
    name: String? = null,
    /** Where to listen; all addresses by default. Tests use the loopback. */
    bind: InetAddress = InetAddress.getByName("0.0.0.0"),
    /** The addresses put in the QR code; by default every non-loopback IPv4 address of this computer. */
    addresses: ((port: Int) -> List<String>)? = null,
    private val lifetimeMs: Long = LIFETIME_MS,
) : AutoCloseable {

    private val secret = Signin4PairCrypto.newPrivate()
    private val desktopKey = Signin4PairCrypto.publicKey(secret)
    private val session = ByteArray(16).also(SecureRandom()::nextBytes)
    private val server = ServerSocket().apply {
        reuseAddress = true
        bind(InetSocketAddress(bind, 0), BACKLOG)
        soTimeout = ACCEPT_TIMEOUT_MS
    }

    val offer = Signin4PairOffer(
        desktopKey, session,
        (addresses ?: ::signin4PairAddresses)(server.localPort).ifEmpty { listOf("127.0.0.1:${server.localPort}") },
        name,
    )

    private val _state = MutableStateFlow<Signin4PairState>(Signin4PairState.Waiting)
    val state: StateFlow<Signin4PairState> = _state.asStateFlow()

    private val lock = Any()
    private var phoneKey: ByteArray? = null
    private var box: ByteArray? = null
    private var confirmed = false

    private val job: Job = scope.launch(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        while (isActive && !server.isClosed) {
            if (System.currentTimeMillis() - started > lifetimeMs) {
                end(Signin4PairState.Cancelled)
                break
            }
            val socket = try {
                server.accept()
            } catch (_: SocketTimeoutException) {
                continue
            } catch (_: IOException) {
                break
            }
            try {
                socket.use(::answer)
            } catch (_: IOException) {
                // A dropped connection: keep listening.
            }
        }
    }

    /** This computer's user compared the codes: [match] opens what the phone sends (or already sent); not, ends it. */
    fun confirm(match: Boolean) {
        if (!match) {
            end(Signin4PairState.Cancelled)
            return
        }
        synchronized(lock) {
            val current = _state.value as? Signin4PairState.Compare ?: return
            confirmed = true
            _state.value = current.copy(confirmed = true)
        }
        tryOpen()
    }

    override fun close() {
        if (_state.value !is Signin4PairState.Done) end(Signin4PairState.Cancelled)
    }

    private fun end(state: Signin4PairState) {
        _state.update { if (it is Signin4PairState.Done || it == Signin4PairState.Failed) it else state }
        runCatching { server.close() }
        job.cancel()
    }

    private fun tryOpen() {
        val opened = synchronized(lock) {
            val key = phoneKey ?: return
            val sealed = box ?: return
            if (!confirmed) return
            runCatching { Signin4PairCrypto.open(secret, desktopKey, key, session, sealed) }.getOrNull()
                ?.let(Signin4PairSignIn::decode)
        }
        if (opened == null) end(Signin4PairState.Failed) else {
            _state.value = Signin4PairState.Done(opened)
            runCatching { server.close() }
        }
    }

    private fun answer(socket: Socket) {
        socket.soTimeout = READ_TIMEOUT_MS
        val input = socket.getInputStream()
        val requestLine = readLine(input) ?: return
        var length = 0
        while (true) {
            val line = readLine(input) ?: return
            if (line.isEmpty()) break
            if (line.startsWith("content-length:", ignoreCase = true)) length = line.substringAfter(':').trim().toIntOrNull() ?: -1
        }
        val parts = requestLine.split(' ')
        val (status, reply) = when {
            parts.size < 2 || parts[0] != "POST" -> 405 to "{}"
            length !in 1..MAX_BODY -> 413 to "{}"
            else -> {
                val body = readBody(input, length) ?: return
                route(parts[1].substringBefore('?'), body)
            }
        }
        val bytes = reply.encodeToByteArray()
        val out = socket.getOutputStream()
        out.write(
            ("HTTP/1.1 $status ${REASONS[status] ?: "Error"}\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\n" +
                "Cache-Control: no-store\r\nConnection: close\r\n\r\n").encodeToByteArray(),
        )
        out.write(bytes)
        out.flush()
    }

    private fun route(path: String, body: String): Pair<Int, String> = when (path) {
        "$SIGNIN4_PAIR_PATH/hello" -> hello(body)
        "$SIGNIN4_PAIR_PATH/box" -> box(body)
        else -> 404 to "{}"
    }

    private fun hello(body: String): Pair<Int, String> {
        val hello = runCatching { HermesJson.decodeFromString(Signin4PairHello.serializer(), body) }.getOrNull() ?: return 400 to "{}"
        val key = signin4Unb64(hello.phoneKey)?.takeIf { it.size == 32 } ?: return 400 to "{}"
        if (!sameSession(hello.session)) return 403 to "{}"
        synchronized(lock) {
            val known = phoneKey
            if (known != null) return if (known.contentEquals(key)) 200 to OK else 409 to "{}"
            if (_state.value != Signin4PairState.Waiting) return 409 to "{}"
            phoneKey = key
            _state.value = Signin4PairState.Compare(Signin4PairCrypto.code(desktopKey, key, session))
        }
        return 200 to OK
    }

    private fun box(body: String): Pair<Int, String> {
        val message = runCatching { HermesJson.decodeFromString(Signin4PairBox.serializer(), body) }.getOrNull() ?: return 400 to "{}"
        if (!sameSession(message.session)) return 403 to "{}"
        val key = signin4Unb64(message.phoneKey) ?: return 400 to "{}"
        val sealed = signin4Unb64(message.box) ?: return 400 to "{}"
        synchronized(lock) {
            val known = phoneKey ?: return 409 to "{}"
            if (!known.contentEquals(key) || box != null) return 409 to "{}"
            val current = _state.value as? Signin4PairState.Compare ?: return 409 to "{}"
            box = sealed
            _state.value = current.copy(received = true)
        }
        tryOpen()
        return 202 to OK
    }

    private fun sameSession(text: String) = signin4Unb64(text)?.contentEquals(session) == true

    private fun readLine(input: InputStream): String? {
        val line = StringBuilder()
        while (line.length < MAX_LINE) {
            val c = input.read()
            if (c < 0) return null
            if (c == '\n'.code) return line.toString().trimEnd('\r')
            line.append(c.toChar())
        }
        return null
    }

    private fun readBody(input: InputStream, length: Int): String? {
        val bytes = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = input.read(bytes, read, length - read)
            if (n < 0) return null
            read += n
        }
        return bytes.decodeToString()
    }

    private companion object {
        const val LIFETIME_MS = 5 * 60_000L
        const val BACKLOG = 8
        const val ACCEPT_TIMEOUT_MS = 500
        const val READ_TIMEOUT_MS = 5_000
        const val MAX_BODY = 64 * 1024
        const val MAX_LINE = 8 * 1024
        const val OK = "{\"ok\":true}"
        val REASONS = mapOf(200 to "OK", 202 to "Accepted", 400 to "Bad Request", 403 to "Forbidden", 404 to "Not Found",
            405 to "Method Not Allowed", 409 to "Conflict", 413 to "Payload Too Large")
    }
}

/**
 * This computer's IPv4 addresses a phone may reach, `host:port`: the home network's private ranges first, then the
 * tailnet's (100.64.0.0/10), then any other. Loopback and down interfaces are left out.
 */
fun signin4PairAddresses(port: Int): List<String> = runCatching {
    NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        .filter { it.isUp && !it.isLoopback }
        .flatMap { it.inetAddresses.toList() }
        .filterIsInstance<Inet4Address>()
        .filter { !it.isLoopbackAddress && !it.isLinkLocalAddress }
        .map { it.hostAddress }
        .distinct()
        .sortedBy { host ->
            val octets = host.split('.').map { it.toIntOrNull() ?: 0 }
            when {
                octets[0] == 192 && octets[1] == 168 || octets[0] == 10 || octets[0] == 172 && octets[1] in 16..31 -> 0
                octets[0] == 100 && octets[1] in 64..127 -> 1
                else -> 2
            }
        }
        .take(6)
        .map { "$it:$port" }
}.getOrDefault(emptyList())
