package dev.hermeskotlin.core.phone.tools3

import kotlinx.serialization.json.JsonObject

/** `phone_wifi`: the Wi-Fi the phone is on, and with [scan] the networks around it (up to [limit], strongest first). */
data class PhoneWifiRequest(val scan: Boolean = false, val limit: Int = 10)

fun parseWifiArgs(args: JsonObject): PhoneWifiRequest =
    PhoneWifiRequest(args.tools3Boolean("scan") ?: false, args.tools3IntIn("limit", 1..MAX_WIFI_NETWORKS, 10))

const val MAX_WIFI_NETWORKS = 30

object PhoneWifi {
    /** The Wi-Fi channel of [mhz], or null for a frequency that isn't one. */
    fun channel(mhz: Int): Int? = when (mhz) {
        2484 -> 14
        in 2412..2472 -> (mhz - 2407) / 5
        in 5160..5885 -> (mhz - 5000) / 5
        in 5955..7115 -> (mhz - 5950) / 5
        else -> null
    }

    /** "2.4 GHz", "5 GHz" or "6 GHz". */
    fun band(mhz: Int): String? = when (mhz) {
        in 2400..2500 -> "2.4 GHz"
        in 4900..5900 -> "5 GHz"
        in 5925..7125 -> "6 GHz"
        else -> null
    }

    /** The security a scan result's capabilities name: open, WEP, WPA, WPA2, WPA3 (or OWE for enhanced open). */
    fun security(capabilities: String): String = when {
        "SAE" in capabilities -> "WPA3"
        "OWE" in capabilities -> "OWE"
        "RSN" in capabilities || "WPA2" in capabilities -> "WPA2"
        "WPA" in capabilities -> "WPA"
        "WEP" in capabilities -> "WEP"
        else -> "open"
    }

    /** A network's name as Android gives it, without its quotes; null when Android hides it (no location access). */
    fun ssid(raw: String?): String? {
        val name = raw?.removeSurrounding("\"")?.takeIf { it.isNotBlank() } ?: return null
        return name.takeIf { it != UNKNOWN_SSID && it != "0x" }
    }

    const val UNKNOWN_SSID = "<unknown ssid>"
}
