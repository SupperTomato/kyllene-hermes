package dev.hermeskotlin.android.phone

import android.app.ActivityManager
import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.aggregate.AggregateMetric
import androidx.health.connect.client.aggregate.AggregationResult
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.BasalMetabolicRateRecord
import androidx.health.connect.client.records.BloodGlucoseRecord
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.FloorsClimbedRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.HeightRecord
import androidx.health.connect.client.records.HydrationRecord
import androidx.health.connect.client.records.LeanBodyMassRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RespiratoryRateRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.Vo2MaxRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.request.AggregateGroupByDurationRequest
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Length
import androidx.health.connect.client.units.Mass
import androidx.health.connect.client.units.Pressure
import androidx.health.connect.client.units.Volume
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.access.ConnectorUnavailable
import dev.hermeskotlin.core.phone.access.HealthDayReader
import dev.hermeskotlin.core.phone.access.HealthPlan
import dev.hermeskotlin.core.phone.access.PhoneAccessOps
import dev.hermeskotlin.ui.phoneaccess.PhoneHealthRecords
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Period
import java.time.ZoneId
import kotlin.math.roundToLong
import kotlin.reflect.KClass

/**
 * The agent's Health reads through the connector (`health.summary`): up to two years of the categories shared with it,
 * in hour, day, week or month buckets on the phone's clock, from whatever apps write to Health Connect. Summed
 * categories give a total and one per bucket; measured ones give average, minimum, maximum and the latest value; sleep
 * gives hours and nights; workouts list the newest. Categories with no data are left out; nothing is ever changed.
 * Also the daily summaries ([HealthDayReader]).
 */
internal class HealthConnectSummary(private val context: Context) : HealthDayReader {

    private sealed class Spec(val record: KClass<out Record>, val unit: String) {
        /** A total per bucket, from Health Connect's own aggregate. */
        class Total(record: KClass<out Record>, unit: String, val metric: AggregateMetric<*>, val value: (Any) -> Double) : Spec(record, unit)

        /** Average, minimum and maximum, from its aggregates; the latest from the records. */
        class Stats(
            record: KClass<out Record>,
            unit: String,
            val avg: AggregateMetric<*>,
            val min: AggregateMetric<*>,
            val max: AggregateMetric<*>,
            val value: (Any) -> Double,
            val sample: (Record) -> Pair<Instant, Double>?,
        ) : Spec(record, unit)

        /** No aggregate: worked out from the records themselves. */
        class Samples(record: KClass<out Record>, unit: String, val sample: (Record) -> Pair<Instant, Double>?) : Spec(record, unit)
    }

