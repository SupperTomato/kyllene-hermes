package dev.hermeskotlin.ui.files

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog as WindowDialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.WandSparkles
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.OutgoingAttachment
import dev.hermeskotlin.core.chat.ReplyMedia
import dev.hermeskotlin.core.chat.asMedia
import dev.hermeskotlin.core.chat.extractReplyMedia
import dev.hermeskotlin.core.models.ModelOption
import dev.hermeskotlin.core.models.displayModelName
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.chat.ChatViewModel
import dev.hermeskotlin.ui.chat.LocalMediaLoader
import dev.hermeskotlin.ui.chat.LocalNotice
import dev.hermeskotlin.ui.chat.decodeImageBitmap
import dev.hermeskotlin.ui.fullScreenDialogProperties
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.RowMenuItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.random.Random

/** The edits the sheet suggests, as Hermes UI Plus offers them. */
private val FILES_EDIT_SUGGESTIONS: List<StringResource> = listOf(
    Res.string.files3_edit_s_background,
    Res.string.files3_edit_s_comic,
    Res.string.files3_edit_s_brighter,
    Res.string.files3_edit_s_text,
    Res.string.files3_edit_s_watercolour,
    Res.string.files3_edit_s_extend,
)

/**
 * Pictures sent to be edited, waiting for the reply that brings the edited one back, and the replies matched to them,
 * so a reply's menu can put the result against the original. Kept in memory for the app's run only.
 */
object FilesImageEdits {
    private class Pending(val original: ByteArray, val sentAt: Double)

    private var pending: Pending? = null
    private val matched = LinkedHashMap<String, ByteArray>()

    /** An edit of [original] was sent at [sentAtSeconds] (epoch seconds). */
    fun started(original: ByteArray, sentAtSeconds: Double) {
        pending = Pending(original, sentAtSeconds)
    }

    /**
     * The original of the edit [replyKey] answered, when it brought a picture ([hasPicture]) and finished at
     * [finishedAt] after the edit was sent: the first such reply is matched to the edit waiting, once.
     */
    fun originalFor(replyKey: String, hasPicture: Boolean, finishedAt: Double?): ByteArray? {
        matched[replyKey]?.let { return it }
        val waiting = pending ?: return null
        if (!hasPicture || finishedAt == null || finishedAt + 5 < waiting.sentAt) return null
        pending = null
        matched[replyKey] = waiting.original
        while (matched.size > 20) matched.remove(matched.keys.first())
        return waiting.original
    }

    internal fun clear() {
        pending = null
        matched.clear()
    }
}

/** The pictures a reply brought, generated ones first. */
internal fun filesReplyPictures(message: ChatMessage.Assistant): List<ReplyMedia> {
    val generated = message.tools.mapNotNull { it.generatedImage }
    return (generated.map { it.asMedia() } + extractReplyMedia(message.text, generated).second).filter { it.isImage }.distinctBy { it.source }
}

/** The request sent with the picture: what [ask] says, in words that ask for a picture back. */
@Composable
private fun filesEditPrompt(ask: String): String = stringResource(Res.string.files3_edit_prompt, ask.trim())

/**
 * The picture viewer's Edit button, in a chat: asks the model to edit the picture with a few suggested changes or
 * words of one's own, naming the model it goes to. A paid turn, started only by Send.
 */
@Composable
internal fun FilesImageEditButton(bytes: ByteArray?, name: String, onSent: () -> Unit) {
    val chat = LocalFilesChat.current ?: return
    var open by remember { mutableStateOf(false) }
    IconButton(
        Lucide.WandSparkles,
        contentDescription = stringResource(Res.string.files3_edit_button),
        onClick = { open = true },
        enabled = bytes != null,
        tint = Color.White,
    )
    if (open && bytes != null) FilesImageEditSheet(chat.chat, bytes, name, onDismiss = { open = false }, onSent = {
        open = false
        onSent()
    })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilesImageEditSheet(chat: ChatViewModel, bytes: ByteArray, name: String, onDismiss: () -> Unit, onSent: () -> Unit) {
    val state by chat.state.collectAsStateWithLifecycle()
    val picker by chat.picker.collectAsStateWithLifecycle()
    val ask = rememberTextFieldState()
    var choosing by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val notice = LocalNotice.current
    val inDraft = stringResource(Res.string.files3_edit_in_draft)
    val suggestions = FILES_EDIT_SUGGESTIONS.map { stringResource(it) }
    val prompt = filesEditPrompt(ask.text.toString())
    val model = state.model?.let(::displayModelName) ?: stringResource(Res.string.files3_edit_model_default)
    Dialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.files3_edit_title),
        message = stringResource(Res.string.files3_edit_detail, model),
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(
                stringResource(Res.string.files3_edit_send),
                onClick = {
                    if (sending) return@Button
                    sending = true
                    scope.launch {
                        val picture = withContext(Dispatchers.Default) { filesEditUpload(bytes, name) }
                        if (picture != null) {
                            if (filesStartTurn(chat, prompt, listOf(picture)) == FilesTurn.InDraft) notice(inDraft)
                            FilesImageEdits.started(bytes, filesNowSeconds())
                            onSent()
                        }
                        sending = false
                    }
                },
                enabled = ask.text.isNotBlank() && !sending,
                loading = sending,
                size = ButtonSize.Small,
            )
        },
    ) {
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                suggestions.forEach { s ->
                    Chip(s, selected = ask.text.toString() == s, onClick = { ask.setTextAndPlaceCursorAtEnd(s) })
                }
            }
            TextField(state = ask, placeholder = stringResource(Res.string.files3_edit_placeholder), singleLine = false, maxLines = 4)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(Res.string.files3_edit_model, model),
                    style = Theme[typography][caption],
                    color = Theme[colors][textSecondary],
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Button(
                    stringResource(Res.string.common_change),
                    onClick = {
                        choosing = !choosing
                        if (choosing && picker.catalog == null) chat.loadModels()
                    },
                    variant = ButtonVariant.Ghost,
                    size = ButtonSize.Small,
                )
            }
            if (choosing) {
                val catalog = picker.catalog
                if (catalog == null) {
                    Spinner(Modifier.padding(8.dp))
                } else {
                    Text(stringResource(Res.string.files3_edit_model_note), style = Theme[typography][caption], color = Theme[colors][textTertiary])
                    val options: List<ModelOption> = catalog.providers.flatMap { it.models }.distinctBy { it.provider + "/" + it.id }
                    options.forEach { option ->
                        val current = option.id == state.model && (state.provider == null || option.provider == state.provider)
                        Chip(
                            displayModelName(option.id) + " · " + option.provider,
                            selected = current,
                            onClick = {
                                chat.selectModel(option)
                                choosing = false
                            },
                        )
                    }
                }
            }
        }
    }
}

