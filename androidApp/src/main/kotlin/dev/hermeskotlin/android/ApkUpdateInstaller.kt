package dev.hermeskotlin.android

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.update.AppUpdate
import dev.hermeskotlin.core.update.UpdateNetwork
import dev.hermeskotlin.core.update.VerifiedFile
import dev.hermeskotlin.core.update.downloadVerified
import dev.hermeskotlin.core.update.updateNetworkDecision
import dev.hermeskotlin.ui.update.UpdateDownload
import dev.hermeskotlin.ui.update.VerifyingUpdateInstaller
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * The phone's way to take an update from the banner: the release's APK is downloaded into the app's cache (on Wi-Fi
 * only when that's set), checked against the release's published SHA-256, and only then handed to Android's own
 * installer, where the user confirms. A release with no checksum isn't downloaded here: the banner opens it in the
 * browser, as before. Nothing installs without the user's tap and Android's installer.
 */
class ApkUpdateInstaller(private val context: Context, private val settings: SettingsStore) : VerifyingUpdateInstaller {

    private val _download = MutableStateFlow<UpdateDownload>(UpdateDownload.Idle)
    override val download: StateFlow<UpdateDownload> = _download.asStateFlow()

    override suspend fun install(update: AppUpdate): Boolean {
        if (!update.verifiable) return false
        // Wi-Fi only: wait for an unmetered network with Data Saver off. Leaving the screen stops the wait.
        while (updateNetworkDecision(settings.settings.value?.updateWifiOnly == true, unmetered(), dataSaver()) == UpdateNetwork.WaitForWifi) {
            _download.value = UpdateDownload.WaitingForWifi
            delay(WIFI_POLL_MS)
        }
        _download.value = UpdateDownload.Downloading(null)
        val result = downloadVerified(
            update,
            File(context.cacheDir, UPDATES_DIR),
            onProgress = { _download.value = UpdateDownload.Downloading(it) },
            onVerifying = { _download.value = UpdateDownload.Verifying },
        )
        when (result) {
            VerifiedFile.NoChecksum -> {
                _download.value = UpdateDownload.Idle
                return false
            }
            VerifiedFile.Mismatch -> {
                _download.value = UpdateDownload.Mismatch
                return true
            }
            is VerifiedFile.Failed -> {
                _download.value = UpdateDownload.Failed
                return true
            }
            is VerifiedFile.Ready -> {
                // Android 8 and later ask the user to let this app install apps; the file stays for the next tap.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
                    _download.value = UpdateDownload.NeedsPermission
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                    return true
                }
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.attachments", result.file)
                val opened = runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW)
                            .setDataAndType(uri, APK_TYPE)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }.isSuccess
                _download.value = if (opened) UpdateDownload.Ready else UpdateDownload.Failed
                return true
            }
        }
    }

    private fun connectivity(): ConnectivityManager? = context.getSystemService(ConnectivityManager::class.java)

    private fun unmetered(): Boolean {
        val cm = connectivity() ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    private fun dataSaver(): Boolean = connectivity()?.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED

    private companion object {
        /** Under the cache, in the attachments provider's `updates/` path. */
        const val UPDATES_DIR = "updates"
        const val APK_TYPE = "application/vnd.android.package-archive"
        const val WIFI_POLL_MS = 5_000L
    }
}
