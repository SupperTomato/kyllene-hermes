package dev.hermeskotlin.android.phone

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.content.ContextCompat
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.tools3.PhoneWifi
import dev.hermeskotlin.core.phone.tools3.parseWifiArgs
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.Inet4Address

/**
 * `phone_wifi`: the Wi-Fi network the phone is on (its name, signal, band and channel, link speed, the phone's address
 * on it), and with `scan` the networks around it from the phone's last scan, strongest first (name, signal, band,
 * channel, security; never their hardware addresses). Android shows network names only to an app with precise
 * location, asked for when the tool is turned on; the chat's phone-data guard turns on, as the names say where the
 * phone is. Behaviour after HermesBridge's WifiTool (no licence: reimplemented).
 */
internal class Tools3Wifi(private val context: Context) {

    @Suppress("DEPRECATION") // connectionInfo and scanResults: still the plain way to read them without callbacks.
    fun run(args: JsonObject): JsonObject {
        val request = parseWifiArgs(args)
        val wifi = context.getSystemService(WifiManager::class.java) ?: throw PhoneToolException("The phone has no Wi-Fi.")
        val located = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val locationOn = context.getSystemService(LocationManager::class.java)?.let {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) it.isLocationEnabled else true
        } != false
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val wifiNetwork = connectivity?.allNetworks?.firstOrNull { n ->
            connectivity.getNetworkCapabilities(n)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }
        return buildJsonObject {
            put("wifi_on", wifi.isWifiEnabled)
            val info = wifi.connectionInfo
            val connected = wifiNetwork != null
            put("connected", connected)
            if (connected && info != null) {
                PhoneWifi.ssid(info.ssid)?.let { put("ssid", it) }
                if (info.rssi > -127) {
                    put("signal_dbm", info.rssi)
                    put("signal_level", WifiManager.calculateSignalLevel(info.rssi, 5))
                }
                if (info.frequency > 0) {
                    put("frequency_mhz", info.frequency)
                    PhoneWifi.band(info.frequency)?.let { put("band", it) }
                    PhoneWifi.channel(info.frequency)?.let { put("channel", it) }
                }
                if (info.linkSpeed > 0) put("link_speed_mbps", info.linkSpeed)
                if (wifiNetwork != null && connectivity != null) {
                    val n = wifiNetwork
                    connectivity.getLinkProperties(n)?.linkAddresses?.firstOrNull { it.address is Inet4Address }?.address?.hostAddress?.let { put("local_ip", it) }
                    connectivity.getNetworkCapabilities(n)?.let { caps ->
                        put("internet", caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
                        put("metered", !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
                    }
                }
            }
            if (request.scan) {
                val nearby = if (located) wifi.scanResults.orEmpty() else emptyList()
                val networks = nearby.filter { PhoneWifi.ssid(it.SSID) != null }
                    .groupBy { it.SSID }
                    .map { (_, same) -> same.maxBy { it.level } }
                    .sortedByDescending { it.level }
                    .take(request.limit)
                put("nearby", JsonArray(networks.map { r ->
                    buildJsonObject {
                        put("ssid", PhoneWifi.ssid(r.SSID)!!)
                        put("signal_dbm", r.level)
                        put("signal_level", WifiManager.calculateSignalLevel(r.level, 5))
                        PhoneWifi.band(r.frequency)?.let { put("band", it) }
                        PhoneWifi.channel(r.frequency)?.let { put("channel", it) }
                        put("security", PhoneWifi.security(r.capabilities.orEmpty()))
                    }
                }))
            }
            when {
                !located -> put("note", "Kyllene may not use precise location, so Android hides network names; the user can allow it in Settings › Phone tools › Wi-Fi.")
                !locationOn -> put("note", "Location is off on the phone, so Android hides network names.")
                request.scan -> put("note", "Nearby networks are from the phone's last scan; Android limits how often apps may scan.")
            }
        }
    }
}
