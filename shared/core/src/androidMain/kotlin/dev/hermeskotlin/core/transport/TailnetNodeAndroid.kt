package dev.hermeskotlin.core.transport

import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.Module
import java.io.File
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.security.SecureRandom

/** The phone: SSH, the relay, and the built-in tailnet node when this build carries it. */
actual val transports4CoreModule: Module = transports4Definitions(model = Build.MODEL ?: "phone") {
    // A graph without an Android context (some host tests) simply has no node.
    runCatching { TailnetNodeAndroid(androidContext().applicationContext, get()) }.getOrDefault(NoTailnetNode)
}

/**
 * The Go library's calls (tailnet/tailnode.go, built with gomobile in the `full` flavour), found by reflection so a
 * build without it (`foss`, or `full` built without -Pluna.tailnet=true) compiles the same and has no node.
 */
class TailnetLibrary private constructor(private val calls: Map<String, Method>) {
    private fun call(name: String, vararg args: Any?): Any? = try {
        calls.getValue(name).invoke(null, *args)
    } catch (e: InvocationTargetException) {
        throw e.targetException ?: e
    }

    fun up(dir: String, name: String, key: String) { call("up", dir, name, key) }
    fun down() { call("down") }
    fun snapshot(): String = call("snapshot") as String
    fun signIn() { call("signIn") }
    fun signOut() { call("signOut") }
    fun ping(target: String): String = call("ping", target) as String
    fun setInterfaces(json: String) { call("setInterfaces", json) }
    fun networkChanged(ifname: String) { call("networkChanged", ifname) }
    fun unstick() { call("unstick") }
    fun forward(target: String): Int = (call("forward", target) as Number).toInt()
    fun admit(port: Int) { call("admit", port.toLong()) }

    companion object {
        const val CLASS = "dev.hermeskotlin.tailnet.tailnode.Tailnode"

        /**
         * The library, or null when this build or this phone has none (no class, or a CPU it has no code for). The
         * class isn't initialised here, so the Go runtime only loads once the node is first started.
         */
        fun load(): TailnetLibrary? = runCatching {
            if (Build.SUPPORTED_ABIS?.contains("arm64-v8a") != true) return@runCatching null
            val c = Class.forName(CLASS, false, TailnetLibrary::class.java.classLoader)
            val methods = c.methods.associateBy { it.name }
            val wanted = listOf("up", "down", "snapshot", "signIn", "signOut", "ping", "setInterfaces", "networkChanged", "unstick", "forward", "admit")
            if (wanted.any { it !in methods }) return@runCatching null
            TailnetLibrary(wanted.associateWith { methods.getValue(it) })
        }.getOrNull()
    }
}

/**
 * The tailnet node on Android: its state (keys, login) sealed in the app's no-backup folder under a key kept in the
 * encrypted store; the phone's interfaces handed to it (Android keeps netlink from apps); traffic to tailnet hosts
 * through its loopback forwards, admitted only for this app's own sockets ([TransportRuntime.tailnet]).
 */
