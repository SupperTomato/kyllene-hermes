package dev.hermeskotlin.ui.approvals3

import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

@Composable
internal actual fun rememberApprovals3RingtonePicker(onPicked: (String?) -> Unit): ((current: String?) -> Unit)? {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val picked = result.data?.let {
            if (Build.VERSION.SDK_INT >= 33) {
                it.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                it.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            }
        }
        // The phone's own ringtone, or "Default": kept as none, so it follows the phone's setting.
        val default = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        onPicked(picked?.takeIf { it != default && !RingtoneManager.isDefault(it) }?.toString())
    }
    return remember(launcher) {
        { current ->
            val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_RINGTONE)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                .putExtra(
                    RingtoneManager.EXTRA_RINGTONE_EXISTING_URI,
                    current?.let(Uri::parse) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
                )
            runCatching { launcher.launch(intent) }
        }
    }
}

@Composable
internal actual fun approvals3RingtoneName(uri: String?, fallback: String): String {
    val context = LocalContext.current
    return remember(uri, fallback) {
        if (uri == null) return@remember fallback
        runCatching { RingtoneManager.getRingtone(context, Uri.parse(uri))?.getTitle(context) }.getOrNull()?.takeIf { it.isNotBlank() } ?: fallback
    }
}
