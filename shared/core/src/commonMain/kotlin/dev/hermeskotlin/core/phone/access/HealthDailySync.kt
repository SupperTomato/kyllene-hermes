package dev.hermeskotlin.core.phone.access

import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.storage.KeyValueStore
import io.ktor.http.ContentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Reads one day's Health Connect totals on the phone, for the categories given. */
interface HealthDayReader {
    /** [date] (`2026-12-17`, the phone's own day) as `{category: {unit, total|average…}}`; categories with no data left out. */
    suspend fun day(date: String, metrics: List<String>): JsonObject
}

/** Where the daily summaries stand, for the row under their switch. */
data class HealthSyncStatus(val lastDay: String? = null, val working: Boolean = false, val error: String? = null)

/**
 * Daily Health Connect summaries sent to the gateway: with the user's opt-in, once a day the phone writes each finished
 * day's totals for the categories picked as `health/<day>.json` in the gateway's `.kyllene-phone` folder, so a morning
 * briefing or a chat can use them while the phone is away. Only daily totals go, never samples. Days missed while the
 * phone was off are caught up, up to [CATCH_UP_DAYS]. [deleteAll] removes everything sent.
 */
class HealthDailySync(
    private val files: GatewayPhoneFiles,
    private val gateways: GatewayRepository,
    private val settings: SettingsStore,
    private val store: KeyValueStore,
    private val reader: HealthDayReader,
    /** Today on the phone's own calendar, as days since 1970-01-01. */
    private val today: () -> Long,
) {
    private val _status = MutableStateFlow(HealthSyncStatus())
    val status: StateFlow<HealthSyncStatus> = _status.asStateFlow()
    private val lock = Mutex()

    /**
     * Sends the finished days not sent yet (yesterday and the ones before it the phone missed); nothing while the
     * switch is off, which is the user's opt-in. Returns how many days went.
     */
    suspend fun sync(): Int = lock.withLock {
        val s = settings.settings.value ?: return@withLock 0
        if (!s.healthDailySync || s.healthDailyMetrics.isEmpty()) return@withLock 0
        val gateway = gateways.current()?.gatewayUrl ?: return@withLock 0
        val key = KEY_LAST + gateway.value
        val yesterday = today() - 1
        val last = store.get(key)?.toLongOrNull()
        val from = maxOf(last?.plus(1) ?: yesterday, yesterday - CATCH_UP_DAYS + 1)
        if (from > yesterday) {
            _status.value = HealthSyncStatus(lastDay = last?.let(HealthPlan::isoDate))
            return@withLock 0
        }
        _status.value = _status.value.copy(working = true, error = null)
        var sent = 0
        try {
            for (day in from..yesterday) {
                val date = HealthPlan.isoDate(day)
                val metrics = reader.day(date, s.healthDailyMetrics)
                val body = buildJsonObject {
                    put("date", date)
                    put("kind", "daily_totals")
                    put("source", "Health Connect on the user's phone, sent by Kyllene")
                    put("metrics", metrics)
                }
                if (!files.put(gateway, "$date.json", HermesJson.encodeToString(JsonObject.serializer(), body), GatewayPhoneFiles.HEALTH_FOLDER, ContentType.Application.Json)) {
                    _status.value = HealthSyncStatus(lastDay = (day - 1).takeIf { sent > 0 || last != null }?.let(HealthPlan::isoDate), error = NOT_SENT)
                    return@withLock sent
                }
                store.put(key, day.toString())
                sent++
            }
            _status.value = HealthSyncStatus(lastDay = HealthPlan.isoDate(yesterday))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _status.value = HealthSyncStatus(lastDay = last?.let(HealthPlan::isoDate), error = e.message ?: NOT_SENT)
        }
        sent
    }

    /** Sends yesterday again now (and anything missed), for Sync now: the day already sent is replaced. */
    suspend fun syncNow(): Int {
        val gateway = gateways.current()?.gatewayUrl ?: return 0
        store.remove(KEY_LAST + gateway.value)
        return sync()
    }

    /** Deletes every summary sent to the current gateway; the next sync starts again from yesterday. */
    suspend fun deleteAll(): Boolean = lock.withLock {
        val gateway: GatewayUrl = gateways.current()?.gatewayUrl ?: return@withLock false
        val ok = files.deleteAll(gateway, GatewayPhoneFiles.HEALTH_FOLDER)
        if (ok) {
            store.remove(KEY_LAST + gateway.value)
            _status.value = HealthSyncStatus()
        }
        ok
    }

    companion object {
        const val CATCH_UP_DAYS = 7L
        private const val KEY_LAST = "phone.health.daily.last."
        const val NOT_SENT = "The gateway didn't take the summary; it's tried again later."
    }
}
