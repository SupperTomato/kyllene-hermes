package dev.hermeskotlin.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

@Composable
internal actual fun rememberOps4DeviceLines(): () -> List<String> {
    val context = LocalContext.current.applicationContext
    return remember(context) {
        {
            val notifications = NotificationManagerCompat.from(context)
            buildList {
                add("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                add("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
                add("Notifications allowed: ${notifications.areNotificationsEnabled()}")
                if (Build.VERSION.SDK_INT >= 33) {
                    add("Notification permission: ${ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED}")
                }
                context.getSystemService(PowerManager::class.java)?.let { power ->
                    add("Battery optimisation exempt: ${power.isIgnoringBatteryOptimizations(context.packageName)}")
                    add("Battery saver on: ${power.isPowerSaveMode}")
                }
                add("Notification channels:")
                for (channel in notifications.notificationChannelsCompat.sortedBy { it.id }) {
                    add("  ${channel.id}: importance ${channel.importance}")
                }
            }
        }
    }
}
