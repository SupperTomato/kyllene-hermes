package dev.hermeskotlin.core.phone.access

import dev.hermeskotlin.core.auth.secureRandomBytes
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.PhoneToolsBridge
import dev.hermeskotlin.core.phone.enabledPhoneTools
import dev.hermeskotlin.core.rpc.JsonRpcClient
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.storage.KeyValueStore
import io.ktor.util.date.getTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.time.Instant

/** Runs one connector operation on the phone, within what [access] lets the agent touch. */
interface ConnectorRunner {
    /**
     * The operation's answer. Throws [ConnectorUnavailable] for what the phone can't give (not allowed, no such
     * store), [PhoneToolException] for a failure the agent should be told.
     */
    suspend fun run(operation: String, arguments: JsonObject, access: PhoneAgentAccess): JsonElement
}

/** The phone can't answer: answered `unavailable`, which tells the agent retrying won't help. */
class ConnectorUnavailable(message: String) : Exception(message)

/** Which way the agent's phone tools reach this phone on the gateway it's connected to: only ever one. */
enum class PhoneToolPath { None, HeraldPush, Connector }

/**
 * Picks the one way: Luna's own herald-push plugin when the gateway has it (its `phone_*` tools), else the official
 * connector when it speaks [ConnectorApi.PROTOCOL], else none. Never both, so the agent never sees the same phone twice.
 */
fun choosePhoneToolPath(heraldPush: Boolean, connectorProtocol: Int?): PhoneToolPath = when {
    heraldPush -> PhoneToolPath.HeraldPush
    connectorProtocol == ConnectorApi.PROTOCOL -> PhoneToolPath.Connector
    else -> PhoneToolPath.None
}

/** Where the connector stands, as a line under its switch in Settings → Phone tools. */
data class ConnectorStatus(
    val state: State = State.Off,
    /** The agents (profiles) the gateway serves, when it says. */
    val profiles: List<String> = emptyList(),
    /** The agents this phone is registered for with at least one grant. */
    val registered: Set<String> = emptySet(),
    val detail: String? = null,
) {
    enum class State { Off, Offline, Checking, HeraldPush, NotInstalled, NoAgents, On, Failed }
}

/**
 * Phone tools on a stock Hermes, through the official `hermes-mobile-app-connector`'s device queue: no herald-push
 * needed. Off until the user turns it on ([dev.hermeskotlin.core.settings.AppSettings.phoneConnector]).
 *
 * While connected it registers this phone for each agent the user gave access ([PhoneAccessStore]), with the grants
 * whose phone tool is switched on and the scope chosen (calendars, Health categories, contact details), then claims the
 * requests the agent's `mobile_*` tools queue: at once when a chat it watches starts one, and every [pollMs] for the
 * others. Each runs on the phone's own APIs through [runner], within the same tool switches and ask-before-acting rules
 * as the herald-push path, and its answer is posted under the lease it was claimed with. A request still running when
 * its 35-second lease lapses is claimed again by the next poll, which renews the lease; a late answer still lands while
 * the request lives (five minutes), and the connector schedules the agent's follow-up reply where it can.
 *
 * A gateway with herald-push uses that instead ([choosePhoneToolPath]): this one then withdraws its registrations.
 */
