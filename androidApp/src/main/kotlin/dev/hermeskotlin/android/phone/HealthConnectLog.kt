package dev.hermeskotlin.android.phone

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.HydrationRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Mass
import androidx.health.connect.client.units.Percentage
import androidx.health.connect.client.units.Volume
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.access.ConnectorUnavailable
import dev.hermeskotlin.core.phone.access.HealthPlan
import dev.hermeskotlin.core.phone.forQuestion
import dev.hermeskotlin.core.phone.hidden
import dev.hermeskotlin.ui.phoneaccess.PhoneHealthRecords
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId

/**
 * The agent's Health logging through the connector (`health.log`): 1 to 20 new entries in the categories the user shared
 * for logging (water, caffeine, a meal's nutrients, weight, body fat), each its own Health Connect record marked as
 * entered by hand. Nothing existing is changed or deleted. It asks first, as the Health tool's changes do.
 */
internal class HealthConnectLog(private val context: Context, private val confirmations: PhoneConfirmations) {

    suspend fun log(arguments: JsonObject): JsonObject {
        val entries = HealthPlan.entries(arguments).getOrElse { throw PhoneToolException(it.message ?: "Invalid entries.") }
        val at = Instant.ofEpochMilli(HealthPlan.logTime(arguments, System.currentTimeMillis()).getOrElse { throw PhoneToolException(it.message ?: "Invalid date.") })
        val food = (arguments["food"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }?.also {
            if (it.length > MAX_FOOD) throw PhoneToolException("food is at most $MAX_FOOD characters.")
            if (hidden(it, newlines = false)) throw PhoneToolException("food has hidden characters or line breaks in it.")
        }
        val client = when (HealthConnectClient.getSdkStatus(context)) {
            HealthConnectClient.SDK_AVAILABLE -> HealthConnectClient.getOrCreate(context)
            else -> throw ConnectorUnavailable("This phone has no Health Connect to log to.")
        }
        val granted = guarded { client.permissionController.getGrantedPermissions() }
        val missing = entries.map { it.metric }.distinct().filter { PhoneHealthRecords.writePermission(it) !in granted }
        if (missing.isNotEmpty()) {
            throw ConnectorUnavailable("Kyllene isn't allowed to log ${missing.joinToString()} in Health Connect. The user can allow it in Kyllene: Settings → Phone tools → Agents' access.")
        }
        val records = records(entries, at, food)
        val what = buildString {
            append(confirmations.text(R.string.p3access_health_log_question))
            for (e in entries) append("\n• ").append(confirmations.text(R.string.p3access_health_log_line, e.metric.replace('_', ' '), amount(e.value), HealthPlan.UNITS[e.metric].orEmpty()))
            food?.let { append("\n").append(confirmations.text(R.string.p3access_health_log_food, forQuestion(it))) }
        }
        // The tap only says yes: the insert runs here, off the main thread, right after it.
        var approved = false
        confirmations.confirm(PhoneTool.Health, what, confirmations.text(R.string.p3access_health_log_title)) { approved = true }
        if (!approved) throw PhoneToolException("The user said no on the phone.")
        val ids = guarded { client.insertRecords(records).recordIdsList }
        return buildJsonObject {
            put("logged", entries.size)
            put("records", ids.size)
            put("at", at.toString())
            put("metrics", JsonArray(entries.map { JsonPrimitive(it.metric) }))
        }
    }

    /** One record per weight, body fat and water entry; the nutrition entries together in one meal record. */
    private fun records(entries: List<HealthPlan.LogEntry>, at: Instant, food: String?): List<Record> {
        val zone = ZoneId.systemDefault().rules.getOffset(at)
        val metadata = Metadata.manualEntry()
        val out = mutableListOf<Record>()
        val nutrition = entries.filter { it.metric in NUTRITION }
        for (e in entries - nutrition.toSet()) {
            out += when (e.metric) {
                "water" -> HydrationRecord(at.minusSeconds(60), zone, at, zone, Volume.milliliters(e.value), metadata)
                "weight" -> WeightRecord(at, zone, Mass.kilograms(e.value), metadata)
                "body_fat" -> BodyFatRecord(at, zone, Percentage(e.value), metadata)
                else -> throw ConnectorUnavailable("${e.metric} can't be logged on Android.")
            }
        }
        if (nutrition.isNotEmpty()) {
            fun sum(metric: String) = nutrition.filter { it.metric == metric }.sumOf { it.value }.takeIf { v -> nutrition.any { it.metric == metric } && v > 0 }
            out += NutritionRecord(
                startTime = at.minusSeconds(60), startZoneOffset = zone, endTime = at, endZoneOffset = zone,
                energy = sum("dietary_energy")?.let(Energy::kilocalories),
                protein = sum("protein")?.let(Mass::grams),
                totalCarbohydrate = sum("carbohydrates")?.let(Mass::grams),
                totalFat = sum("fat")?.let(Mass::grams),
                sugar = sum("sugar")?.let(Mass::grams),
                dietaryFiber = sum("fiber")?.let(Mass::grams),
                sodium = sum("sodium")?.let { Mass.grams(it / 1000) },
                caffeine = sum("caffeine")?.let { Mass.grams(it / 1000) },
                name = food,
                metadata = metadata,
            )
        }
        return out
    }

    private fun amount(value: Double): String = NumberFormat.getNumberInstance(context.resources.configuration.locales[0]).apply {
        maximumFractionDigits = 2
    }.format(value)

    private suspend fun <T> guarded(block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: SecurityException) {
        throw ConnectorUnavailable("Health Connect refused: the user can allow logging in Kyllene: Settings → Phone tools.")
    } catch (e: ConnectorUnavailable) {
        throw e
    } catch (e: PhoneToolException) {
        throw e
    } catch (e: Exception) {
        throw PhoneToolException("Health Connect didn't take it (${e.javaClass.simpleName}); nothing was logged.")
    }

    private companion object {
        const val MAX_FOOD = 100
        val NUTRITION = setOf("dietary_energy", "protein", "carbohydrates", "fat", "sugar", "fiber", "sodium", "caffeine")
    }
}
