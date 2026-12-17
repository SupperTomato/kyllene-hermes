package dev.hermeskotlin.ui.entry3

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/** Kyllene's screen-reading fallback, as Android lists it among the enabled accessibility services. */
const val ENTRY3_READER_SERVICE = "dev.hermeskotlin.android.entry3.Entry3ScreenReaderService"

@Composable
actual fun rememberEntry3Phone(): Entry3Phone? {
    val context = LocalContext.current
    // Read again on every return to the page: the user may have just allowed something in the system's pages.
    var generation by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) generation++ }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val bluetooth = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { generation++ }
    val calendar = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { generation++ }
    return remember(generation) { AndroidEntry3Phone(context, { bluetooth.launch(it) }, { calendar.launch(it) }) }
}

private class AndroidEntry3Phone(
    private val context: Context,
    private val askBluetoothPermission: (String) -> Unit,
    private val askCalendarPermission: (String) -> Unit,
) : Entry3Phone {
    private fun granted(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    override val bluetoothAllowed: Boolean = Build.VERSION.SDK_INT < 31 || granted(Manifest.permission.BLUETOOTH_CONNECT)
    override val calendarAllowed: Boolean = granted(Manifest.permission.READ_CALENDAR)
    override val overlayAllowed: Boolean = runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)
    override val readerOn: Boolean = runCatching {
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            .split(':').any { it.equals("${context.packageName}/$ENTRY3_READER_SERVICE", ignoreCase = true) }
    }.getOrDefault(false)

    @SuppressLint("MissingPermission") // bluetoothAllowed is checked.
    override fun pairedDevices(): List<Entry3Device> {
        if (!bluetoothAllowed) return emptyList()
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return emptyList()
        return runCatching {
            adapter.bondedDevices.orEmpty().map { device ->
                val cls = device.bluetoothClass?.deviceClass
                Entry3Device(
                    address = device.address,
                    name = device.name?.takeIf { it.isNotBlank() } ?: device.address,
                    car = cls == BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO || cls == BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE,
                )
            }.sortedWith(compareByDescending<Entry3Device> { it.car }.thenBy { it.name.lowercase() })
        }.getOrDefault(emptyList())
    }

    override fun askBluetooth() {
        if (Build.VERSION.SDK_INT >= 31) askBluetoothPermission(Manifest.permission.BLUETOOTH_CONNECT)
    }

    override fun askCalendar() = askCalendarPermission(Manifest.permission.READ_CALENDAR)

    override fun openOverlaySettings() = open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))

    override fun openAccessibilitySettings() = open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))

    private fun open(intent: Intent) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