class ConnectorBridge(
    private val api: ConnectorApi,
    /** Whether the connected gateway has Luna's herald-push plugin loaded. */
    private val heraldPush: suspend (JsonRpcClient) -> Boolean,
    private val store: KeyValueStore,
    private val access: PhoneAccessStore,
    private val connection: GatewayConnection,
    private val settings: SettingsStore,
    private val runner: ConnectorRunner,
    private val scope: CoroutineScope,
    private val deviceName: () -> String,
    private val log: PhoneActivityLog? = null,
    private val now: () -> Long = ::getTimeMillis,
    private val pollMs: Long = POLL_MS,
) {
    private val _status = MutableStateFlow(ConnectorStatus())
    val status: StateFlow<ConnectorStatus> = _status.asStateFlow()

    /** Bumped to register again (the user asked, or the gateway no longer knows this phone). */
    private val refreshes = MutableStateFlow(0)

    @Serializable
    private data class Identity(val id: String, val token: String) {
        override fun toString() = "Identity(id=$id)"
    }

    private data class Key(val profile: String, val id: String)

    private class Running(val job: Job, var lease: String)

    /** Where the current serve claims from: a request is answered on the gateway it came from. */
    private data class Serving(val gateway: GatewayUrl, val identity: Identity, val profiles: List<String>, val clockOffset: Long)

    private val running = mutableMapOf<Key, Running>()
    private val answered = LinkedHashMap<Key, ConnectorResult>()
    private val lock = Mutex()
    private val draining = Mutex()
    private val identityLock = Mutex()
    private var serving: Serving? = null

    fun start() {
        scope.launch {
            val socket = connection.state.map { it as? ConnectionState.Connected }
                .map { it?.let { c -> Triple(c.client, c.gateway, c.clockOffsetMillis) } }
                .distinctUntilChanged { a, b -> a?.first === b?.first }
            val on = settings.settings.filterNotNull().map { it.phoneConnector to it.enabledPhoneTools() }.distinctUntilChanged()
            combine(socket, on, access.value, access.loaded, refreshes) { s, o, a, loaded, _ -> Triple(s, o, a.takeIf { loaded }) }
                .collectLatest { (s, o, all) ->
                    if (all == null) return@collectLatest
                    serve(s?.first, s?.second, s?.third ?: 0, o.first, o.second, all)
                }
        }
    }

    /** Registers again now: the page opened, or the user changed what an agent may use. */
    fun refresh() = refreshes.update { it + 1 }

    /** Something says a request may wait (a push, the app coming forward): claim now. */
    fun wake() {
        scope.launch { drain() }
    }

    private suspend fun serve(
        client: JsonRpcClient?,
        gateway: GatewayUrl?,
        clockOffset: Long,
        on: Boolean,
        tools: Set<PhoneTool>,
        all: Map<String, List<PhoneAgentAccess>>,
    ) {
        serving = null
        if (client == null || gateway == null) {
            _status.value = ConnectorStatus(if (on) ConnectorStatus.State.Offline else ConnectorStatus.State.Off)
            return
        }
        if (!on) {
            withdrawAll(gateway)
            _status.value = ConnectorStatus(ConnectorStatus.State.Off)
            return
        }
        _status.value = ConnectorStatus(ConnectorStatus.State.Checking)
        val hasHeraldPush = try {
            heraldPush(client)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
        // Luna's own plugin wins: the connector isn't asked at all.
        val setup = if (hasHeraldPush) null else (connectorSetup(gateway) ?: return)
        when (choosePhoneToolPath(hasHeraldPush, setup?.protocolVersion)) {
            PhoneToolPath.HeraldPush -> {
                withdrawAll(gateway)
                _status.value = ConnectorStatus(ConnectorStatus.State.HeraldPush)
                return
            }
            PhoneToolPath.None -> {
                _status.value = ConnectorStatus(
                    if (setup?.protocolVersion == 0) ConnectorStatus.State.NotInstalled else ConnectorStatus.State.Failed,
                    detail = setup?.takeIf { it.protocolVersion != 0 }?.let { "The gateway's connector speaks protocol ${it.protocolVersion}." },
                )
                return
            }
            PhoneToolPath.Connector -> Unit
        }
        val profiles = setup?.profiles.orEmpty()
        val me = identity(gateway)
        val agents = all[gateway.value].orEmpty().filter { profiles.isEmpty() || it.profile in profiles }
        val before = registeredOn(gateway)
        val registered = mutableSetOf<String>()
        var failure: String? = null
        for (agent in agents) {
            val registration = agent.registration(deviceName(), me.token, tools)
            // A phone never registered for this agent doesn't appear there with nothing shared.
            if (registration.grants.isEmpty() && agent.profile !in before) continue
            when (val reply = api.register(gateway, me.id, agent.profile, registration)) {
                is ConnectorReply.Ok -> if (registration.grants.isNotEmpty()) registered += agent.profile
                is ConnectorReply.Refused -> failure = reply.reason
                is ConnectorReply.Failed -> failure = reply.reason
                ConnectorReply.SignedOut -> return
                else -> failure = failure ?: "The gateway didn't take this phone's access just now."
            }
        }
        // An agent dropped from the page (or a profile gone) loses what it had.
        for (profile in before - agents.map { it.profile }.toSet()) withdraw(gateway, me, profile)
        saveRegistered(gateway, registered)
        _status.value = when {
            failure != null -> ConnectorStatus(ConnectorStatus.State.Failed, profiles, registered, failure)
            registered.isEmpty() -> ConnectorStatus(ConnectorStatus.State.NoAgents, profiles)
            else -> ConnectorStatus(ConnectorStatus.State.On, profiles, registered)
        }
        if (registered.isEmpty()) return
        serving = Serving(gateway, me, registered.sorted(), clockOffset)
        coroutineScope {
            launch {
                client.events.filter { it.type == "tool.start" }.collect { event ->
                    val name = ((event.payload as? JsonObject)?.get("name") as? JsonPrimitive)?.contentOrNull
                    if (name?.startsWith(TOOL_PREFIX) == true) {
                        // The tool queues its request as it starts: look a few times while it waits up to 20 s.
                        launch {
                            for (wait in EVENT_DRAINS_MS) {
                                delay(wait)
                                drain()
                            }
                        }
                    }
                }
            }
            while (true) {
                drain()
                delay(pollMs)
            }
        }
    }

    /** The connector's `/setup`, retried while the gateway is busy; protocol 0 when it isn't there; null signed out. */
    private suspend fun connectorSetup(gateway: GatewayUrl): ConnectorSetup? {
        var attempt = 0
        while (true) {
            when (val reply = api.setup(gateway)) {
                is ConnectorReply.Ok -> return reply.value
                ConnectorReply.Missing -> return ConnectorSetup()
                ConnectorReply.SignedOut -> return null
                else -> {
                    _status.value = ConnectorStatus(ConnectorStatus.State.Failed, detail = (reply as? ConnectorReply.Failed)?.reason)
                    delay(RETRY_MS[attempt.coerceAtMost(RETRY_MS.lastIndex)])
                    attempt++
                }
            }
        }
    }

    /** Claims what waits for each agent and starts what isn't running already. */
    private suspend fun drain() = draining.withLock {
        val serve = serving ?: return@withLock
        for (profile in serve.profiles) {
            val claimed = when (val reply = api.claim(serve.gateway, serve.identity.id, profile, serve.identity.token)) {
                is ConnectorReply.Ok -> reply.value
                // The gateway forgot this phone (a reinstall there, a cleared store): register again.
                ConnectorReply.NotPaired -> {
                    refresh()
                    return@withLock
                }
                else -> continue
            }
            for (request in claimed) start(serve, profile, request)
        }
    }

    private suspend fun start(serve: Serving, profile: String, request: ConnectorRequest) {
        val lease = request.lease ?: return
        val key = Key(profile, request.id)
        lock.withLock {
            running[key]?.let {
                // Claimed again after its lease lapsed while it still runs here (a question on screen): the new lease.
                it.lease = lease
                return
            }
            // Answered already, but the answer didn't get there: send it again, never run it twice.
            // Started only once it's listed, so its answer finds the lease.
            val result = answered[key]
            val job = scope.launch(start = CoroutineStart.LAZY) {
                if (result != null) post(serve, key, result) else handle(serve, key, request)
            }
            running[key] = Running(job, lease)
            job.start()
        }
    }

    private suspend fun handle(serve: Serving, key: Key, request: ConnectorRequest) {
        val agent = access.agent(serve.gateway.value, key.profile)
        val tools = settings.settings.value?.enabledPhoneTools().orEmpty()
        val refusal = when {
            settings.settings.value?.phoneConnector != true -> PhoneToolsBridge.SWITCHED_OFF
            agent == null -> PhoneAgentAccess.NOT_SHARED
            else -> agent.refusal(request.operation, request.arguments, tools)
        }
        // On the gateway's clock: the request lives until expires_at, less a margin for the answer to get there.
        val gatewayNow = now() + serve.clockOffset
        val limit = if (request.expiresAt > 0) {
            ((request.expiresAt * 1000).toLong() - gatewayNow - DEADLINE_MARGIN_MS).coerceAtMost(RUN_LIMIT_MS)
        } else {
            RUN_LIMIT_MS
        }
        val result = if (refusal != null || agent == null) {
            ConnectorResult(ConnectorResult.UNAVAILABLE, error = refusal, observedAt = observed())
        } else if (limit <= 0) {
            ConnectorResult(ConnectorResult.FAILED, error = PhoneToolsBridge.TOO_LONG, observedAt = observed())
        } else {
            try {
                val data = withTimeout(limit) { runner.run(request.operation, request.arguments, agent) }
                ConnectorResult(ConnectorResult.SUCCEEDED, data = data, observedAt = observed())
            } catch (e: TimeoutCancellationException) {
                ConnectorResult(ConnectorResult.FAILED, error = PhoneToolsBridge.TOO_LONG, observedAt = observed())
            } catch (e: CancellationException) {
                throw e
            } catch (e: ConnectorUnavailable) {
                ConnectorResult(ConnectorResult.UNAVAILABLE, error = e.message, observedAt = observed())
            } catch (e: PhoneToolException) {
                val unavailable = e.message == PhoneToolsBridge.SWITCHED_OFF || e.message?.contains("isn't allowed") == true
                ConnectorResult(if (unavailable) ConnectorResult.UNAVAILABLE else ConnectorResult.FAILED, error = e.message, observedAt = observed())
            } catch (e: Exception) {
                ConnectorResult(ConnectorResult.FAILED, error = "The phone couldn't do it (${e::class.simpleName}).", observedAt = observed())
            }
        }
        log?.record(
            request.operation,
            when (result.status) {
                ConnectorResult.SUCCEEDED -> PhoneActivity.Outcome.Done
                ConnectorResult.UNAVAILABLE -> PhoneActivity.Outcome.Refused
                else -> PhoneActivity.Outcome.Failed
            },
            key.profile, PhoneActivity.Path.Connector, result.error,
        )
        lock.withLock {
            answered[key] = result
            while (answered.size > MAX_ANSWERED) answered.remove(answered.keys.first())
        }
        post(serve, key, result)
    }

    /** Posts [result] under the newest lease, again on a refusal after a re-claim, until the request is gone. */
    private suspend fun post(serve: Serving, key: Key, result: ConnectorResult) {
        try {
            var attempt = 0
            while (attempt < POST_TRIES) {
                val lease = lock.withLock { running[key]?.lease } ?: return
                when (api.complete(serve.gateway, serve.identity.id, key.profile, serve.identity.token, key.id, lease, result)) {
                    is ConnectorReply.Ok -> return
                    // Another lease since (a re-claim racing this answer), or the request expired or was revoked.
                    is ConnectorReply.Refused -> {
                        draining.withLock { }
                        if (lock.withLock { running[key]?.lease } == lease) return
                    }
                    ConnectorReply.Busy -> delay(POST_RETRY_MS)
                    else -> return
                }
                attempt++
            }
        } finally {
            lock.withLock { running.remove(key) }
        }
    }

    /** Unregisters from every agent on [gateway] this phone registered for (grants emptied: no tools offered there). */
    private suspend fun withdrawAll(gateway: GatewayUrl) {
        val before = registeredOn(gateway)
        if (before.isEmpty()) return
        val me = identity(gateway)
        for (profile in before) withdraw(gateway, me, profile)
        saveRegistered(gateway, emptySet())
    }

    private suspend fun withdraw(gateway: GatewayUrl, me: Identity, profile: String) {
        api.register(gateway, me.id, profile, PhoneAgentAccess(profile).registration(deviceName(), me.token, emptySet()))
    }

    private suspend fun registeredOn(gateway: GatewayUrl): Set<String> =
        store.get(KEY_REGISTERED + gateway.value)?.let { runCatching { HermesJson.decodeFromString(NAMES, it) }.getOrNull() }.orEmpty().toSet()

    private suspend fun saveRegistered(gateway: GatewayUrl, profiles: Set<String>) {
        if (profiles.isEmpty()) store.remove(KEY_REGISTERED + gateway.value)
        else store.put(KEY_REGISTERED + gateway.value, HermesJson.encodeToString(NAMES, profiles.sorted()))
    }

    /**
     * This phone's device id and token for [gateway]: made the first time, kept together in the encrypted store, one
     * pair per gateway so a gateway never learns a token another one accepts. The token goes only in the device header.
     */
    private suspend fun identity(gateway: GatewayUrl): Identity = identityLock.withLock {
        val key = KEY_IDENTITY + gateway.value
        store.get(key)?.let { stored ->
            runCatching { HermesJson.decodeFromString(Identity.serializer(), stored) }.getOrNull()
                ?.takeIf { it.token.length in TOKEN_CHARS }?.let { return@withLock it }
        }
        val made = Identity(hex(ID_BYTES), hex(TOKEN_BYTES))
        store.put(key, HermesJson.encodeToString(Identity.serializer(), made))
        made
    }

    private fun hex(bytes: Int) = secureRandomBytes(bytes).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

    private fun observed(): String = Instant.fromEpochMilliseconds(now()).toString()

    companion object {
        const val TOOL_PREFIX = "mobile_"
        const val POLL_MS = 15_000L
        val EVENT_DRAINS_MS = longArrayOf(300, 700, 1_500, 3_000)
        val RETRY_MS = longArrayOf(2_000, 5_000, 15_000, 30_000, 60_000)

        /** The longest a request runs here: inside the connector's five minutes, with an Allow to wait for. */
        const val RUN_LIMIT_MS = 240_000L
        const val DEADLINE_MARGIN_MS = 8_000L
        private const val POST_TRIES = 6
        private const val POST_RETRY_MS = 3_000L
        private const val MAX_ANSWERED = 200
        private const val ID_BYTES = 16
        private const val TOKEN_BYTES = 32
        private val TOKEN_CHARS = 32..128
        private const val KEY_IDENTITY = "phone.connector.identity."
        private const val KEY_REGISTERED = "phone.connector.registered."
        private val NAMES = ListSerializer(String.serializer())
    }
}
