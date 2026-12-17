package dev.hermeskotlin.ui.replycards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Mail
import com.composables.icons.lucide.Send
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.replycards.EmailDraft
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.ReplyFence
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/** Hands a draft to the device's mail apps, filled in; the app itself never sends mail. */
internal interface EmailHandoff {
    /** Gmail is installed and takes `mailto:` (Android). */
    val hasGmail: Boolean

    fun openInGmail(draft: EmailDraft)

    fun openInMailApp(draft: EmailDraft)
}

@Composable
internal expect fun rememberEmailHandoff(): EmailHandoff

/**
 * An email the reply drafted, as a card: "Email" with Copy and the code switch in the frame, the recipients, subject
 * and full body, and Send, which opens Gmail (when installed) or the mail app with everything filled in. The user
 * still presses Send there.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EmailCard(draft: EmailDraft, fence: ReplyFence) {
    val handoff = rememberEmailHandoff()
    FenceCardFrame(stringResource(Res.string.rcards_email), Lucide.Mail, draft.asText(), fence.language, fence.style) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Field(stringResource(Res.string.rcards_email_to), draft.to.joinToString(", "))
            if (draft.cc.isNotEmpty()) Field(stringResource(Res.string.rcards_email_cc), draft.cc.joinToString(", "))
            if (draft.bcc.isNotEmpty()) Field(stringResource(Res.string.rcards_email_bcc), draft.bcc.joinToString(", "))
            Field(stringResource(Res.string.rcards_email_subject), draft.subject, bold = true)
            if (draft.body.isNotEmpty()) Text(draft.body, style = Theme[typography][bodySmall], color = Theme[colors][text], modifier = Modifier.widthIn(max = 640.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (handoff.hasGmail) Button(stringResource(Res.string.rcards_email_gmail), onClick = { handoff.openInGmail(draft) }, size = ButtonSize.Small, leadingIcon = Lucide.Send)
                Button(
                    stringResource(Res.string.rcards_email_app),
                    onClick = { handoff.openInMailApp(draft) },
                    size = ButtonSize.Small,
                    variant = if (handoff.hasGmail) ButtonVariant.Secondary else ButtonVariant.Primary,
                    leadingIcon = Lucide.Mail,
                )
            }
            Text(stringResource(Res.string.rcards_email_note), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        }
    }
}

@Composable
private fun Field(name: String, value: String, bold: Boolean = false) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(name, style = Theme[typography][caption], color = Theme[colors][textTertiary], modifier = Modifier.widthIn(min = 52.dp))
        Text(value.ifEmpty { "—" }, style = Theme[typography][bodySmall].let { if (bold) it.copy(fontWeight = FontWeight.Medium) else it }, color = Theme[colors][text])
    }
}
