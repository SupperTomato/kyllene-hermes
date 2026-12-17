package dev.hermeskotlin.ui.files

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import dev.hermeskotlin.core.chat.OutgoingAttachment
import dev.hermeskotlin.ui.LocalAppSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Where in a clip of [durationMs] its frames are taken: at 10, 50 and 90 per cent; the start when it has no length. */
fun filesFrameTimes(durationMs: Long): List<Long> =
    if (durationMs <= 0) listOf(0L) else FILES_FRAME_POINTS.map { durationMs * it / 100 }

private val FILES_FRAME_POINTS = listOf(10L, 50L, 90L)

/** Longest edge of a frame sent for a video: enough to see what's in it, a fraction of a full frame's tokens. */
const val FILES_FRAME_EDGE = 1280

private val FILES_VIDEO_EXTENSIONS = setOf("mp4", "mov", "m4v", "webm", "mkv", "3gp", "avi")

/** Whether [attachment] is a video clip. */
fun filesIsVideo(attachment: OutgoingAttachment): Boolean =
    attachment.mimeType.startsWith("video/") ||
        attachment.name.substringAfterLast('.', "").lowercase() in FILES_VIDEO_EXTENSIONS

/** The name of [video]'s frame number [index] (from 0): `clip-frame-1.jpg`. */
fun filesFrameName(video: String, index: Int): String = "${video.substringBeforeLast('.').ifBlank { "video" }}-frame-${index + 1}.jpg"

/** Frames of [video] at [filesFrameTimes] as JPEG pictures to attach; empty where they can't be read here. */
internal expect suspend fun filesVideoFrames(video: OutgoingAttachment, maxEdge: Int): List<OutgoingAttachment>

/**
 * Wraps the composer's [add] so a video picked also brings three of its frames as pictures, after it, once they're
 * read (Settings › Chat › Video frames). The video itself goes as before.
 */
@Composable
internal fun rememberFilesVideoFrames(add: (List<OutgoingAttachment>) -> Unit): (List<OutgoingAttachment>) -> Unit {
    val on = LocalAppSettings.current.filesAttachments.videoFrames
    val scope = rememberCoroutineScope()
    val latestAdd by rememberUpdatedState(add)
    val latestOn by rememberUpdatedState(on)
    return remember {
        { picked: List<OutgoingAttachment> ->
            latestAdd(picked)
            if (latestOn) picked.filter(::filesIsVideo).forEach { video ->
                scope.launch {
                    val frames = try {
                        filesVideoFrames(video, FILES_FRAME_EDGE)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        emptyList()
                    }
                    if (frames.isNotEmpty()) latestAdd(frames)
                }
            }
        }
    }
}
