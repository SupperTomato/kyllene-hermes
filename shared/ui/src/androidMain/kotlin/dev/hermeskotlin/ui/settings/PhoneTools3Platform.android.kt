package dev.hermeskotlin.ui.settings

import android.app.Activity
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

@Composable
actual fun rememberPhoneTools3Platform(): PhoneTools3Platform {
    val context = LocalContext.current
    // Bumped when the user may have changed something in Android's settings and come back.
    var version by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { version++ }
    return remember(version) { AndroidPhoneTools3Platform(context) }
}

private class AndroidPhoneTools3Platform(private val context: Context) : PhoneTools3Platform {

    override fun missing(need: PhoneTools3Need): Boolean = when (need) {
        PhoneTools3Need.ExactAlarms -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() != true
        PhoneTools3Need.FullScreen -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            context.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() != true
    }

    override fun request(need: PhoneTools3Need) {
        when (need) {
            // Android 12 and later: "Alarms & reminders", a switch on Kyllene's own page.
            PhoneTools3Need.ExactAlarms -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                open(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).setData(Uri.fromParts("package", context.packageName, null)))
            }
            PhoneTools3Need.FullScreen -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                open(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).setData(Uri.fromParts("package", context.packageName, null)))
            }
        }
    }

    private fun open(intent: Intent): Boolean {
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(intent) }.isSuccess
    }
}
