package dev.hermeskotlin.core.ops4

import dev.hermeskotlin.core.admin.GevHostApi
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.storage.KeyValueStore
import io.ktor.util.date.getTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What a host health rule watches. */
enum class Ops4HostMetric { Cpu, Memory, Disk, Unreachable }

/**
 * One rule's standing on one gateway (ported from Wing's `health_alert_incident_store.dart` and its evaluator): since
 * when the value has been over ([overSince]) or back under ([underSince]) its threshold, whether an alert is open
 * ([active]), and what the user did about it: acknowledged (no more notifications until it clears) or snoozed until
 * [snoozedUntil]. Times are epoch milliseconds.
 */
@Serializable
data class Ops4HostTrack(
    val overSince: Long? = null,
    val underSince: Long? = null,
    val active: Boolean = false,
    val raisedAt: Long? = null,
    val value: Double? = null,
    val acknowledged: Boolean = false,
    val snoozedUntil: Long? = null,
    val notifiedAt: Long? = null,
)

/** Every gateway's tracks, by [Ops4HostAlertState.key]. */
@Serializable
data class Ops4HostAlertState(val tracks: Map<String, Ops4HostTrack> = emptyMap()) {
    fun track(gateway: String, metric: Ops4HostMetric): Ops4HostTrack? = tracks[key(gateway, metric)]

    /** The open alerts, newest first. */
    val open: List<Ops4HostAlert>
        get() = tracks.mapNotNull { (key, track) ->
            if (!track.active) return@mapNotNull null
            val gateway = key.substringBeforeLast(SEP)
            val metric = Ops4HostMetric.entries.firstOrNull { it.name == key.substringAfterLast(SEP) } ?: return@mapNotNull null
            Ops4HostAlert(gateway, metric, track)
        }.sortedByDescending { it.track.raisedAt ?: 0 }

    companion object {
        private const val SEP = "|"
        fun key(gateway: String, metric: Ops4HostMetric) = "$gateway$SEP${metric.name}"
    }
}

data class Ops4HostAlert(val gateway: String, val metric: Ops4HostMetric, val track: Ops4HostTrack)

/** One look at a gateway's computer: percentages, null when not reported; [reachable] false when nothing answered. */
data class Ops4HostReading(val cpu: Double?, val memory: Double?, val disk: Double?, val reachable: Boolean)

/** What one look changed. */
sealed interface Ops4HostChange {
    val gateway: String
    val metric: Ops4HostMetric

    data class Raised(override val gateway: String, override val metric: Ops4HostMetric, val value: Double?) : Ops4HostChange
    data class Cleared(override val gateway: String, override val metric: Ops4HostMetric) : Ops4HostChange
}

/** The rules over a reading; pure, so the phone and the tests share them. */
object Ops4HostAlertRules {
    fun rule(settings: Ops4DeviceSettings, metric: Ops4HostMetric): Ops4HostRule = when (metric) {
        Ops4HostMetric.Cpu -> settings.hostCpu
        Ops4HostMetric.Memory -> settings.hostMemory
        Ops4HostMetric.Disk -> settings.hostDisk
        Ops4HostMetric.Unreachable -> settings.hostUnreachable
    }

