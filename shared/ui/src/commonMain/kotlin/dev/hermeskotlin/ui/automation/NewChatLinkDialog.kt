package dev.hermeskotlin.ui.automation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatLink
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * Asks before a `hermes://new-chat?…&send=1` link's text goes to Hermes, showing all of it: any app, web page, QR code
 * or NFC tag can open a link, and Hermes acts on what it reads. Send opens the new chat and sends it; Edit opens it
 * with the text in the composer; Cancel opens nothing. Shown while [link] is set.
 */
@Composable
internal fun NewChatLinkDialog(link: ChatLink?, onSend: () -> Unit, onEdit: () -> Unit, onDismiss: () -> Unit) {
    // Kept while the dialog fades out, so its words don't vanish first.
    var shown by remember { mutableStateOf(link) }
    if (link != null) shown = link
    val asked = shown ?: return
    val profile = asked.profile
    Dialog(
        visible = link != null,
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.port2_automation_link_send_title),
        message = if (profile != null) {
            stringResource(Res.string.port2_automation_link_send_detail_profile, profile)
        } else {
            stringResource(Res.string.port2_automation_link_send_detail)
        },
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(stringResource(Res.string.port2_automation_link_edit), onClick = onEdit, variant = ButtonVariant.Secondary, size = ButtonSize.Small)
            Button(stringResource(Res.string.port2_automation_link_send), onClick = onSend, size = ButtonSize.Small)
        },
    ) {
        Text(
            asked.draft?.text.orEmpty(),
            style = Theme[typography][body],
            color = Theme[colors][text],
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 260.dp)
                .background(Theme[colors][dev.hermeskotlin.designsystem.well], RoundedCornerShape(16.dp))
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
        )
    }
}
