package dev.hermeskotlin.core.phone

import dev.hermeskotlin.core.settings.AppSettings
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.math.round

/**
 * What the phone knows that the gateway doesn't, sent with each turn while [AppSettings.phoneContext] is on: its time
 * zone, the device, its language, battery and network, and (only with [AppSettings.phoneContextLocation]) roughly where
 * it is. The gateway's herald-push plugin adds it to that turn's message for the model only, with the phone's local
 * time worked out as the turn runs; it isn't stored in the chat. A gateway without that plugin version ignores it.
 */
data class PhoneContextSnapshot(
    /** The IANA zone, e.g. Europe/Berlin. */
    val zone: String,
    /** Minutes the phone's clock is ahead of UTC now. */
    val utcOffsetMinutes: Int,
    val device: String? = null,
    /** BCP 47, e.g. en-GB. */
    val language: String? = null,
    val batteryPercent: Int? = null,
    val charging: Boolean? = null,
    /** wifi, mobile, ethernet, offline or other. */
    val network: String? = null,
    val location: Place? = null,
) {
    /** Where the phone was last seen, rounded to about 100 m. */
    data class Place(val latitude: Double, val longitude: Double, val accuracyMeters: Int?, val ageMinutes: Int?)
}

/** Reads a [PhoneContextSnapshot] from the platform; null where it can't. */
fun interface PhoneContextSource {
    suspend fun snapshot(withLocation: Boolean): PhoneContextSnapshot?
}

/** Whether each turn carries the phone's context: the Phone tools switch (the plugin) and the context's own one. */
val AppSettings.sendsPhoneContext: Boolean get() = phoneTools && phoneContext

/** The `context` the plugin's `phone here` takes. */
fun PhoneContextSnapshot.toJson(): JsonObject = buildJsonObject {
    put("zone", zone)
    put("utc_offset_minutes", utcOffsetMinutes)
    device?.let { put("device", it.take(MAX_TEXT)) }
    language?.let { put("language", it.take(MAX_TEXT)) }
    batteryPercent?.let { put("battery_percent", it.coerceIn(0, 100)) }
    charging?.let { put("charging", it) }
    network?.let { put("network", it.take(MAX_TEXT)) }
    location?.let { place ->
        putJsonObject("location") {
            put("latitude", rounded(place.latitude))
            put("longitude", rounded(place.longitude))
            place.accuracyMeters?.let { put("accuracy_m", it.coerceAtLeast(MIN_ACCURACY_M)) }
            place.ageMinutes?.let { put("age_minutes", it.coerceAtLeast(0)) }
        }
    }
}

/** Three decimals: about 100 m, as the context only needs the neighbourhood. */
private fun rounded(degrees: Double): Double = round(degrees * 1000) / 1000

/** Rounded positions are no better than this. */
private const val MIN_ACCURACY_M = 100
private const val MAX_TEXT = 64
