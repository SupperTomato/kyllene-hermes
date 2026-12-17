package dev.hermeskotlin.core.reach

import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** [text] as a MAC address (`aa:bb:cc:dd:ee:ff`, dashes, dots or none), or null when it isn't one. */
fun reachParseMac(text: String): ByteArray? {
    val hex = text.trim().filter { it !in ":-. " }
    if (hex.length != 12 || hex.any { it.lowercaseChar() !in "0123456789abcdef" }) return null
    return ByteArray(6) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}

/** A Wake-on-LAN magic packet for [mac]: six 0xFF bytes, then the address sixteen times (102 bytes). */
fun reachMagicPacket(mac: ByteArray): ByteArray {
    require(mac.size == 6) { "A MAC address has 6 bytes" }
    return ByteArray(6) { 0xFF.toByte() } + ByteArray(16 * 6) { mac[it % 6] }
}

/** Sends [payload] as one UDP datagram to [host]:[port], broadcast allowed; false when it couldn't go. */
internal expect suspend fun reachSendUdp(host: String, port: Int, payload: ByteArray): Boolean

/** How a wake went. */
enum class ReachWakeResult { Sent, NoMac, Failed, LocalNetworkBlocked }

/**
 * Wakes a sleeping gateway PC: a Wake-on-LAN magic packet broadcast on the LAN (this device must be on it), or a
 * request to an always-on helper there ([ReachGatewaySettings.wakeHelperUrl], which gets `{"mac": "…"}` POSTed and
 * sends the packet itself, so it works over a VPN too). Only ever on a tap, or when the user switched on automatic
 * wake for that gateway.
 */
class ReachWake(
    private val http: () -> HttpClient?,
    private val localNetwork: LocalNetworkAccess = LocalNetworkAccess.Open,
    private val udp: suspend (String, Int, ByteArray) -> Boolean = ::reachSendUdp,
) {
    suspend fun wake(settings: ReachGatewaySettings): ReachWakeResult {
        val macText = settings.wakeMac ?: return ReachWakeResult.NoMac
        val mac = reachParseMac(macText) ?: return ReachWakeResult.NoMac
        val helper = settings.wakeHelperUrl?.trim()?.takeIf { it.isNotEmpty() }
        if (helper != null) return if (askHelper(helper, macText.trim())) ReachWakeResult.Sent else ReachWakeResult.Failed
        val target = settings.wakeBroadcast?.trim()?.takeIf { it.isNotEmpty() } ?: BROADCAST
        // A broadcast is local-network traffic: Android 17 holds it back until allowed.
        if (localNetwork.enforced && !localNetwork.granted()) return ReachWakeResult.LocalNetworkBlocked
        val packet = reachMagicPacket(mac)
        // Sent a few times: UDP may drop one, and a waking NIC can miss the first.
        var sent = false
        repeat(3) { sent = udp(target, settings.wakePort, packet) || sent }
        return if (sent) ReachWakeResult.Sent else ReachWakeResult.Failed
    }

    private suspend fun askHelper(url: String, mac: String): Boolean = try {
        val client = http() ?: return false
        client.post(url) {
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("mac", mac) }.toString())
            timeout { requestTimeoutMillis = 10_000 }
        }.status.isSuccess()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    private companion object {
        const val BROADCAST = "255.255.255.255"
    }
}