    private fun spec(metric: String): Spec? = when (metric) {
        "steps" -> Spec.Total(StepsRecord::class, "count", StepsRecord.COUNT_TOTAL) { (it as Long).toDouble() }
        "walking_running_distance" -> Spec.Total(DistanceRecord::class, "m", DistanceRecord.DISTANCE_TOTAL) { (it as Length).inMeters }
        "flights_climbed" -> Spec.Total(FloorsClimbedRecord::class, "count", FloorsClimbedRecord.FLOORS_CLIMBED_TOTAL) { it as Double }
        "active_energy" -> Spec.Total(ActiveCaloriesBurnedRecord::class, "kcal", ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL) { (it as Energy).inKilocalories }
        "resting_energy" -> Spec.Total(BasalMetabolicRateRecord::class, "kcal", BasalMetabolicRateRecord.BASAL_CALORIES_TOTAL) { (it as Energy).inKilocalories }
        "exercise_minutes" -> Spec.Total(ExerciseSessionRecord::class, "min", ExerciseSessionRecord.EXERCISE_DURATION_TOTAL) { (it as Duration).toMinutes().toDouble() }
        "water" -> Spec.Total(HydrationRecord::class, "mL", HydrationRecord.VOLUME_TOTAL) { (it as Volume).inMilliliters }
        "dietary_energy" -> Spec.Total(NutritionRecord::class, "kcal", NutritionRecord.ENERGY_TOTAL) { (it as Energy).inKilocalories }
        "protein" -> Spec.Total(NutritionRecord::class, "g", NutritionRecord.PROTEIN_TOTAL) { (it as Mass).inGrams }
        "carbohydrates" -> Spec.Total(NutritionRecord::class, "g", NutritionRecord.TOTAL_CARBOHYDRATE_TOTAL) { (it as Mass).inGrams }
        "fat" -> Spec.Total(NutritionRecord::class, "g", NutritionRecord.TOTAL_FAT_TOTAL) { (it as Mass).inGrams }
        "sugar" -> Spec.Total(NutritionRecord::class, "g", NutritionRecord.SUGAR_TOTAL) { (it as Mass).inGrams }
        "fiber" -> Spec.Total(NutritionRecord::class, "g", NutritionRecord.DIETARY_FIBER_TOTAL) { (it as Mass).inGrams }
        "sodium" -> Spec.Total(NutritionRecord::class, "mg", NutritionRecord.SODIUM_TOTAL) { (it as Mass).inMilligrams }
        "caffeine" -> Spec.Total(NutritionRecord::class, "mg", NutritionRecord.CAFFEINE_TOTAL) { (it as Mass).inMilligrams }
        "heart_rate" -> Spec.Stats(HeartRateRecord::class, "bpm", HeartRateRecord.BPM_AVG, HeartRateRecord.BPM_MIN, HeartRateRecord.BPM_MAX,
            { (it as Long).toDouble() }) { r -> (r as HeartRateRecord).samples.lastOrNull()?.let { it.time to it.beatsPerMinute.toDouble() } }
        "resting_heart_rate" -> Spec.Stats(RestingHeartRateRecord::class, "bpm", RestingHeartRateRecord.BPM_AVG, RestingHeartRateRecord.BPM_MIN,
            RestingHeartRateRecord.BPM_MAX, { (it as Long).toDouble() }) { r -> (r as RestingHeartRateRecord).let { it.time to it.beatsPerMinute.toDouble() } }
        "weight" -> Spec.Stats(WeightRecord::class, "kg", WeightRecord.WEIGHT_AVG, WeightRecord.WEIGHT_MIN, WeightRecord.WEIGHT_MAX,
            { (it as Mass).inKilograms }) { r -> (r as WeightRecord).let { it.time to it.weight.inKilograms } }
        "height" -> Spec.Stats(HeightRecord::class, "m", HeightRecord.HEIGHT_AVG, HeightRecord.HEIGHT_MIN, HeightRecord.HEIGHT_MAX,
            { (it as Length).inMeters }) { r -> (r as HeightRecord).let { it.time to it.height.inMeters } }
        "heart_rate_variability" -> Spec.Samples(HeartRateVariabilityRmssdRecord::class, "ms") { r -> (r as HeartRateVariabilityRmssdRecord).let { it.time to it.heartRateVariabilityMillis } }
        "vo2_max" -> Spec.Samples(Vo2MaxRecord::class, "mL/kg/min") { r -> (r as Vo2MaxRecord).let { it.time to it.vo2MillilitersPerMinuteKilogram } }
        "respiratory_rate" -> Spec.Samples(RespiratoryRateRecord::class, "breaths/min") { r -> (r as RespiratoryRateRecord).let { it.time to it.rate } }
        "blood_oxygen" -> Spec.Samples(OxygenSaturationRecord::class, "%") { r -> (r as OxygenSaturationRecord).let { it.time to it.percentage.value } }
        "blood_glucose" -> Spec.Samples(BloodGlucoseRecord::class, "mmol/L") { r -> (r as BloodGlucoseRecord).let { it.time to it.level.inMillimolesPerLiter } }
        "lean_body_mass" -> Spec.Samples(LeanBodyMassRecord::class, "kg") { r -> (r as LeanBodyMassRecord).let { it.time to it.mass.inKilograms } }
        "body_fat" -> Spec.Samples(BodyFatRecord::class, "%") { r -> (r as BodyFatRecord).let { it.time to it.percentage.value } }
        else -> null
    }

