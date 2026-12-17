package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.phone.access.PhoneDataGuard
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * The phone-data guard on a chat: once its agent read phone data ([PhoneDataGuard.tainted]), a link, a link card or a
 * screen's button in it opens only after the user saw the whole address and chose Open, so text injected into what was
 * read can't carry the data away in a URL. Off in Settings → Phone tools; chats that read nothing are untouched.
 */
@Composable
internal fun PhoneDataLinkGuard(messages: List<ChatMessage>, content: @Composable () -> Unit) {
    val on = LocalAppSettings.current.phoneDataGuard
    val tainted = remember(messages, on) { on && PhoneDataGuard.tainted(messages) }
    if (!tainted) {
        content()
        return
    }
    val parent = LocalUriHandler.current
    var pending by remember { mutableStateOf<String?>(null) }
    val guarded = remember(parent) {
        object : UriHandler {
            override fun openUri(uri: String) {
                if (PhoneDataGuard.needsConfirm(uri)) pending = uri else parent.openUri(uri)
            }
        }
    }
    // Screens in the chat open links through the platform, not the handler above (PhoneDataLinks).
    DisposableEffect(guarded) {
        val intercept: (String) -> Boolean = { uri -> pending = uri; true }
        PhoneDataLinks.intercept = intercept
        onDispose { if (PhoneDataLinks.intercept === intercept) PhoneDataLinks.intercept = null }
    }
    CompositionLocalProvider(LocalUriHandler provides guarded) { content() }
    PhoneDataLinkDialog(pending, onOpen = { uri ->
        pending = null
        parent.openUri(uri)
    }, onDismiss = { pending = null })
}

/** The whole address, before anything leaves the phone: Open, Copy, or Cancel. */
@Composable
internal fun PhoneDataLinkDialog(uri: String?, onOpen: (String) -> Unit, onDismiss: () -> Unit) {
    var shown by remember { mutableStateOf(uri) }
    if (uri != null) shown = uri
    val address = shown ?: return
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    Dialog(
        visible = uri != null,
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.p3access_link_title),
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(stringResource(Res.string.p3access_link_copy), onClick = {
                scope.launch { clipboard.setClipEntry(plainTextClipEntry(address)) }
                onDismiss()
            }, variant = ButtonVariant.Secondary, size = ButtonSize.Small)
            Button(stringResource(Res.string.p3access_link_open), onClick = { onOpen(address) }, size = ButtonSize.Small)
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Res.string.p3access_link_message), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            // Every character of it, so a look-alike host or data tucked in a long query shows.
            Text(address, style = Theme[typography][code], color = Theme[colors][text])
        }
    }
}

/**
 * Where links opened outside Compose's URI handler (an in-chat screen's button) are sent while the chat on screen is
 * guarded: [intercept] takes the address and returns true when it showed the confirm instead of opening it.
 */
object PhoneDataLinks {
    var intercept: ((String) -> Boolean)? = null

    /** Whether [uri] was held back for the confirm. */
    fun held(uri: String): Boolean = PhoneDataGuard.needsConfirm(uri) && intercept?.invoke(uri) == true
}
