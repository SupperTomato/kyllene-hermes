package dev.hermeskotlin.ui.composer4

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Maximize2
import com.composables.icons.lucide.SendHorizontal
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.chat.ComposerTextInput
import dev.hermeskotlin.ui.chat.READING_WIDTH
import dev.hermeskotlin.ui.fullScreenDialogProperties
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/*
 * A full-screen editor for a long draft (composer4, R4-1-8). Once the composer's field wraps past a few lines it offers
 * Expand: the same draft (the composer's own TextFieldState, so nothing is copied or lost) fills the screen to write and
 * read through, Return always starting a new line, with Done and Send at the top. After karga's long-draft editor
 * (vcdsgn/karga @70ad5da, MIT), written for Luna's composer.
 */

/** The composer's long-draft state: how many lines its field wraps to, and whether the full-screen editor is open. */
@Stable
class Composer4Draft {
    // The field hands over a reader of its layout once; reading it in composition follows each new layout.
    private var layout by mutableStateOf<(() -> TextLayoutResult?)?>(null)

    /** For the composer field's `onTextLayout`. */
    val onTextLayout: Density.(getResult: () -> TextLayoutResult?) -> Unit = { layout = it }

    /** The lines the draft wraps to in the composer, all of them, scrolled out of sight or not. */
    val lines: Int get() = layout?.invoke()?.lineCount ?: 0

    /** The full-screen editor is open. */
    var open by mutableStateOf(false)

    /** Past [COMPOSER4_EXPAND_AFTER_LINES] lines the composer offers Expand. */
    val long: Boolean get() = composer4OffersExpand(lines)
}

/** The composer offers Expand once the draft wraps to more lines than this. */
const val COMPOSER4_EXPAND_AFTER_LINES = 3

fun composer4OffersExpand(lines: Int): Boolean = lines > COMPOSER4_EXPAND_AFTER_LINES

/** The words in [text], as the editor counts them for its subtitle. */
fun composer4WordCount(text: CharSequence): Int {
    var words = 0
    var inWord = false
    for (c in text) {
        val letter = !c.isWhitespace()
        if (letter && !inWord) words++
        inWord = letter
    }
    return words
}

@Composable
fun rememberComposer4Draft(): Composer4Draft = remember { Composer4Draft() }

/** The composer's Expand, beside the model once the draft is long. */
@Composable
fun Composer4ExpandButton(draft: Composer4Draft) {
    if (!draft.long) return
    IconButton(
        Lucide.Maximize2,
        stringResource(Res.string.composer4_expand),
        onClick = { draft.open = true },
        iconSize = 18.dp,
    )
}

/**
 * The full-screen editor over the chat while [Composer4Draft.open]: the composer's own [state], Done to go back to the
 * composer with the draft as it now is, and Send, which sends it as the composer's Send would ([canSend], [onSend]) and
 * closes the editor.
 */
@Composable
fun Composer4DraftEditor(draft: Composer4Draft, state: TextFieldState, canSend: Boolean, onSend: () -> Unit) {
    if (!draft.open) return
    Dialog(onDismissRequest = { draft.open = false }, properties = fullScreenDialogProperties()) {
        Composer4DraftEditorPage(
            state = state,
            canSend = canSend,
            onDone = { draft.open = false },
            onSend = {
                onSend()
                draft.open = false
            },
        )
    }
}

/** The editor's page, apart from its dialog so snapshots can draw it. */
@Composable
internal fun Composer4DraftEditorPage(state: TextFieldState, canSend: Boolean, onDone: () -> Unit, onSend: () -> Unit, autoFocus: Boolean = true) {
    val focus = remember { FocusRequester() }
    if (autoFocus) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val words = composer4WordCount(state.text)
    val cardShape = androidx.compose.foundation.shape.RoundedCornerShape(Theme[radii][radiusLarge])
    Box(
        Modifier
            .fillMaxSize()
            .background(Theme[colors][background])
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter,
    ) {
        // One side margin for the bar, the writing surface and its footer, so Back's left edge and Send's right edge
        // sit on the surface's edges.
        Column(Modifier.fillMaxSize().widthIn(max = READING_WIDTH).padding(horizontal = COMPOSER4_EDITOR_MARGIN)) {
            // Room under the bar for Send's glow, so it fades out before the writing surface.
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp)) {
                val titled = maxWidth >= COMPOSER4_EDITOR_TITLE_MIN_WIDTH
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        stringResource(Res.string.composer4_done),
                        onClick = onDone,
                        variant = ButtonVariant.Secondary,
                        leadingIcon = Lucide.ArrowLeft,
                        modifier = Modifier.heightIn(min = MinTouchTarget),
                    )
                    // The title between the two; a narrow window (the cover screen) leaves it out for the buttons.
                    Text(
                        if (titled) stringResource(Res.string.composer4_editor_title) else "",
                        style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold),
                        color = Theme[colors][text],
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        stringResource(Res.string.composer4_send),
                        onClick = onSend,
                        enabled = canSend,
                        trailingIcon = Lucide.SendHorizontal,
                        modifier = Modifier.heightIn(min = MinTouchTarget),
                    )
                }
            }
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(Theme[colors][surface2], cardShape)
                    .border(1.dp, Theme[colors][stroke], cardShape)
                    .padding(horizontal = 14.dp, vertical = 14.dp),
            ) {
                ComposerTextInput(
                    state = state,
                    modifier = Modifier
                        .fillMaxSize()
                        .focusRequester(focus)
                        // Return is a new line here, on the desktop too; Ctrl+Enter (or ⌘+Enter) sends.
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown && event.key == Key.Enter && (event.isCtrlPressed || event.isMetaPressed)) {
                                if (canSend) onSend()
                                true
                            } else false
                        },
                    maxHeightInLines = Int.MAX_VALUE,
                    onSend = { if (canSend) onSend() },
                    placeholder = {
                        Text(
                            stringResource(Res.string.composer4_editor_placeholder),
                            style = Theme[typography][body],
                            color = Theme[colors][textTertiary],
                        )
                    },
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    pluralStringResource(Res.plurals.composer4_words, words, words),
                    style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium),
                    color = Theme[colors][textSecondary],
                    maxLines = 1,
                )
                Text(
                    stringResource(Res.string.composer4_editor_kept),
                    style = Theme[typography][bodySmall],
                    color = Theme[colors][textSecondary],
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = androidx.compose.ui.text.style.TextAlign.End,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** The editor's one side margin: its bar, writing surface and footer all sit inside it. */
private val COMPOSER4_EDITOR_MARGIN = 10.dp

/** Below this width the editor's bar shows only its two buttons. */
private val COMPOSER4_EDITOR_TITLE_MIN_WIDTH = 360.dp
