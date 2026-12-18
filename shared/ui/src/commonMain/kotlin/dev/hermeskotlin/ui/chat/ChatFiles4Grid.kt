package dev.hermeskotlin.ui.chat

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.File
import com.composables.icons.lucide.FileText
import com.composables.icons.lucide.History
import com.composables.icons.lucide.Image as ImageIcon
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.SessionDocument
import dev.hermeskotlin.core.files4.ChatFiles4History
import dev.hermeskotlin.core.files4.ChatFiles4Older
import dev.hermeskotlin.core.files4.chatFiles4Key
import dev.hermeskotlin.core.media.GatewayFile
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.sessions.SessionsApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.mp.KoinPlatform
import org.jetbrains.compose.resources.stringResource

/**
 * Thumbnails decoded while the chat's Files page is open, the [capacity] most recently used kept (upstream PR #690's
 * ChatThumbnailCache): scrolling back reuses them; closing the page drops them all.
 */
internal class ChatFiles4Thumbnails(private val capacity: Int = 64) {
    private val bitmaps = LinkedHashMap<String, ImageBitmap>()

    operator fun get(key: String): ImageBitmap? = bitmaps.remove(key)?.also { bitmaps[key] = it }

    operator fun set(key: String, bitmap: ImageBitmap) {
        bitmaps.remove(key)
        bitmaps[key] = bitmap
        while (bitmaps.size > capacity) bitmaps.remove(bitmaps.keys.first())
    }

    val size: Int get() = bitmaps.size
}

/**
 * The chat's files as a grid: pictures as thumbnails (fetched only once their tile is on screen, at most a phone's
 * screenful at a time, and kept in [thumbnails]), other files as a tile with their icon and name. [footer] goes
 * after the tiles, across the grid.
 */
@Composable
internal fun ChatFiles4Grid(
    documents: List<SessionDocument>,
    thumbnails: ChatFiles4Thumbnails,
    loadThumbnail: suspend (GatewayFile) -> ImageBitmap?,
    onOpen: (GatewayFile) -> Unit,
    modifier: Modifier = Modifier,
    footer: @Composable () -> Unit = {},
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(96.dp),
        modifier = modifier,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(documents, key = { "g:" + chatFiles4Key(it) }) { document ->
            ChatFiles4Tile(document, thumbnails, loadThumbnail, onOpen)
        }
        item(key = "footer", span = { GridItemSpan(maxLineSpan) }) { footer() }
    }
}

@Composable
private fun ChatFiles4Tile(
    document: SessionDocument,
    thumbnails: ChatFiles4Thumbnails,
    loadThumbnail: suspend (GatewayFile) -> ImageBitmap?,
    onOpen: (GatewayFile) -> Unit,
) {
    val file = document.file
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    val key = chatFiles4Key(document)
    val bitmap by produceState(thumbnails[key], key, document.isImage) {
        if (value != null || !document.isImage || file == null) return@produceState
        value = try {
            loadThumbnail(file)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }?.also { thumbnails[key] = it }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .handCursor()
            .clickable(enabled = file != null, role = Role.Button) { file?.let(onOpen) },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).glass(shape), contentAlignment = Alignment.Center) {
            val picture = bitmap
            if (picture != null) {
                Image(picture, contentDescription = document.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clip(shape))
            } else {
                val icon = when {
                    document.isImage -> Lucide.ImageIcon
                    document.name.substringAfterLast('.', "").lowercase() in CHAT_FILES4_TEXT -> Lucide.FileText
                    else -> Lucide.File
                }
                TintedIcon(icon, Theme[colors][if (document.isImage) tintLilac else if (icon == Lucide.FileText) tintPeriwinkle else tintSilver])
            }
        }
        // Lay out the extension separately so it stays visible even where middle ellipsis falls back to end ellipsis.
        val dot = document.name.lastIndexOf('.').takeIf { it > 0 && document.name.length - it in 2..9 }
        val stem = dot?.let(document.name::take) ?: document.name
        val extension = dot?.let(document.name::substring)
        val style = Theme[typography][bodySmall]
        val ink = Theme[colors][textColor]
        Row(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = document.name }, horizontalArrangement = Arrangement.Center) {
            Text(stem, style = style, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (extension != null) Text(extension, style = style, color = ink, maxLines = 1)
        }
    }
}

private val CHAT_FILES4_TEXT = setOf("md", "txt", "pdf", "doc", "docx", "html", "csv", "xlsx", "pptx")

/**
 * Under the chat's files: Look further back while the gateway may hold older ones, what went wrong when a read failed
 * (with Retry), or that the start of the chat was reached. Nothing shows when the chat isn't stored yet ([older] and
 * [available] say so).
 */
@Composable
internal fun ChatFiles4Footer(available: Boolean, older: ChatFiles4Older?, loading: Boolean, onMore: () -> Unit) {
    if (!available) return
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when {
            older?.failed == true && !loading -> {
                Text(stringResource(Res.string.files4_older_failed), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], textAlign = TextAlign.Center)
                Button(stringResource(Res.string.chat_retry), onClick = onMore, variant = ButtonVariant.Secondary, leadingIcon = Lucide.RefreshCw)
            }
            older != null && !older.hasOlder -> Text(
                stringResource(Res.string.files4_older_all),
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
                textAlign = TextAlign.Center,
            )
            else -> Button(
                stringResource(Res.string.files4_older_more),
                onClick = onMore,
                variant = ButtonVariant.Secondary,
                leadingIcon = Lucide.History,
                loading = loading,
                enabled = !loading,
            )
        }
    }
}

/** The chat's older files as the Files page reads them, a tap at a time ([more]); [found] is null until the first tap. */
@Stable
internal class ChatFiles4OlderState(private val history: ChatFiles4History, private val scope: CoroutineScope) {
    var found by mutableStateOf<ChatFiles4Older?>(null)
        private set
    var loading by mutableStateOf(false)
        private set

    /** Reads further back, past the files already on screen ([live]); one read at a time. */
    fun more(live: List<SessionDocument>) {
        if (loading) return
        loading = true
        scope.launch {
            try {
                found = history.loadMore(live.mapTo(HashSet()) { chatFiles4Key(it) })
            } finally {
                loading = false
            }
        }
    }
}

/**
 * The older-files reader for the stored chat [sessionId], through the profile's messages route; null when the chat
 * isn't stored yet or the app has no gateway client (previews, tests).
 */
@Composable
internal fun rememberChatFiles4Older(gateway: GatewayUrl, profile: String?, sessionId: String?, cwd: String?): ChatFiles4OlderState? {
    val scope = rememberCoroutineScope()
    val sessions = remember { KoinPlatform.getKoinOrNull()?.getOrNull<SessionsApi>() }
    return remember(gateway, profile, sessionId, cwd, sessions) {
        if (sessionId == null || sessions == null) return@remember null
        val history = ChatFiles4History(cwd) { offset, limit ->
            (sessions.messages(gateway, sessionId, limit = limit, profile = profile, offset = offset, inlineImages = false) as? ApiResult.Success)?.value?.messages
        }
        ChatFiles4OlderState(history, scope)
    }
}

/** A thumbnail from a bounded download (MediaApi's size cap), decoded off the main thread; null when it isn't a picture that reads. */
internal suspend fun chatFiles4Thumbnail(read: ApiResult<ByteArray>): ImageBitmap? {
    val bytes = (read as? ApiResult.Success)?.value ?: return null
    return withContext(Dispatchers.Default) { runCatching { decodeImageBitmap(bytes, CHAT_FILES4_THUMB_EDGE) }.getOrNull() }
}

private const val CHAT_FILES4_THUMB_EDGE = 320
