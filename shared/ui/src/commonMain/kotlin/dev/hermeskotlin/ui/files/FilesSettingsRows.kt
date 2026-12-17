package dev.hermeskotlin.ui.files

import androidx.compose.runtime.Composable
import com.composables.icons.lucide.Film
import com.composables.icons.lucide.Link
import com.composables.icons.lucide.Lucide
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.SwitchRow
import org.jetbrains.compose.resources.stringResource

/** Settings › Chat rows of the files-attachments port: pasted links, long pastes, video frames. */
@Composable
internal fun FilesAttachmentsSettingsRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val files = settings.filesAttachments
    Divider()
    SwitchRow(
        title = stringResource(Res.string.files3_settings_url),
        detail = stringResource(Res.string.files3_settings_url_detail),
        checked = files.urlPasteOffer,
        onCheckedChange = { on -> onUpdate { it.copy(filesAttachments = it.filesAttachments.copy(urlPasteOffer = on)) } },
        icon = Lucide.Link,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.files3_settings_frames),
        detail = stringResource(Res.string.files3_settings_frames_detail),
        checked = files.videoFrames,
        onCheckedChange = { on -> onUpdate { it.copy(filesAttachments = it.filesAttachments.copy(videoFrames = on)) } },
        icon = Lucide.Film,
    )
}
