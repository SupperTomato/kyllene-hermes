package dev.hermeskotlin.ui.chatextras4

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Video
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.OutgoingAttachment
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.SheetAction
import dev.hermeskotlin.designsystem.well
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.warning
import dev.hermeskotlin.ui.chat.AttachmentPicker
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/** A video just recorded, waiting for Use or Retake. */
data class VideoCapture(val frame: ImageBitmap?, val seconds: Long, val bytes: Long) {
    /** Past the gateway's upload limit ([OutgoingAttachment.MAX_BYTES]): Use is off. */
    val tooLarge: Boolean get() = bytes > OutgoingAttachment.MAX_BYTES
}

/** The + sheet's Record video row, where the picker can record (Android). */
@Composable
fun ChatExtras4AttachVideo(picker: AttachmentPicker, pick: (() -> Unit) -> Unit) {
    if (!picker.canRecordVideo) return
    SheetAction(stringResource(Res.string.cx4_video_record), Lucide.Video, onClick = { pick(picker::recordVideo) })
}

/** The review: the first frame, its length and size, and Use, Retake or Discard. */
@Composable
fun VideoReviewDialog(capture: VideoCapture?, onUse: () -> Unit, onRetake: () -> Unit, onDiscard: () -> Unit) {
    val shown = capture ?: return
    dev.hermeskotlin.designsystem.components.Dialog(
        visible = true,
        onDismissRequest = onDiscard,
        title = stringResource(Res.string.cx4_video_review_title),
        actions = {
            Button(stringResource(Res.string.cx4_video_discard), onClick = onDiscard, variant = ButtonVariant.Ghost)
            Button(stringResource(Res.string.cx4_video_retake), onClick = onRetake, variant = ButtonVariant.Secondary)
            Button(stringResource(Res.string.cx4_video_use), onClick = onUse, enabled = !shown.tooLarge)
        },
    ) { VideoReviewBody(shown) }
}

@Composable
internal fun VideoReviewBody(capture: VideoCapture) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 320.dp).clip(shape).background(Theme[colors][well], shape),
        contentAlignment = Alignment.Center,
    ) {
        if (capture.frame != null) {
            Image(capture.frame, contentDescription = stringResource(Res.string.cx4_video_frame), contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth())
        } else {
            UnstyledIcon(Lucide.Video, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(36.dp))
        }
    }
    val mb = ((capture.bytes + 99_999) / 100_000) / 10.0
    Text(
        stringResource(Res.string.cx4_video_facts, formatSeconds(capture.seconds), mb.toString()),
        style = Theme[typography][caption],
        color = Theme[colors][textSecondary],
    )
    if (capture.tooLarge) {
        Text(
            stringResource(Res.string.cx4_video_too_large, (OutgoingAttachment.MAX_BYTES / 1_000_000).toString()),
            style = Theme[typography][caption],
            color = Theme[colors][warning],
        )
    }
}

/** 75 as "1:15". */
internal fun formatSeconds(seconds: Long): String = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