    /** One bucket on the phone's clock: [start] up to, not including, [end]. */
    private class Bucket(val start: LocalDateTime, val end: LocalDateTime)

    /** `health.summary` for [metrics] (the ones asked for, or every one shared), within [arguments]' range. */
    suspend fun summary(arguments: JsonObject, metrics: List<String>): JsonObject {
        val zone = ZoneId.systemDefault()
        val range = HealthPlan.range(arguments, System.currentTimeMillis()).getOrElse { throw PhoneToolException(it.message ?: "Invalid range.") }
        val from = LocalDateTime.ofInstant(Instant.ofEpochMilli(range.startMs), zone)
        val to = LocalDateTime.ofInstant(Instant.ofEpochMilli(range.endMs), zone)
        val client = ready(metrics)
        val buckets = buckets(from, to, range.interval)
        return guarded {
            buildJsonObject {
                put("time_zone", zone.id)
                put("interval", range.interval.id)
                putJsonArray("buckets") { buckets.forEach { b -> addJsonObject { put("start", b.start.toString()); put("end", b.end.toString()) } } }
                putJsonObject("metrics") {
                    for (metric in metrics.distinct()) {
                        val shown = when (metric) {
                            "sleep" -> sleep(client, from, to, buckets)
                            "workouts" -> workouts(client, from, to, buckets)
                            "blood_pressure" -> bloodPressure(client, from, to, buckets, range.interval)
                            else -> spec(metric)?.let { read(client, it, from, to, buckets, range.interval) }
                        }
                        if (shown != null) put(metric, shown)
                    }
                }
                val unsupported = metrics.filter { it in PhoneAccessOps.HEALTH_UNSUPPORTED }
                if (unsupported.isNotEmpty()) put("not_on_android", JsonArray(unsupported.map(::JsonPrimitive)))
                if (from < LocalDateTime.now().minusDays(HISTORY_DAYS)) {
                    put("history_note", "Health Connect may hold back data from more than 30 days before Kyllene was first allowed to read it; missing data there isn't proof of none.")
                }
            }
        }
    }

    override suspend fun day(date: String, metrics: List<String>): JsonObject {
        val zone = ZoneId.systemDefault()
        val day = LocalDate.parse(date)
        val start = day.atStartOfDay(zone).toOffsetDateTime().toString()
        val end = day.plusDays(1).atStartOfDay(zone).toOffsetDateTime().toString()
        val args = buildJsonObject {
            put("start", start)
            put("end", end)
            put("interval", "day")
        }
        // Only what Kyllene may read: a category not allowed in Health Connect is left out, not a failure.
        val granted = guarded { client().permissionController.getGrantedPermissions() }
        val readable = metrics.filter { m -> PhoneHealthRecords.readPermission(m)?.let { it in granted } == true }
        if (readable.isEmpty()) return JsonObject(emptyMap())
        val summary = summary(args, readable)
        // A day is one bucket: its series says nothing more.
        val shown = summary["metrics"] as? JsonObject ?: return JsonObject(emptyMap())
        return JsonObject(shown.mapValues { (_, v) -> JsonObject((v as JsonObject).filterKeys { it != "series" }) })
    }

