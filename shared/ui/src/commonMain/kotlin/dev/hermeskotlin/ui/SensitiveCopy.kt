package dev.hermeskotlin.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalClipboard
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * Copying a secret: [copy] first asks (other apps can read the clipboard), then puts it there marked sensitive
 * ([sensitiveTextClipEntry]), so Android keeps it out of the clipboard preview and keyboard suggestions.
 */
@Stable
class SensitiveCopy internal constructor() {
    internal var pending by mutableStateOf<String?>(null)

    fun copy(secret: String) {
        pending = secret
    }
}

/** A [SensitiveCopy] for this screen, with its warning drawn here. */
@Composable
fun rememberSensitiveCopy(): SensitiveCopy {
    val copy = remember { SensitiveCopy() }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val secret = copy.pending
    Dialog(
        visible = secret != null,
        onDismissRequest = { copy.pending = null },
        title = stringResource(Res.string.appdesk_secret_copy_title),
        message = stringResource(Res.string.appdesk_secret_copy_message),
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = { copy.pending = null }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(stringResource(Res.string.appdesk_secret_copy_confirm), onClick = {
                copy.pending = null
                if (secret != null) scope.launch { clipboard.setClipEntry(sensitiveTextClipEntry(secret)) }
            }, size = ButtonSize.Small)
        },
    )
    return copy
}

/**
 * Whether a setting named [key] holds a secret (an API key, a token, a password), whose value is copied with
 * [SensitiveCopy]: the name's last part, as config keys and environment variables are written (`OPENAI_API_KEY`,
 * `auth.token`, `smtp_password`).
 */
fun looksLikeSecretName(key: String): Boolean {
    val name = key.substringAfterLast('.').lowercase()
    return SECRET_PARTS.any { part -> name == part || name.endsWith("_$part") || name.endsWith("-$part") } ||
        Regex("(api_?key|secret|passw(or)?d|token|private_?key|credential)").containsMatchIn(name)
}

private val SECRET_PARTS = listOf("key", "token", "secret", "password", "passwd", "pass", "pat", "pin")