class TailnetNodeAndroid(
    private val context: Context,
    private val store: KeyValueStore,
    private val library: () -> TailnetLibrary? = { TailnetLibrary.load() },
) : TailnetNode {

    private val lib: TailnetLibrary? by lazy { library() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val _status = MutableStateFlow(TailnetStatus(TailnetPhase.Unavailable))
    private var poller: Job? = null
    private var startedAs: String? = null

    override val available: Boolean get() = lib != null
    override val status: StateFlow<TailnetStatus> = _status.asStateFlow()

    private val stateDir: File get() = File(context.noBackupFilesDir, "tailnet")

    init {
        if (available) _status.value = TailnetStatus(TailnetPhase.Off)
        TransportRuntime.tailnet = TransportTailnetDoor { if (_status.value.phase == TailnetPhase.Running) door else null }
        // The node starting or stopping to carry traffic: the gateway client's routed engine is made again.
        scope.launch {
            _status.map { it.phase == TailnetPhase.Running }.distinctUntilChanged().drop(1).collect { TransportRuntime.changed() }
        }
    }

    private val door = object : TransportDoor {
        override fun enter(socket: TransportSocket, host: String, port: Int, timeoutMs: Int) {
            val l = lib ?: throw java.io.IOException("No tailnet node")
            val loopback = InetAddress.getLoopbackAddress()
            socket.bind(InetSocketAddress(loopback, 0))
            l.admit(socket.localPort)
            val target = if (':' in host) "[${host.trim('[', ']')}]:$port" else "$host:$port"
            val forward = l.forward(target)
            socket.connectDirect(InetSocketAddress(loopback, forward), timeoutMs)
        }
    }

    override suspend fun start(name: String) {
        val l = lib ?: return
        lock.withLock {
            if (startedAs == name && _status.value.phase !in setOf(TailnetPhase.Off, TailnetPhase.Error)) return
            withContext(Dispatchers.IO) {
                if (startedAs != null) runCatching { l.down() }
                _status.value = TailnetStatus(TailnetPhase.Starting)
                runCatching {
                    l.setInterfaces(interfacesJson())
                    l.up(stateDir.absolutePath, name, stateKey())
                }.onFailure {
                    startedAs = null
                    _status.value = TailnetStatus(TailnetPhase.Error, error = it.message)
                    return@withContext
                }
                startedAs = name
            }
            poll()
        }
    }

    override suspend fun stop() {
        val l = lib ?: return
        lock.withLock {
            poller?.cancel()
            poller = null
            if (startedAs != null) withContext(Dispatchers.IO) { runCatching { l.down() } }
            startedAs = null
            _status.value = TailnetStatus(TailnetPhase.Off)
        }
    }

    override suspend fun signIn() {
        val l = lib ?: return
        withContext(Dispatchers.IO) { runCatching { l.signIn() }.onFailure { _status.value = _status.value.copy(error = it.message) } }
        poll(fast = true)
    }

    override suspend fun signOut() {
        val l = lib ?: return
        withContext(Dispatchers.IO) { runCatching { l.signOut() } }
        refresh()
    }

    override suspend fun ping(host: String): TailnetPing {
        val l = lib ?: return TailnetPing(false, error = "unavailable")
        return withContext(Dispatchers.IO) { runCatching { tailnetParsePing(l.ping(host.trim('[', ']'))) }.getOrElse { TailnetPing(false, error = it.message) } }
    }

    override suspend fun forget() {
        stop()
        lock.withLock {
            withContext(Dispatchers.IO) { stateDir.deleteRecursively() }
            store.remove(KEY)
        }
    }

    override suspend fun refresh() {
        val l = lib ?: return
        if (startedAs == null) return
        _status.value = withContext(Dispatchers.IO) { runCatching { tailnetParseSnapshot(l.snapshot()) }.getOrElse { TailnetStatus(TailnetPhase.Error, error = it.message) } }
    }

    override suspend fun networkChanged() {
        val l = lib ?: return
        if (startedAs == null) return
        withContext(Dispatchers.IO) {
            runCatching {
                l.setInterfaces(interfacesJson())
                l.networkChanged(defaultInterface().orEmpty())
            }
        }
        TransportDirectProbe.forget()
    }

    override suspend fun unstick() {
        val l = lib ?: return
        if (startedAs == null) return
        withContext(Dispatchers.IO) { runCatching { l.unstick() } }
    }

    /** Reads the state every few seconds while it's settling or waiting for a sign-in, every half minute after. */
    private fun poll(fast: Boolean = false) {
        poller?.cancel()
        poller = scope.launch {
            var quick = if (fast) 90 else 30
            while (isActive && startedAs != null) {
                refresh()
                val phase = _status.value.phase
                val settling = phase == TailnetPhase.Starting || phase == TailnetPhase.NeedsLogin || phase == TailnetPhase.NeedsApproval
                delay(if (settling && quick-- > 0) 2_000 else 30_000)
            }
        }
    }

    private suspend fun stateKey(): String =
        store.get(KEY)?.takeIf { it.length == 64 } ?: ByteArray(32).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }.also { store.put(KEY, it) }

    private fun defaultInterface(): String? = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        cm?.getLinkProperties(cm.activeNetwork)?.interfaceName
    }.getOrNull()

    private companion object {
        const val KEY = "transports4.tailnet.stateKey"
    }
}

/** The phone's interfaces as the node reads them (tailnode.go SetInterfaces). */
internal fun interfacesJson(): String {
    val list = runCatching { NetworkInterface.getNetworkInterfaces()?.toList() }.getOrNull().orEmpty()
    return JsonArray(
        list.mapNotNull { nif ->
            runCatching {
                JsonObject(
                    mapOf(
                        "name" to JsonPrimitive(nif.name),
                        "index" to JsonPrimitive(nif.index),
                        "mtu" to JsonPrimitive(nif.mtu),
                        "up" to JsonPrimitive(nif.isUp),
                        "loopback" to JsonPrimitive(nif.isLoopback),
                        "p2p" to JsonPrimitive(nif.isPointToPoint),
                        "multicast" to JsonPrimitive(nif.supportsMulticast()),
                        "addrs" to JsonArray(
                            nif.interfaceAddresses.mapNotNull { a ->
                                val ip = a.address ?: return@mapNotNull null
                                val text = if (ip is Inet6Address) ip.hostAddress.orEmpty() else ip.hostAddress.orEmpty()
                                JsonObject(mapOf("ip" to JsonPrimitive(text), "prefix" to JsonPrimitive(a.networkPrefixLength.toInt())))
                            },
                        ),
                    ),
                )
            }.getOrNull()
        },
    ).toString()
}