    private suspend fun read(
        client: HealthConnectClient,
        spec: Spec,
        from: LocalDateTime,
        to: LocalDateTime,
        buckets: List<Bucket>,
        interval: HealthPlan.Interval,
    ): JsonObject? = when (spec) {
        is Spec.Total -> {
            val series = grouped(client, setOf(spec.metric), from, to, buckets, interval).map { r -> r?.get(spec.metric)?.let(spec.value) }
            if (series.all { it == null || it == 0.0 }) null else buildJsonObject {
                put("unit", spec.unit)
                put("total", round(series.sumOf { it ?: 0.0 }))
                put("series", numbers(series))
            }
        }
        is Spec.Stats -> {
            val all = client.aggregate(AggregateRequest(setOf(spec.avg, spec.min, spec.max), TimeRangeFilter.between(from, to)))
            val avg = all[spec.avg]?.let(spec.value)
            if (avg == null) null else buildJsonObject {
                put("unit", spec.unit)
                put("average", round(avg))
                all[spec.min]?.let(spec.value)?.let { put("minimum", round(it)) }
                all[spec.max]?.let(spec.value)?.let { put("maximum", round(it)) }
                latest(client, spec.record, from, to, spec.sample)?.let { put("latest", it) }
                val series = grouped(client, setOf(spec.avg), from, to, buckets, interval).map { r -> r?.get(spec.avg)?.let(spec.value) }
                put("series", numbers(series))
            }
        }
        is Spec.Samples -> {
            val samples = records(client, spec.record, from, to).mapNotNull(spec.sample)
            if (samples.isEmpty()) null else buildJsonObject {
                val values = samples.map { it.second }
                put("unit", spec.unit)
                put("average", round(values.average()))
                put("minimum", round(values.min()))
                put("maximum", round(values.max()))
                samples.maxBy { it.first }.let { (at, v) -> putJsonObject("latest") { put("value", round(v)); put("date", at.toString()) } }
                val zone = ZoneId.systemDefault()
                put("series", numbers(buckets.map { b ->
                    samples.filter { (at, _) -> LocalDateTime.ofInstant(at, zone).let { it >= b.start && it < b.end } }
                        .map { it.second }.takeIf { it.isNotEmpty() }?.average()
                }))
            }
        }
    }

    /** One aggregate result per bucket, in order; null where Health Connect has none. */
    private suspend fun grouped(
        client: HealthConnectClient,
        metrics: Set<AggregateMetric<*>>,
        from: LocalDateTime,
        to: LocalDateTime,
        buckets: List<Bucket>,
        interval: HealthPlan.Interval,
    ): List<AggregationResult?> {
        val byStart: Map<LocalDateTime, AggregationResult> = if (interval == HealthPlan.Interval.Hour) {
            val zone = ZoneId.systemDefault()
            client.aggregateGroupByDuration(
                AggregateGroupByDurationRequest(metrics, TimeRangeFilter.between(from.atZone(zone).toInstant(), to.atZone(zone).toInstant()), Duration.ofHours(1)),
            ).associate { LocalDateTime.ofInstant(it.startTime, zone) to it.result }
        } else {
            val period = when (interval) {
                HealthPlan.Interval.Week -> Period.ofWeeks(1)
                HealthPlan.Interval.Month -> Period.ofMonths(1)
                else -> Period.ofDays(1)
            }
            client.aggregateGroupByPeriod(AggregateGroupByPeriodRequest(metrics, TimeRangeFilter.between(from, to), period))
                .associate { it.startTime to it.result }
        }
        return buckets.map { byStart[it.start] }
    }

    private suspend fun latest(
        client: HealthConnectClient,
        record: KClass<out Record>,
        from: LocalDateTime,
        to: LocalDateTime,
        sample: (Record) -> Pair<Instant, Double>?,
    ): JsonObject? {
        val zone = ZoneId.systemDefault()
        val page = client.readRecords(
            ReadRecordsRequest(record, TimeRangeFilter.between(from.atZone(zone).toInstant(), to.atZone(zone).toInstant()), ascendingOrder = false, pageSize = 1),
        )
        val (at, value) = page.records.firstOrNull()?.let(sample) ?: return null
        return buildJsonObject {
            put("value", round(value))
            put("date", at.toString())
        }
    }

