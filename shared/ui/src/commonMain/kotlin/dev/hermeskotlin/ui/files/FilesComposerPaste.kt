package dev.hermeskotlin.ui.files

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Link
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.ui.LocalAppSettings
import androidx.compose.runtime.collectAsState
import dev.hermeskotlin.ui.chat.ChatActions
import dev.hermeskotlin.ui.chat.ChatViewModel
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/** A link pasted on its own, offered as an `@url:` reference; [start] is where it went in the composer. */
internal data class FilesUrlOffer(val url: String, val start: Int)

/** Edits this code makes to the composer, which the watcher mustn't take for pastes. */
internal class FilesOwnEdits {
    var skip = false
}

/** Turns the link at [offer] in [composer] into `@url:<link>`; false when it's no longer there. */
internal fun filesAttachUrl(composer: TextFieldState, offer: FilesUrlOffer): Boolean {
    val text = composer.text.toString()
    val at = when {
        text.regionMatches(offer.start, offer.url, 0, offer.url.length) -> offer.start
        else -> text.indexOf(offer.url).takeIf { it >= 0 }
    } ?: return false
    // Already a reference.
    if (at >= 5 && text.regionMatches(at - 5, "@url:", 0, 5)) return false
    composer.edit { replace(at, at + offer.url.length, filesUrlReference(offer.url)) }
    return true
}

/**
 * Watches what goes into the composer in one go (a paste, a shared link, a keyboard's suggestion): a bare web link
 * gets a line above the field offering to send it as a page Hermes reads (`@url:`), with the page's title while link
 * previews are on (filesUrlOfferTitle), or to keep it as typed. Settings › Chat turns the offer off.
 */
@Composable
internal fun FilesComposerPaste(actions: ChatActions) {
    val appSettings = LocalAppSettings.current
    val settings = appSettings.filesAttachments
    val composer = actions.composer
    val own = remember(composer) { FilesOwnEdits() }
    var offer by remember(composer) { mutableStateOf<FilesUrlOffer?>(null) }
    var longPaste by remember(composer) { mutableStateOf<FilesLongPaste?>(null) }
    val chat = actions as? ChatViewModel
    val tray = chat?.attachments?.collectAsState()?.value
    // Its line goes once the file has left the tray (sent, or removed there).
    LaunchedEffect(tray) { if (tray != null && tray.none { it.id == longPaste?.id }) longPaste = null }
    longPaste?.let { paste ->
        FilesLongPasteLine(
            paste,
            onPutBack = {
                chat?.removeAttachment(paste.id)
                filesPutBackPaste(composer, paste, own)
                longPaste = null
            },
            onDismiss = { longPaste = null },
        )
    }
    LaunchedEffect(composer, settings) {
        var before = composer.text.toString()
        snapshotFlow { composer.text.toString() }.collect { after ->
            val span = filesPastedSpan(before, after)
            before = after
            if (own.skip) {
                own.skip = false
                return@collect
            }
            // The offer goes once its link has left the composer (sent, cleared, edited away).
            offer?.let { if (it.url !in after) offer = null }
            if (span == null || span.text.length < 8) return@collect
            // A long paste goes as paste.txt, the typed text around it staying (Settings › Chat sets the length).
            val limit = settings.longPasteChars
            val chat = actions as? ChatViewModel
            if (limit > 0 && span.text.length >= limit && chat != null) {
                filesTakeLongPaste(
                    composer, span, own,
                    trayNames = { chat.attachments.value.map { it.name } },
                    add = { file ->
                        chat.addAttachments(listOf(file))
                        chat.attachments.value.any { it.id == file.id }
                    },
                )?.let { longPaste = it }
                return@collect
            }
            if (settings.urlPasteOffer) {
                filesBareUrl(span.text)?.let { url ->
                    offer = FilesUrlOffer(url, span.start + (span.text.length - span.text.trimStart().length))
                }
            }
        }
    }
    offer?.let { shown ->
        FilesUrlOfferLine(
            shown,
            load = actions::loadLinkPreview,
            previewsOn = appSettings.showLinkPreviews,
            onAttach = {
                own.skip = true
                if (!filesAttachUrl(composer, shown)) own.skip = false
                offer = null
            },
            onKeep = { offer = null },
        )
    }
}

@Composable
private fun FilesUrlOfferLine(
    offer: FilesUrlOffer,
    load: suspend (String) -> dev.hermeskotlin.core.media.LinkPreview?,
    previewsOn: Boolean,
    onAttach: () -> Unit,
    onKeep: () -> Unit,
) {
    // The host while the title loads or fails, and whenever it isn't read (link previews off).
    val title by produceState<String?>(null, offer.url, previewsOn) {
        value = filesUrlOfferTitle(offer.url, previewsOn, load)
    }
    val host = offer.url.substringAfter("://").substringBefore('/')
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Column(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 8.dp)
            .background(Theme[colors][surface], shape).border(1.dp, Theme[colors][stroke], shape)
            .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            UnstyledIcon(Lucide.Link, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title ?: host, style = Theme[typography][bodySmall], color = Theme[colors][textColor], maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(stringResource(Res.string.files3_url_detail), style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 2)
            }
            IconButton(Lucide.X, contentDescription = stringResource(Res.string.files3_url_keep), onClick = onKeep, iconSize = 14.dp)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End)) {
            Button(stringResource(Res.string.files3_url_keep), onClick = onKeep, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(stringResource(Res.string.files3_url_attach), onClick = onAttach, variant = ButtonVariant.Secondary, size = ButtonSize.Small)
        }
    }
}

/**
 * The title shown for a pasted or shared link, read through the link-preview fetcher (no gateway cookies go along)
 * only while link previews are on (Settings › Chat, off by default), as for links in replies: fetching a pasted link
 * on its own could use up a one-time link (a sign-in or password-reset link) or tell its site the user has it. Null
 * shows the link's host.
 */
internal suspend fun filesUrlOfferTitle(
    url: String,
    previewsOn: Boolean,
    load: suspend (String) -> dev.hermeskotlin.core.media.LinkPreview?,
): String? = if (!previewsOn) null else runCatching { load(url) }.getOrNull()?.title?.takeIf { it.isNotBlank() }
