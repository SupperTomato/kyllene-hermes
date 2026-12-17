package dev.hermeskotlin.ui.files

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.FileText
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.OutgoingAttachment
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource
import kotlin.random.Random

/** A long paste taken out of the composer as the file [name] ([id] in the tray); [text] went in at [start]. */
internal data class FilesLongPaste(val id: String, val name: String, val text: String, val start: Int)

/**
 * Takes the pasted [span] out of [composer] and attaches it as `paste.txt` (`paste-2.txt` past one already in the tray,
 * whose names [trayNames] gives): the typed text around it stays. [add] puts the file in the tray and says whether it
 * went; when it can't (the tray is full), the paste stays inline and null comes back.
 */
internal fun filesTakeLongPaste(
    composer: TextFieldState,
    span: FilesPastedSpan,
    own: FilesOwnEdits,
    trayNames: () -> List<String>,
    add: (OutgoingAttachment) -> Boolean,
): FilesLongPaste? {
    val text = composer.text.toString()
    if (!text.regionMatches(span.start, span.text, 0, span.text.length)) return null
    val name = filesPasteName(trayNames())
    val file = OutgoingAttachment("att-${Random.nextLong().toULong().toString(16)}", name, "text/plain", span.text.encodeToByteArray())
    if (!add(file)) return null
    own.skip = true
    composer.edit { replace(span.start, span.start + span.text.length, "") }
    return FilesLongPaste(file.id, name, span.text, span.start)
}

/** Puts [paste] back into [composer] where it went in (or at the end, if the text is shorter now). */
internal fun filesPutBackPaste(composer: TextFieldState, paste: FilesLongPaste, own: FilesOwnEdits) {
    own.skip = true
    val at = paste.start.coerceIn(0, composer.text.length)
    composer.edit { replace(at, at, paste.text) }
}

/** The line above the field after a long paste went as a file: its name and length, and Put back inline. */
@Composable
internal fun FilesLongPasteLine(paste: FilesLongPaste, onPutBack: () -> Unit, onDismiss: () -> Unit) {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 8.dp)
            .background(Theme[colors][surface], shape).border(1.dp, Theme[colors][stroke], shape)
            .padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        UnstyledIcon(Lucide.FileText, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(16.dp))
        Text(
            stringResource(Res.string.files3_paste_attached, paste.name, paste.text.length.toString()),
            style = Theme[typography][caption],
            color = Theme[colors][textColor],
            modifier = Modifier.weight(1f),
            maxLines = 2,
        )
        Button(stringResource(Res.string.files3_paste_inline), onClick = onPutBack, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
        IconButton(Lucide.X, contentDescription = stringResource(Res.string.chat_dismiss), onClick = onDismiss, iconSize = 14.dp)
    }
}