    private suspend fun records(client: HealthConnectClient, record: KClass<out Record>, from: LocalDateTime, to: LocalDateTime): List<Record> {
        val zone = ZoneId.systemDefault()
        val filter = TimeRangeFilter.between(from.atZone(zone).toInstant(), to.atZone(zone).toInstant())
        val all = mutableListOf<Record>()
        var token: String? = null
        do {
            val page = client.readRecords(ReadRecordsRequest(record, filter, ascendingOrder = false, pageSize = PAGE, pageToken = token))
            all += page.records
            token = page.pageToken
        } while (token != null && all.size < MAX_SAMPLES)
        return all
    }

    private suspend fun sleep(client: HealthConnectClient, from: LocalDateTime, to: LocalDateTime, buckets: List<Bucket>): JsonObject? {
        val zone = ZoneId.systemDefault()
        val sessions = records(client, SleepSessionRecord::class, from, to).filterIsInstance<SleepSessionRecord>().sortedBy { it.startTime }
        if (sessions.isEmpty()) return null
        fun asleep(s: SleepSessionRecord): Duration = if (s.stages.isEmpty()) Duration.between(s.startTime, s.endTime) else
            s.stages.filter { it.stage !in AWAKE }.fold(Duration.ZERO) { sum, st -> sum + Duration.between(st.startTime, st.endTime) }
        return buildJsonObject {
            put("unit", "h")
            put("asleep_hours", hours(sessions.fold(Duration.ZERO) { sum, s -> sum + asleep(s) }))
            put("in_bed_hours", hours(sessions.fold(Duration.ZERO) { sum, s -> sum + Duration.between(s.startTime, s.endTime) }))
            putJsonObject("stage_hours") {
                sessions.flatMap { it.stages }.groupBy { STAGES[it.stage] ?: "unknown" }.forEach { (name, stages) ->
                    put(name, hours(stages.fold(Duration.ZERO) { sum, st -> sum + Duration.between(st.startTime, st.endTime) }))
                }
            }
            // A night counts in the bucket it ends in: last night belongs to today.
            put("series", numbers(buckets.map { b ->
                sessions.filter { LocalDateTime.ofInstant(it.endTime, zone).let { e -> e >= b.start && e < b.end } }
                    .takeIf { it.isNotEmpty() }?.fold(Duration.ZERO) { sum, s -> sum + asleep(s) }?.let { it.toMinutes() / 60.0 }
            }))
            putJsonArray("nights") {
                for (s in sessions.takeLast(MAX_NIGHTS)) addJsonObject {
                    put("start", LocalDateTime.ofInstant(s.startTime, zone).toString())
                    put("end", LocalDateTime.ofInstant(s.endTime, zone).toString())
                    put("asleep_hours", hours(asleep(s)))
                    if (s.stages.isNotEmpty()) putJsonObject("stage_hours") {
                        s.stages.groupBy { STAGES[it.stage] ?: "unknown" }.forEach { (name, stages) ->
                            put(name, hours(stages.fold(Duration.ZERO) { sum, st -> sum + Duration.between(st.startTime, st.endTime) }))
                        }
                    }
                }
            }
        }
    }

