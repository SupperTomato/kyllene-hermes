package dev.hermeskotlin.ui.replycards

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.Film
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.media.LinkPreview
import dev.hermeskotlin.core.replycards.ReplyVideoLinks
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.chat.LocalLinkPreviewLoader
import dev.hermeskotlin.ui.chat.hostOf
import dev.hermeskotlin.ui.chat.rememberDecodedImage
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * Draws [page] (ReplyVideoLinks.playerPage) in the sandboxed viewer with network allowed for it; false where the
 * platform can't, and the card opens the video outside the app instead.
 */
@Composable
internal expect fun ReplyVideoPlayer(page: String, name: String, modifier: Modifier): Boolean

/** Up to three video links in a finished reply, as cards. Nothing loads until Play, except a thumbnail with link previews on. */
@Composable
internal fun VideoCards(message: ChatMessage.Assistant, text: String) {
    val settings = LocalAppSettings.current
    if (message.streaming || !settings.replyCards.videoCards) return
    val videos = remember(text) { runCatching { ReplyVideoLinks.find(text) }.getOrDefault(emptyList()) }
    if (videos.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        videos.forEach { video -> key(video.url) { VideoCard(video, settings.showLinkPreviews) } }
    }
}

@Composable
private fun VideoCard(video: ReplyVideoLinks.Video, previews: Boolean) {
    var playing by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<LinkPreview?>(null) }
    val load = LocalLinkPreviewLoader.current
    // A thumbnail and title are fetched only as reply link previews are: with Settings › Link previews on.
    if (previews && video.site != ReplyVideoLinks.Site.File) {
        LaunchedEffect(video.url, load) { preview = runCatching { load(video.url) }.getOrNull() }
    }
    val uris = LocalUriHandler.current
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    val site = when (video.site) {
        ReplyVideoLinks.Site.YouTube -> "YouTube"
        ReplyVideoLinks.Site.Vimeo -> "Vimeo"
        ReplyVideoLinks.Site.File -> hostOf(video.url)
    }
    val title = preview?.title?.takeIf { it.isNotBlank() } ?: video.url.substringAfterLast('/').substringBefore('?').takeIf { video.site == ReplyVideoLinks.Site.File } ?: site
    Column(Modifier.widthIn(max = 480.dp).fillMaxWidth().clip(shape).border(1.dp, Theme[colors][stroke], shape)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Theme[colors][well]), contentAlignment = Alignment.Center) {
            var embedded = false
            if (playing) {
                val page = remember(video) { ReplyVideoLinks.playerPage(video) }
                embedded = ReplyVideoPlayer(page, title, Modifier.fillMaxSize())
                if (!embedded) {
                    LaunchedEffect(video.url) {
                        playing = false
                        runCatching { uris.openUri(video.url) }
                    }
                }
            }
            if (!embedded) {
                val image = preview?.image?.let { rememberDecodedImage(it, maxEdge = 640).bitmap }
                if (image != null) Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else UnstyledIcon(Lucide.Film, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(28.dp))
                Box(Modifier.size(52.dp).background(Theme[colors][inverse].copy(alpha = 0.7f), CircleShape), contentAlignment = Alignment.Center) {
                    UnstyledIcon(Lucide.Play, contentDescription = null, tint = Theme[colors][onInverse], modifier = Modifier.size(24.dp))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(Modifier.weight(1f)) {
                Text(title, style = Theme[typography][bodySmall], color = Theme[colors][text], maxLines = 2, overflow = TextOverflow.Ellipsis)
                val from = if (video.startSeconds > 0) stringResource(Res.string.rcards_video_from, ReplyVideoLinks.clock(video.startSeconds)) else null
                Text(listOfNotNull(site, from).joinToString(" · "), style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1)
            }
            if (playing) Button(stringResource(Res.string.rcards_close), onClick = { playing = false }, size = ButtonSize.Small, variant = ButtonVariant.Ghost, leadingIcon = Lucide.X)
            else Button(stringResource(Res.string.rcards_video_play), onClick = { playing = true }, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.Play)
            Button(stringResource(Res.string.rcards_open), onClick = { runCatching { uris.openUri(video.url) } }, size = ButtonSize.Small, variant = ButtonVariant.Ghost, leadingIcon = Lucide.ExternalLink)
        }
    }
}
