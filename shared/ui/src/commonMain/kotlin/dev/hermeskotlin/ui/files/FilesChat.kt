package dev.hermeskotlin.ui.files

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.OutgoingAttachment
import dev.hermeskotlin.ui.sessions.RowMenuItem
import dev.hermeskotlin.ui.chat.ChatViewModel

/** The open chat, for this area's reply menu items and picture tools; null outside a chat. */
class FilesChatRef(val chat: ChatViewModel, val title: String?)

val LocalFilesChat = staticCompositionLocalOf<FilesChatRef?> { null }

/** The open chat as [LocalFilesChat] gives it. */
@Composable
fun rememberFilesChat(chat: ChatViewModel, title: String?): FilesChatRef {
    // Downloads cut off when the app last stopped go on once a chat is open (the app's first screen).
    LaunchedEffect(Unit) { filesDownloads()?.restore() }
    return remember(chat, title) { FilesChatRef(chat, title) }
}

/**
 * The menu rows this area adds under a reply: Compare with original (after a picture edit), Save as PDF, Share as
 * picture, Open in canvas.
 */
@Composable
internal fun filesReplyItems(message: ChatMessage.Assistant, text: String): List<RowMenuItem> =
    // Only in an open chat: a reply shown elsewhere (a preview, a search hit) keeps its menu as it was.
    if (LocalFilesChat.current == null) emptyList() else filesCompareItems(message) + filesPdfReplyItems(message, text) +
        // Save as Word, Excel or slides (office4/Office4ReplyItems.kt).
        dev.hermeskotlin.ui.office4.office4ReplyItems(message, text) + filesShareImageItems(message, text) +
        filesCanvasItems(message, text)

/** How [filesStartTurn] went: sent at once, or put in the draft beside what was there already. */
enum class FilesTurn { Sent, InDraft }

/**
 * Starts a turn of [text] with [files] in [chat]. A draft already being written is never overwritten or sent along:
 * then the files join its tray and the text goes after it, for the user to send.
 */
internal fun filesStartTurn(chat: ChatViewModel, text: String, files: List<OutgoingAttachment>): FilesTurn {
    val draft = chat.composer.text.toString()
    val busy = draft.isNotBlank() || chat.attachments.value.isNotEmpty()
    chat.addAttachments(files)
    if (busy) {
        chat.composer.setTextAndPlaceCursorAtEnd(if (draft.isBlank()) text else draft.trimEnd() + "\n\n" + text)
        return FilesTurn.InDraft
    }
    chat.composer.setTextAndPlaceCursorAtEnd(text)
    chat.send(null)
    return FilesTurn.Sent
}

/** Puts [text] into [chat]'s composer: in place of an empty draft, or after what's there. */
internal fun filesPutInComposer(chat: ChatViewModel, text: String) {
    val draft = chat.composer.text.toString()
    chat.composer.setTextAndPlaceCursorAtEnd(if (draft.isBlank()) text else draft.trimEnd() + "\n\n" + text)
}