/** [bytes] as the picture to send: upright, at most 2048 px, JPEG, with a thumbnail; null when it can't be read. */
private fun filesEditUpload(bytes: ByteArray, name: String): OutgoingAttachment? {
    val image = decodeImageBitmap(bytes, 2048) ?: return null
    val upload = filesEncodeJpeg(image, 90)
    val thumb = decodeImageBitmap(upload, 320)?.let { filesEncodeJpeg(it, 80) }
    return OutgoingAttachment("att-${Random.nextLong().toULong().toString(16)}", name.substringBeforeLast('.').ifBlank { "picture" } + ".jpg", "image/jpeg", upload, thumb)
}

internal fun filesNowSeconds(): Double = kotlin.time.Clock.System.now().toEpochMilliseconds() / 1000.0

/** A reply's "Compare with original", once it brought back the edit of a picture sent from here. */
@Composable
internal fun filesCompareItems(message: ChatMessage.Assistant): List<RowMenuItem> {
    if (message.streaming) return emptyList()
    val pictures = remember(message.text, message.tools) { filesReplyPictures(message) }
    val original = remember(message.key, pictures.isNotEmpty(), message.timestamp) {
        FilesImageEdits.originalFor(message.key, pictures.isNotEmpty(), message.timestamp)
    } ?: return emptyList()
    var comparing by remember { mutableStateOf(false) }
    if (comparing) FilesBeforeAfter(original, pictures.first(), onDismiss = { comparing = false })
    return listOf(RowMenuItem(stringResource(Res.string.files3_edit_compare), Lucide.WandSparkles) { comparing = true })
}

/** The original and the edited picture over each other, split where a drag puts the divider. */
@Composable
internal fun FilesBeforeAfter(original: ByteArray, edited: ReplyMedia, onDismiss: () -> Unit) {
    val load = LocalMediaLoader.current
    val before by produceState<ImageBitmap?>(null, original) { value = withContext(Dispatchers.Default) { decodeImageBitmap(original, 2048) } }
    val after by produceState<ImageBitmap?>(null, edited.source) {
        val bytes = runCatching { load(edited.source) }.getOrNull()
        value = bytes?.let { withContext(Dispatchers.Default) { decodeImageBitmap(it, 2048) } }
    }
    var split by remember { mutableFloatStateOf(0.5f) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    WindowDialog(onDismissRequest = onDismiss, properties = fullScreenDialogProperties()) {
        PlatformBackHandler(enabled = true, onBack = onDismiss)
        Column(Modifier.fillMaxSize().background(Color.Black).windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(Modifier.fillMaxWidth().background(Color(0xFF181818)).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(Lucide.X, contentDescription = stringResource(Res.string.chat_close), onClick = onDismiss, tint = Color.White)
                Text(stringResource(Res.string.files3_edit_compare), style = Theme[typography][label], color = Color.White, modifier = Modifier.weight(1f))
            }
            Box(
                Modifier.weight(1f).fillMaxWidth().onSizeChanged { size = it }
                    .pointerInput(size) {
                        detectTapGestures { at -> if (size.width > 0) split = (at.x / size.width).coerceIn(0f, 1f) }
                    }
                    .pointerInput(size) {
                        detectHorizontalDragGestures { change, _ -> if (size.width > 0) split = (change.position.x / size.width).coerceIn(0f, 1f) }
                    },
            ) {
                val a = before
                val b = after
                if (a == null || b == null) {
                    Spinner(Modifier.align(Alignment.Center))
                } else {
                    Image(a, contentDescription = stringResource(Res.string.files3_edit_before), contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                    Image(
                        b,
                        contentDescription = stringResource(Res.string.files3_edit_after),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().drawWithContent {
                            clipRect(left = this.size.width * split) { this@drawWithContent.drawContent() }
                        },
                    )
                    val x = with(LocalDensity.current) { (size.width * split).toDp() }
                    Box(Modifier.fillMaxHeight().width(2.dp).offset(x = x - 1.dp).background(Color.White))
                    Text(stringResource(Res.string.files3_edit_before), style = Theme[typography][caption], color = Color.White, modifier = Modifier.align(Alignment.TopStart).padding(12.dp).background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 6.dp, vertical = 2.dp))
                    Text(stringResource(Res.string.files3_edit_after), style = Theme[typography][caption], color = Color.White, modifier = Modifier.align(Alignment.TopEnd).padding(12.dp).background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 6.dp, vertical = 2.dp))
                }
            }
        }
    }
}
