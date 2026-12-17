package dev.hermeskotlin.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

@Composable
actual fun rememberWear3Permissions(): Wear3Permissions {
    val context = LocalContext.current
    val pending = remember { arrayOfNulls<(Boolean) -> Unit>(1) }
    val prompt = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        val then = pending[0] ?: return@rememberLauncherForActivityResult
        pending[0] = null
        // Notifications may be refused: the link still works, its notice just doesn't show.
        then(results.filterKeys { it != Manifest.permission.POST_NOTIFICATIONS }.values.all { it })
    }
    return remember(context) {
        object : Wear3Permissions {
            override fun granted(permission: Wear3Permission): Boolean = wear3Needed(permission, withNotifications = false).all {
                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
            }

            override fun ask(permission: Wear3Permission, then: (Boolean) -> Unit) {
                if (granted(permission)) return then(true)
                pending[0] = then
                runCatching { prompt.launch(wear3Needed(permission, withNotifications = true).toTypedArray()) }.onFailure {
                    pending[0] = null
                    then(false)
                }
            }
        }
    }
}

private fun wear3Needed(permission: Wear3Permission, withNotifications: Boolean): List<String> = when (permission) {
    Wear3Permission.Bluetooth -> buildList {
        if (Build.VERSION.SDK_INT >= 31) {
            add(Manifest.permission.BLUETOOTH_SCAN)
            add(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        // The link's own notification, which keeps it up out of sight.
        if (withNotifications && Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }
    Wear3Permission.Camera -> listOf(Manifest.permission.CAMERA)
}

