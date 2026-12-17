package dev.hermeskotlin.core.approvals3

import dev.hermeskotlin.core.phone.PhoneToolsBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.koin.core.qualifier.named
import dev.hermeskotlin.core.config.ConfigApi
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.koin.dsl.module

/**
 * Reads the gateway's approval and question timeouts once per gateway (`GET /api/config`) into the
 * [Approvals3DeadlineClock]. Asked by whatever shows a deadline; until it answers, Hermes's defaults count.
 */
class Approvals3TimeoutsSource(
    private val connection: GatewayConnection,
    private val config: ConfigApi,
    private val clock: Approvals3DeadlineClock,
) {
    private val lock = Mutex()
    private var readFor: GatewayUrl? = null

    suspend fun ensure() {
        val gateway = (connection.state.value as? ConnectionState.Connected)?.gateway ?: return
        lock.withLock {
            if (readFor == gateway) return
            val values = config.values(gateway, null)
            if (values is ApiResult.Success) {
                clock.setTimeouts(Approvals3Timeouts.fromConfig(values.value))
                readFor = gateway
            }
        }
    }
}

/** Approvals and calls, round 3: deadlines, the rules page, answering away from the chat, the emergency stop, call log. */
val approvals3CoreModule = module {
    single { Approvals3DeadlineClock() }
    single { Approvals3TimeoutsSource(get(), get(), get()) }
    single { Approvals3RulesApi(get(), get()) }
    single { Approvals3Requests(getOrNull(), getOrNull()) }
    single { Approvals3VoiceTriage(get()) }
    single { AgentCallsLog(get()) }
    single { EmergencyStopGatewayOps(get(), get(), get(), getOrNull()) }
    // The phone tools running here, on every platform that has them; Android adds its ringing calls.
    single<EmergencyStopLocal>(named("approvals3:phone-tools")) {
        val koin = getKoin()
        EmergencyStopLocal { koin.getOrNull<PhoneToolsBridge>()?.stopAllForEmergency() ?: 0 }
    }
    single {
        val koin = getKoin()
        EmergencyStop(
            store = get(),
            local = { koin.getAll<EmergencyStopLocal>() },
            gateway = { koin.getOrNull<EmergencyStopGatewayOps>() },
        ).also { stop ->
            // Read from the device at once: a stop engaged before a restart holds from the first phone tool call.
            get<CoroutineScope>().launch { stop.load() }
        }
    }
}
