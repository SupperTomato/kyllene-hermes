package dev.hermeskotlin.ui.reach

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.hermeskotlin.core.reach.reachBatteryAdvice

@Composable
internal actual fun rememberReachDeviceState(): ReachDeviceState {
    val context = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    // Back from the system settings, what was changed there shows at once.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { version++ }
    return remember(context, version) { reachReadDevice(context) }
}

private fun reachReadDevice(context: Context): ReachDeviceState {
    val power = context.getSystemService(PowerManager::class.java)
    return ReachDeviceState(
        notificationsAllowed = runCatching { NotificationManagerCompat.from(context).areNotificationsEnabled() }.getOrNull(),
        batteryUnrestricted = runCatching { power?.isIgnoringBatteryOptimizations(context.packageName) }.getOrNull(),
        microphoneAllowed = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
        batteryAdvice = reachBatteryAdvice(Build.MANUFACTURER.orEmpty(), Build.BRAND.orEmpty()),
    )
}

@Composable
internal actual fun rememberReachBatterySettings(): (() -> Unit)? {
    val context = LocalContext.current
    return remember<() -> Unit>(context) {
        {
            // App info is where One UI and stock Android both put Battery › Unrestricted; the list of apps that
            // aren't optimised is the fallback. (Asking for the exemption directly needs a permission the app
            // doesn't declare.)
            reachOpen(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) ||
                reachOpen(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) ||
                reachOpen(context, Intent(Settings.ACTION_SETTINGS))
        }
    }
}

@Composable
internal actual fun rememberReachNotificationSettings(): (() -> Unit)? {
    val context = LocalContext.current
    return remember<() -> Unit>(context) {
        {
            reachOpen(context, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) ||
                reachOpen(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        }
    }
}

private fun reachOpen(context: Context, intent: Intent): Boolean {
    if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return runCatching { context.startActivity(intent) }.isSuccess
}
