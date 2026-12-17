package dev.hermeskotlin.ui.reach

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import dev.hermeskotlin.core.reach.ACCESS_LOCAL_NETWORK_PERMISSION

@Composable
internal actual fun rememberReachLocalNetworkRequest(): ((onResult: (Boolean) -> Unit) -> Unit)? {
    // The callback of the request in flight; one prompt shows at a time.
    val pending = remember { arrayOfNulls<(Boolean) -> Unit>(1) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val onResult = pending[0] ?: return@rememberLauncherForActivityResult
        pending[0] = null
        onResult(granted)
    }
    return remember(launcher) {
        { onResult ->
            pending[0] = onResult
            // A device that can't show it (no activity to host it) counts as a refusal rather than a crash.
            if (runCatching { launcher.launch(ACCESS_LOCAL_NETWORK_PERMISSION) }.isFailure) {
                pending[0] = null
                onResult(false)
            }
        }
    }
}

@Composable
internal actual fun rememberReachAppSettings(): (() -> Unit)? {
    val context = LocalContext.current
    return remember<() -> Unit>(context) {
        {
            fun open(intent: Intent): Boolean {
                if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                return runCatching { context.startActivity(intent) }.isSuccess
            }
            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) ||
                open(Intent(Settings.ACTION_SETTINGS))
        }
    }
}