    /** [state] after [reading] of [gateway] at [now], and what opened or closed. */
    fun evaluate(
        settings: Ops4DeviceSettings, gateway: String, reading: Ops4HostReading, state: Ops4HostAlertState, now: Long,
    ): Pair<Ops4HostAlertState, List<Ops4HostChange>> {
        val tracks = state.tracks.toMutableMap()
        val changes = mutableListOf<Ops4HostChange>()
        for (metric in Ops4HostMetric.entries) {
            val key = Ops4HostAlertState.key(gateway, metric)
            val rule = rule(settings, metric)
            val before = tracks[key] ?: Ops4HostTrack()
            if (!rule.on) {
                if (before.active) changes += Ops4HostChange.Cleared(gateway, metric)
                tracks.remove(key)
                continue
            }
            val value: Double? = when (metric) {
                Ops4HostMetric.Cpu -> reading.cpu
                Ops4HostMetric.Memory -> reading.memory
                Ops4HostMetric.Disk -> reading.disk
                Ops4HostMetric.Unreachable -> if (reading.reachable) 0.0 else 100.0
            }
            // Not reported (an unanswered look says nothing about the CPU): the rule waits for the next look.
            if (value == null || metric != Ops4HostMetric.Unreachable && !reading.reachable) continue
            val over = if (metric == Ops4HostMetric.Unreachable) !reading.reachable else value >= rule.threshold
            val after = if (over) {
                val since = before.overSince ?: now
                val track = before.copy(overSince = since, underSince = null, value = value)
                if (!before.active && now - since >= rule.alertMinutes * MINUTE) {
                    changes += Ops4HostChange.Raised(gateway, metric, value.takeIf { metric != Ops4HostMetric.Unreachable })
                    track.copy(active = true, raisedAt = now, acknowledged = false, snoozedUntil = null, notifiedAt = null)
                } else track
            } else {
                val since = before.underSince ?: now
                val track = before.copy(underSince = since, overSince = null, value = value)
                if (before.active && now - since >= rule.clearMinutes * MINUTE) {
                    changes += Ops4HostChange.Cleared(gateway, metric)
                    Ops4HostTrack(underSince = since, value = value)
                } else track
            }
            if (!after.active && after.overSince == null) {
                // Nothing to remember about a quiet rule but that it is quiet.
                tracks.remove(key)
            } else {
                tracks[key] = after
            }
        }
        // A gateway no longer picked keeps nothing.
        return Ops4HostAlertState(tracks.filterKeys { k -> settings.hostAlertGateways.any { k.startsWith("$it|") } }) to changes
    }

    /** Whether [track] should be told now: open, not acknowledged, not snoozed, and not told since it opened or its snooze ended. */
    fun shouldNotify(track: Ops4HostTrack, now: Long): Boolean {
        if (!track.active || track.acknowledged) return false
        val snooze = track.snoozedUntil
        if (snooze != null && now < snooze) return false
        val told = track.notifiedAt ?: return true
        return snooze != null && told < snooze
    }

    const val MINUTE = 60_000L
}

/**
 * The open alerts and what the user did with them, on this device only ([KEY]); no host names leave it. [state]
 * follows every change for the settings page.
 */
class Ops4HostAlertStore(private val store: KeyValueStore) {
    private val lock = Mutex()
    private val _state = MutableStateFlow(Ops4HostAlertState())
    val state: StateFlow<Ops4HostAlertState> = _state.asStateFlow()
    private var loaded = false

    suspend fun read(): Ops4HostAlertState = lock.withLock { load() }

    suspend fun edit(transform: (Ops4HostAlertState) -> Ops4HostAlertState): Ops4HostAlertState = lock.withLock {
        val before = load()
        val after = transform(before)
        if (after != before) {
            store.put(KEY, json.encodeToString(Ops4HostAlertState.serializer(), after))
            _state.value = after
        }
        after
    }

    /** Stop telling about this alert until it clears. */
    suspend fun acknowledge(gateway: String, metric: Ops4HostMetric) = editTrack(gateway, metric) { it.copy(acknowledged = true, snoozedUntil = null) }

    /** Tell again at [untilMillis] if it's still open then. */
    suspend fun snooze(gateway: String, metric: Ops4HostMetric, untilMillis: Long) = editTrack(gateway, metric) { it.copy(snoozedUntil = untilMillis, acknowledged = false) }

    /** Takes back an acknowledgement or a snooze. */
    suspend fun undo(gateway: String, metric: Ops4HostMetric) = editTrack(gateway, metric) { it.copy(acknowledged = false, snoozedUntil = null) }

    suspend fun clear() = edit { Ops4HostAlertState() }

