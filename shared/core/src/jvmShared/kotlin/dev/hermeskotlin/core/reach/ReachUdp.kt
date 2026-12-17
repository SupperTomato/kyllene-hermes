package dev.hermeskotlin.core.reach

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

internal actual suspend fun reachSendUdp(host: String, port: Int, payload: ByteArray): Boolean = withContext(Dispatchers.IO) {
    runCatching {
        DatagramSocket().use { socket ->
            socket.broadcast = true
            socket.send(DatagramPacket(payload, payload.size, InetAddress.getByName(host), port))
        }
        true
    }.getOrDefault(false)
}