    /** Systolic and diastolic, each as average, minimum and maximum, and the average per bucket. */
    private suspend fun bloodPressure(
        client: HealthConnectClient,
        from: LocalDateTime,
        to: LocalDateTime,
        buckets: List<Bucket>,
        interval: HealthPlan.Interval,
    ): JsonObject? {
        val metrics = setOf(
            BloodPressureRecord.SYSTOLIC_AVG, BloodPressureRecord.SYSTOLIC_MIN, BloodPressureRecord.SYSTOLIC_MAX,
            BloodPressureRecord.DIASTOLIC_AVG, BloodPressureRecord.DIASTOLIC_MIN, BloodPressureRecord.DIASTOLIC_MAX,
        )
        val all = client.aggregate(AggregateRequest(metrics, TimeRangeFilter.between(from, to)))
        val mmHg = { p: Pressure? -> p?.inMillimetersOfMercury?.let(::round) }
        if (all[BloodPressureRecord.SYSTOLIC_AVG] == null) return null
        val series = grouped(client, setOf(BloodPressureRecord.SYSTOLIC_AVG, BloodPressureRecord.DIASTOLIC_AVG), from, to, buckets, interval)
        return buildJsonObject {
            put("unit", "mmHg")
            putJsonObject("systolic") {
                mmHg(all[BloodPressureRecord.SYSTOLIC_AVG])?.let { put("average", it) }
                mmHg(all[BloodPressureRecord.SYSTOLIC_MIN])?.let { put("minimum", it) }
                mmHg(all[BloodPressureRecord.SYSTOLIC_MAX])?.let { put("maximum", it) }
                put("series", numbers(series.map { mmHg(it?.get(BloodPressureRecord.SYSTOLIC_AVG)) }))
            }
            putJsonObject("diastolic") {
                mmHg(all[BloodPressureRecord.DIASTOLIC_AVG])?.let { put("average", it) }
                mmHg(all[BloodPressureRecord.DIASTOLIC_MIN])?.let { put("minimum", it) }
                mmHg(all[BloodPressureRecord.DIASTOLIC_MAX])?.let { put("maximum", it) }
                put("series", numbers(series.map { mmHg(it?.get(BloodPressureRecord.DIASTOLIC_AVG)) }))
            }
            latest(client, BloodPressureRecord::class, from, to) { r ->
                (r as BloodPressureRecord).let { it.time to it.systolic.inMillimetersOfMercury }
            }?.let { put("latest_systolic", it) }
        }
    }

    private suspend fun workouts(client: HealthConnectClient, from: LocalDateTime, to: LocalDateTime, buckets: List<Bucket>): JsonObject? {
        val zone = ZoneId.systemDefault()
        val sessions = records(client, ExerciseSessionRecord::class, from, to).filterIsInstance<ExerciseSessionRecord>().sortedByDescending { it.startTime }
        if (sessions.isEmpty()) return null
        return buildJsonObject {
            put("unit", "count")
            put("total", sessions.size)
            put("series", numbers(buckets.map { b ->
                sessions.count { LocalDateTime.ofInstant(it.startTime, zone).let { s -> s >= b.start && s < b.end } }.toDouble()
            }))
            putJsonArray("workouts") {
                for (s in sessions.take(MAX_WORKOUTS)) addJsonObject {
                    put("activity_type", EXERCISE_NAMES[s.exerciseType] ?: "other (${s.exerciseType})")
                    s.title?.takeIf { it.isNotBlank() }?.let { put("title", it.take(100)) }
                    put("start", LocalDateTime.ofInstant(s.startTime, zone).toString())
                    put("duration_minutes", Duration.between(s.startTime, s.endTime).toMinutes())
                    put("source", s.metadata.dataOrigin.packageName)
                }
            }
        }
    }

    /** Health Connect, with the read permissions [metrics] need, readable now; else what the agent should be told. */
    private suspend fun ready(metrics: List<String>): HealthConnectClient {
        val client = client()
        val granted = guarded { client.permissionController.getGrantedPermissions() }
        val needed = metrics.mapNotNull { m -> PhoneHealthRecords.readPermission(m)?.let { m to it } }
        val missing = needed.filter { it.second !in granted }.map { it.first }
        if (missing.isNotEmpty() && missing.size == needed.size) {
            throw ConnectorUnavailable("Kyllene isn't allowed to read ${missing.joinToString()} in Health Connect. The user can allow it in Kyllene: Settings → Phone tools → Agents' access.")
        }
        if (!visible() && HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND !in granted) {
            throw ConnectorUnavailable("Health data is only read while Kyllene is open on the phone; the user can also allow it while closed in Kyllene: Settings → Phone tools.")
        }
        return client
    }

    private fun client(): HealthConnectClient = when (HealthConnectClient.getSdkStatus(context)) {
        HealthConnectClient.SDK_AVAILABLE -> HealthConnectClient.getOrCreate(context)
        HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> throw ConnectorUnavailable("Health Connect needs an update on the phone.")
        else -> throw ConnectorUnavailable("This phone has no Health Connect.")
    }

