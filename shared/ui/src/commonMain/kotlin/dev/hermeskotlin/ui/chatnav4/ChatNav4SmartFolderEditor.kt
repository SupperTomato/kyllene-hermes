package dev.hermeskotlin.ui.chatnav4

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.settings.ChatNav4SmartFolder
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/** The folders with [edited] put in [at] (null adds it at the end), or [at] taken out when [edited] is null. */
fun smartFoldersEdited(folders: List<ChatNav4SmartFolder>, at: Int?, edited: ChatNav4SmartFolder?): List<ChatNav4SmartFolder> {
    val cleaned = edited?.let { f -> smartFolderCleaned(f) }
    return when {
        at == null -> if (cleaned == null) folders else folders + cleaned
        at !in folders.indices -> folders
        cleaned == null -> folders.filterIndexed { i, _ -> i != at }
        else -> folders.mapIndexed { i, f -> if (i == at) cleaned else f }
    }
}

/** [folder] with its name and prefix on one trimmed line; null when either is blank. Without a name, the prefix names it. */
fun smartFolderCleaned(folder: ChatNav4SmartFolder): ChatNav4SmartFolder? {
    fun line(s: String) = s.lineSequence().joinToString(" ").trim().take(60)
    val prefix = line(folder.prefix).ifEmpty { return null }
    return folder.copy(name = line(folder.name).ifEmpty { prefix }, prefix = prefix)
}

/** Adds or edits one smart folder: its name, the start of the titles it gathers, and whether they stay in the list. */
@Composable
internal fun SmartFolderDialog(
    visible: Boolean,
    folder: ChatNav4SmartFolder?,
    onDismiss: () -> Unit,
    onSave: (ChatNav4SmartFolder) -> Unit,
    onDelete: (() -> Unit)?,
) {
    val name = rememberTextFieldState()
    val prefix = rememberTextFieldState()
    var alsoInList by remember { mutableStateOf(false) }
    LaunchedEffect(visible, folder) {
        if (visible) {
            name.setTextAndPlaceCursorAtEnd(folder?.name.orEmpty())
            prefix.setTextAndPlaceCursorAtEnd(folder?.prefix.orEmpty())
            alsoInList = folder?.alsoInList ?: false
        }
    }
    Dialog(
        visible = visible,
        onDismissRequest = onDismiss,
        title = stringResource(if (folder == null) Res.string.port4_chatnav4_folders_add else Res.string.port4_chatnav4_folders_edit),
        message = stringResource(Res.string.port4_chatnav4_folders_dialog_detail),
        actions = {
            if (onDelete != null) Button(stringResource(Res.string.port4_chatnav4_folders_delete), onClick = onDelete, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(stringResource(Res.string.common_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(
                stringResource(Res.string.port4_chatnav4_folders_save),
                enabled = prefix.text.isNotBlank(),
                size = ButtonSize.Small,
                onClick = { onSave(ChatNav4SmartFolder(name.text.toString(), prefix.text.toString(), alsoInList)) },
            )
        },
    ) {
        TextField(state = prefix, label = stringResource(Res.string.port4_chatnav4_folders_prefix), placeholder = stringResource(Res.string.port4_chatnav4_folders_prefix_hint))
        TextField(state = name, label = stringResource(Res.string.port4_chatnav4_folders_name), placeholder = stringResource(Res.string.port4_chatnav4_folders_name_hint))
        Row(
            Modifier.fillMaxWidth().heightIn(min = MinTouchTarget).handCursor().clickable(role = Role.Switch) { alsoInList = !alsoInList },
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(Res.string.port4_chatnav4_folders_also), style = Theme[typography][body], color = Theme[colors][text], modifier = Modifier.weight(1f))
            Switch(alsoInList)
        }
    }
}
