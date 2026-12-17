package dev.hermeskotlin.core.connection

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * The phone's default network, which changes when Wi-Fi comes and goes (home Wi-Fi to mobile data on Tailscale,
 * say). Registering reports the network already in use, which is not a change; a different one later is.
 */
class AndroidNetworkChanges(private val context: Context) : NetworkChanges {

    override fun changes(): Flow<Unit> = callbackFlow {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        if (manager == null) {
            close()
            return@callbackFlow
        }
        var current: Network? = manager.activeNetwork
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                // The same network again (its capabilities changed) keeps its sockets.
                if (network == current) return
                current = network
                trySend(Unit)
            }

            override fun onLost(network: Network) {
                if (network == current) current = null
            }
        }
        try {
            manager.registerDefaultNetworkCallback(callback)
        } catch (e: RuntimeException) {
            // Too many callbacks registered, or no permission: the connection just keeps its own heartbeat.
            close()
            return@callbackFlow
        }
        awaitClose { runCatching { manager.unregisterNetworkCallback(callback) } }
    }
}
