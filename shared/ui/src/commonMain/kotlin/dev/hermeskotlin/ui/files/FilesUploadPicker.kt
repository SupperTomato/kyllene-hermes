package dev.hermeskotlin.ui.files

import androidx.compose.runtime.Composable
import dev.hermeskotlin.core.chat.OutgoingAttachment
import dev.hermeskotlin.core.gateway.GatewayUrl

/** The system's file picker for an upload to the gateway: files go as they are, photos not scaled or re-encoded. */
interface FilesUploadPicker {
    fun pick()
}

/**
 * A picker that hands what was chosen to [onPicked], each read as it uploads ([OutgoingAttachment.source]) where its
 * size is known; [onError] gets a sentence for one that couldn't be opened.
 */
@Composable
expect fun rememberFilesUploadPicker(onPicked: (List<OutgoingAttachment>) -> Unit, onError: (String) -> Unit): FilesUploadPicker

/** More for the file manager from the rest of this area (a download to the device); nothing extra by default. */
@Composable
internal fun filesEntryExtras(gateway: GatewayUrl, profile: String?): FilesEntryExtras = FilesEntryExtras()
