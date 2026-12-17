package dev.hermeskotlin.core.reach

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import dev.hermeskotlin.core.gateway.MtlsAppContext

/**
 * Tailscale on Android. Its receiver `IPNReceiver` and its no-UI `AutomationActivity` both take
 * `com.tailscale.ipn.CONNECT_VPN` (tailscale-android's AndroidManifest.xml); the broadcast needs the explicit package
 * since Android 8, and the app is seen through the manifest's `<queries>` entry. Its readiness is only hinted at by a
 * VPN transport: whether the gateway answers is the test.
 */
class AndroidReachTailscale(private val context: () -> Context? = { MtlsAppContext.context }) : ReachTailscale {

    override val available: Boolean = true

    override fun installed(): Boolean = runCatching {
        context()?.packageManager?.getLaunchIntentForPackage(TAILSCALE_PACKAGE) != null
    }.getOrDefault(false)

    @Suppress("DEPRECATION") // allNetworks: a VPN isn't always the default network.
    override fun vpnUp(): Boolean = runCatching {
        val manager = context()?.getSystemService(ConnectivityManager::class.java) ?: return false
        manager.allNetworks.any { manager.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
    }.getOrDefault(false)

    override fun connect(fromTap: Boolean): Boolean {
        val ctx = context() ?: return false
        if (fromTap) {
            // Starting its activity wakes a stopped Tailscale reliably; only from the user's own tap.
            val activity = Intent(CONNECT_VPN).setComponent(ComponentName(TAILSCALE_PACKAGE, "$TAILSCALE_PACKAGE.AutomationActivity"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { ctx.startActivity(activity) }.isSuccess) return true
        }
        val broadcast = Intent(CONNECT_VPN).setPackage(TAILSCALE_PACKAGE)
        return runCatching { ctx.sendBroadcast(broadcast) }.isSuccess && installed()
    }

    override fun open(): Boolean {
        val ctx = context() ?: return false
        val launch = runCatching { ctx.packageManager.getLaunchIntentForPackage(TAILSCALE_PACKAGE) }.getOrNull() ?: return false
        return runCatching { ctx.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }

    private companion object {
        const val CONNECT_VPN = "com.tailscale.ipn.CONNECT_VPN"
    }
}

internal actual fun reachPlatformTailscale(): ReachTailscale = AndroidReachTailscale()
