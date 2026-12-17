package dev.hermeskotlin.ui.update

import androidx.compose.runtime.Composable
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.flow.StateFlow
import org.jetbrains.compose.resources.stringResource

/** How far an update's download has got, for the banner to say. */
sealed interface UpdateDownload {
    data object Idle : UpdateDownload

    /** Wi-Fi only is on, and the network is metered (or Data Saver is on): it starts once on Wi-Fi. */
    data object WaitingForWifi : UpdateDownload

    /** [percent] when the size is known. */
    data class Downloading(val percent: Int?) : UpdateDownload
    data object Verifying : UpdateDownload

    /** The file isn't the one the release published: it was deleted and nothing was installed. */
    data object Mismatch : UpdateDownload

    /** Android wants the user to allow this app to install apps first. */
    data object NeedsPermission : UpdateDownload

    /** Checked, and handed to the system's installer, where the user finishes. */
    data object Ready : UpdateDownload
    data object Failed : UpdateDownload
}

/**
 * An [UpdateInstaller] that downloads the release's file itself and checks it against the release's published
 * SHA-256 before anything installs it, saying how far it is in [download]. Installing always takes the user's tap
 * and the system's own installer.
 */
interface VerifyingUpdateInstaller : UpdateInstaller {
    val download: StateFlow<UpdateDownload>
}

/** What the banner says of [state]; null for nothing to say. */
@Composable
internal fun updateDownloadText(state: UpdateDownload): String? = when (state) {
    UpdateDownload.Idle -> null
    UpdateDownload.WaitingForWifi -> stringResource(Res.string.appdesk_update_waiting_wifi)
    is UpdateDownload.Downloading -> stringResource(Res.string.appdesk_update_downloading, state.percent?.let { "$it%" } ?: "")
    UpdateDownload.Verifying -> stringResource(Res.string.appdesk_update_verifying)
    UpdateDownload.Mismatch -> stringResource(Res.string.appdesk_update_mismatch)
    UpdateDownload.NeedsPermission -> stringResource(Res.string.appdesk_update_permission)
    UpdateDownload.Ready -> stringResource(Res.string.appdesk_update_ready)
    UpdateDownload.Failed -> stringResource(Res.string.appdesk_update_failed)
}
