package dev.hermeskotlin.ui.settings

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.hermeskotlin.ui.resources.Res
import dev.hermeskotlin.ui.resources.ptl4_at_admin_explanation
import kotlinx.coroutines.Dispatchers
import org.jetbrains.compose.resources.stringResource
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

@Composable
actual fun rememberAntiTheftPhone(): AntiTheftPhone? {
    val context = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { version++ }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { version++ }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { version++ }
    val explanation = stringResource(Res.string.ptl4_at_admin_explanation)
    return remember(version, explanation) { AndroidAntiTheftPhone(context, explanation, { ask.launch(it) }, { open.launch(it) }) }
}

/**
 * Android's side of the Anti-theft page. The device-admin receiver is androidApp's phonetools4.TheftAdminReceiver,
 * named here by its class name (this module can't see androidApp): it's enabled only when the user asks to allow the
 * lock, and androidApp gives the admin up again when the lock tool or anti-theft goes off.
 */
private class AndroidAntiTheftPhone(
    private val context: Context,
    /** Why Luna asks to be a device admin, shown on Android's screen. */
    private val explanation: String,
    private val ask: (Array<String>) -> Unit,
    private val open: (Intent) -> Unit,
) : AntiTheftPhone {
    private val admin = ComponentName(context.packageName, "dev.hermeskotlin.android.phonetools4.TheftAdminReceiver")

    override fun missing(need: AntiTheftNeed): Boolean = when (need) {
        AntiTheftNeed.Camera -> !granted(Manifest.permission.CAMERA)
        AntiTheftNeed.Microphone -> !granted(Manifest.permission.RECORD_AUDIO)
        AntiTheftNeed.Location -> !granted(Manifest.permission.ACCESS_FINE_LOCATION) && !granted(Manifest.permission.ACCESS_COARSE_LOCATION)
        AntiTheftNeed.BackgroundLocation -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        AntiTheftNeed.Overlay -> !runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)
        AntiTheftNeed.DeviceAdmin -> context.getSystemService(DevicePolicyManager::class.java)?.isAdminActive(admin) != true
        AntiTheftNeed.PhoneState -> !granted(Manifest.permission.READ_PHONE_STATE)
    }

    override fun request(need: AntiTheftNeed) {
        runCatching {
            when (need) {
                AntiTheftNeed.Camera -> ask(arrayOf(Manifest.permission.CAMERA))
                AntiTheftNeed.Microphone -> ask(arrayOf(Manifest.permission.RECORD_AUDIO))
                AntiTheftNeed.Location -> ask(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                // Android asks for "all the time" on its own, after the plain location permission.
                AntiTheftNeed.BackgroundLocation -> if (missing(AntiTheftNeed.Location)) {
                    request(AntiTheftNeed.Location)
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ask(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION))
                }
                AntiTheftNeed.Overlay -> open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + context.packageName)))
                AntiTheftNeed.DeviceAdmin -> {
                    context.packageManager.setComponentEnabledSetting(admin, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
                    open(
                        Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                            .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin)
                            .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, explanation),
                    )
                }
                AntiTheftNeed.PhoneState -> ask(arrayOf(Manifest.permission.READ_PHONE_STATE))
            }
        }
    }

    private fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED

    private fun dir() = File(context.filesDir, "phonetools4/theft")

    override suspend fun files(): List<TheftFile> = withContext(Dispatchers.IO) {
        val format = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
        dir().listFiles().orEmpty().filter { it.isFile }.sortedByDescending { it.name }.map {
            TheftFile(it.name, format.format(Date(it.lastModified())), it.length(), photo = it.name.endsWith(".jpg"))
        }
    }

    override fun share(name: String) {
        runCatching {
            val source = File(dir(), File(name).name)
            if (!source.isFile) return
            // Shared through the app's own provider, from a copy in the cache's shared folder.
            val copy = File(File(context.cacheDir, "shared").apply { mkdirs() }, source.name)
            source.copyTo(copy, overwrite = true)
            val uri = FileProvider.getUriForFile(context, context.packageName + ".attachments", copy)
            val send = Intent(Intent.ACTION_SEND)
                .setType(if (name.endsWith(".jpg")) "image/jpeg" else "audio/mp4")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    override fun deleteAll() {
        dir().listFiles().orEmpty().forEach { it.delete() }
    }
}