    private suspend fun <T> guarded(block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: PhoneToolException) {
        throw e
    } catch (e: ConnectorUnavailable) {
        throw e
    } catch (e: SecurityException) {
        throw ConnectorUnavailable("Health Connect refused the read: the user can allow it in Kyllene: Settings → Phone tools.")
    } catch (e: Exception) {
        throw PhoneToolException("Health Connect didn't answer (${e.javaClass.simpleName}); try again later.")
    }

    private fun visible(): Boolean {
        val state = ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState)
        return state.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND ||
            state.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
    }

    private fun buckets(from: LocalDateTime, to: LocalDateTime, interval: HealthPlan.Interval): List<Bucket> {
        val list = mutableListOf<Bucket>()
        var at = from
        while (at < to && list.size < MAX_BUCKETS) {
            val next = when (interval) {
                HealthPlan.Interval.Hour -> at.plusHours(1)
                HealthPlan.Interval.Day -> at.plusDays(1)
                HealthPlan.Interval.Week -> at.plusWeeks(1)
                HealthPlan.Interval.Month -> at.plusMonths(1)
            }.coerceAtMost(to)
            list += Bucket(at, next)
            at = next
        }
        return list
    }

    private fun numbers(values: List<Double?>) = JsonArray(values.map { v -> v?.let { JsonPrimitive(round(it)) } ?: JsonNull })

    private fun round(value: Double): Double = (value * 100).roundToLong() / 100.0

    private fun hours(duration: Duration): Double = round(duration.toMinutes() / 60.0)

    private companion object {
        const val PAGE = 1_000
        const val MAX_SAMPLES = 5_000
        const val MAX_NIGHTS = 31
        const val MAX_WORKOUTS = 60
        const val MAX_BUCKETS = 800
        const val HISTORY_DAYS = 30L
        val AWAKE = setOf(SleepSessionRecord.STAGE_TYPE_AWAKE, SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED, SleepSessionRecord.STAGE_TYPE_OUT_OF_BED)
        val STAGES = mapOf(
            SleepSessionRecord.STAGE_TYPE_AWAKE to "awake",
            SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED to "awake",
            SleepSessionRecord.STAGE_TYPE_OUT_OF_BED to "awake",
            SleepSessionRecord.STAGE_TYPE_SLEEPING to "asleep",
            SleepSessionRecord.STAGE_TYPE_LIGHT to "core",
            SleepSessionRecord.STAGE_TYPE_DEEP to "deep",
            SleepSessionRecord.STAGE_TYPE_REM to "rem",
        )
        val EXERCISE_NAMES: Map<Int, String> = mapOf(
            ExerciseSessionRecord.EXERCISE_TYPE_RUNNING to "running",
            ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL to "running (treadmill)",
            ExerciseSessionRecord.EXERCISE_TYPE_WALKING to "walking",
            ExerciseSessionRecord.EXERCISE_TYPE_HIKING to "hiking",
            ExerciseSessionRecord.EXERCISE_TYPE_BIKING to "cycling",
            ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY to "cycling (stationary)",
            ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL to "swimming (pool)",
            ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER to "swimming (open water)",
            ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING to "strength training",
            ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING to "weightlifting",
            ExerciseSessionRecord.EXERCISE_TYPE_YOGA to "yoga",
            ExerciseSessionRecord.EXERCISE_TYPE_PILATES to "pilates",
            ExerciseSessionRecord.EXERCISE_TYPE_ELLIPTICAL to "elliptical",
            ExerciseSessionRecord.EXERCISE_TYPE_ROWING_MACHINE to "rowing machine",
            ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING to "HIIT",
            ExerciseSessionRecord.EXERCISE_TYPE_DANCING to "dancing",
            ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING to "stair climbing",
        )
    }
}
