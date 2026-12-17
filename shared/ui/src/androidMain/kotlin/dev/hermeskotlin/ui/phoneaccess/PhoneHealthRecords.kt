package dev.hermeskotlin.ui.phoneaccess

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
import kotlin.reflect.KClass

/**
 * The connector's Health categories as Health Connect keeps them: the record type each is read from (several nutrition
 * categories share [NutritionRecord]), and the permissions an agent's read or log needs. Mindful minutes have no record
 * type in this Health Connect version; `stand_minutes` and the others in `PhoneAccessOps.HEALTH_UNSUPPORTED` none at all.
 */
object PhoneHealthRecords {
    private val RECORDS: Map<String, KClass<out Record>> = mapOf(
        "steps" to StepsRecord::class,
        "walking_running_distance" to DistanceRecord::class,
        "flights_climbed" to FloorsClimbedRecord::class,
        "active_energy" to ActiveCaloriesBurnedRecord::class,
        "resting_energy" to BasalMetabolicRateRecord::class,
        "exercise_minutes" to ExerciseSessionRecord::class,
        "workouts" to ExerciseSessionRecord::class,
        "heart_rate" to HeartRateRecord::class,
        "resting_heart_rate" to RestingHeartRateRecord::class,
        "heart_rate_variability" to HeartRateVariabilityRmssdRecord::class,
        "vo2_max" to Vo2MaxRecord::class,
        "respiratory_rate" to RespiratoryRateRecord::class,
        "blood_oxygen" to OxygenSaturationRecord::class,
        "blood_pressure" to BloodPressureRecord::class,
        "blood_glucose" to BloodGlucoseRecord::class,
        "lean_body_mass" to LeanBodyMassRecord::class,
        "height" to HeightRecord::class,
        "weight" to WeightRecord::class,
        "body_fat" to BodyFatRecord::class,
        "sleep" to SleepSessionRecord::class,
        "water" to HydrationRecord::class,
        "dietary_energy" to NutritionRecord::class,
        "protein" to NutritionRecord::class,
        "carbohydrates" to NutritionRecord::class,
        "fat" to NutritionRecord::class,
        "sugar" to NutritionRecord::class,
        "fiber" to NutritionRecord::class,
        "sodium" to NutritionRecord::class,
        "caffeine" to NutritionRecord::class,
    )

    fun record(metric: String): KClass<out Record>? = RECORDS[metric]

    fun readPermission(metric: String): String? = RECORDS[metric]?.let { HealthPermission.getReadPermission(it) }

    fun writePermission(metric: String): String? = RECORDS[metric]?.let { HealthPermission.getWritePermission(it) }

    /** What reading [metrics] needs from Health Connect. */
    fun readPermissions(metrics: Collection<String>): Set<String> = metrics.mapNotNullTo(LinkedHashSet(), ::readPermission)

    /** What logging [metrics] needs. */
    fun writePermissions(metrics: Collection<String>): Set<String> = metrics.mapNotNullTo(LinkedHashSet(), ::writePermission)
}