    private suspend fun editTrack(gateway: String, metric: Ops4HostMetric, change: (Ops4HostTrack) -> Ops4HostTrack) = edit { state ->
        val key = Ops4HostAlertState.key(gateway, metric)
        val track = state.tracks[key]?.takeIf { it.active } ?: return@edit state
        state.copy(tracks = state.tracks + (key to change(track)))
    }

    private suspend fun load(): Ops4HostAlertState {
        if (!loaded) {
            loaded = true
            _state.value = store.get(KEY)?.let { runCatching { json.decodeFromString(Ops4HostAlertState.serializer(), it) }.getOrNull() } ?: Ops4HostAlertState()
        }
        return _state.value
    }

    companion object {
        const val KEY = "ops4.host_alerts.v1"
        private val json = Json { ignoreUnknownKeys = true }
    }
}

/** Tells the user about an alert (a notification on Android); the checker decides when. */
interface Ops4HostNotifier {
    /** Shows [alert]; false when it couldn't (notifications off), so it is tried again on the next look. */
    fun raise(alert: Ops4HostAlert, label: String): Boolean
    fun clear(gateway: String, metric: Ops4HostMetric)
}

/**
 * One round of looks: each picked gateway's `/api/system/stats` (a 404 or a refusal counts as reachable without
 * numbers), the rules over it, and the notifications that follow. Nothing happens while the setting is off.
 */
class Ops4HostChecker(
    private val api: GevHostApi,
    private val gateways: GatewayRepository,
    private val settings: SettingsStore,
    private val store: Ops4HostAlertStore,
    private val clock: () -> Long = { getTimeMillis() },
    private val readTimeoutMs: Long = 15_000,
) {
    private val running = Mutex()

    suspend fun checkAll(notifier: Ops4HostNotifier?) = running.withLock {
        val device = settings.settings.value?.ops4Device ?: return@withLock
        if (!device.hostAlerts) return@withLock
        val saved = gateways.all().gateways
        for (url in device.hostAlertGateways) {
            val gateway = saved.firstOrNull { it.url == url } ?: continue
            val reading = read(gateway.gatewayUrl) ?: continue
            val now = clock()
            val (_, changes) = run {
                var result: Pair<Ops4HostAlertState, List<Ops4HostChange>>? = null
                store.edit { state -> Ops4HostAlertRules.evaluate(device, url, reading, state, now).also { result = it }.first }
                result!!
            }
            for (change in changes) if (change is Ops4HostChange.Cleared) notifier?.clear(url, change.metric)
            if (notifier == null) continue
            for (alert in store.read().open.filter { it.gateway == url }) {
                if (!Ops4HostAlertRules.shouldNotify(alert.track, now)) continue
                if (notifier.raise(alert, gateway.label)) {
                    store.edit { state ->
                        val key = Ops4HostAlertState.key(url, alert.metric)
                        state.tracks[key]?.let { state.copy(tracks = state.tracks + (key to it.copy(notifiedAt = now))) } ?: state
                    }
                }
            }
        }
        // Gateways unpicked since: their alerts go.
        store.edit { state -> state.copy(tracks = state.tracks.filterKeys { key -> device.hostAlertGateways.any { key.startsWith("$it|") } }) }
    }

    private suspend fun read(url: GatewayUrl): Ops4HostReading? {
        val result = try {
            withTimeoutOrNull(readTimeoutMs) { api.systemStats(url) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        return when (result) {
            null, is ApiResult.Unavailable -> Ops4HostReading(null, null, null, reachable = false)
            is ApiResult.Success -> Ops4HostReading(result.value.cpuPercent, result.value.memory?.percent, result.value.disk?.percent, reachable = true)
            // Signed out: nothing can be said about the computer, and nothing changes.
            ApiResult.SessionExpired, ApiResult.InvalidCredentials -> null
            // Answered, without numbers (an older Hermes without the route, a refusal): reachable at least.
            else -> Ops4HostReading(null, null, null, reachable = true)
        }
    }
}
