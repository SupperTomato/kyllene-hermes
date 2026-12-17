package dev.hermeskotlin.ui.files

import androidx.compose.runtime.Composable
import com.composables.icons.lucide.FileDown
import com.composables.icons.lucide.Lucide
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.designsystem.components.SheetAction
import dev.hermeskotlin.ui.chat.LocalNotice
import dev.hermeskotlin.ui.chat.MediaActions
import dev.hermeskotlin.ui.chat.SaveOutcome
import dev.hermeskotlin.ui.chat.rememberMediaActions
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.RowMenuItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** Exports outlive the menu that started them: the menu leaves the screen as soon as it's tapped. */
private val filesPdfScope = MainScope()

/**
 * Writes [doc] and hands it on as [name]: a desktop saves it where its Save dialog says, a phone shares it (Files,
 * Drive, a messenger). What's said back goes to [onOutcome]; a cancelled dialog says nothing.
 */
private suspend fun filesDeliverPdf(media: MediaActions, doc: FilesPdfDoc, name: String, failed: String, onOutcome: (SaveOutcome?) -> Unit) {
    val bytes = try {
        filesWritePdf(doc)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        onOutcome(SaveOutcome(failed.replace("%1\$s", e.message ?: e::class.simpleName.orEmpty()), saved = false))
        return
    }
    if (isDesktop) onOutcome(media.saveOutcome(bytes, name)) else media.share(bytes, name)
}

/** The chat menu's Export as PDF: the conversation as the Markdown export has it, on A4 pages. */
@Composable
internal fun FilesPdfExportAction(title: String, messages: List<ChatMessage>, dismiss: () -> Unit, onOutcome: (SaveOutcome?) -> Unit) {
    if (messages.isEmpty()) return
    val media = rememberMediaActions()
    val you = stringResource(Res.string.files3_pdf_you)
    val attached = stringResource(Res.string.files3_pdf_attached)
    val failed = stringResource(Res.string.files3_pdf_failed)
    SheetAction(stringResource(Res.string.files3_pdf_export), Lucide.FileDown, {
        dismiss()
        val doc = filesChatPdf(title, messages, you, "Hermes", attached)
        filesPdfScope.launch { filesDeliverPdf(media, doc, filesPdfName(title), failed, onOutcome) }
    })
}

/** A reply's Save as PDF: that reply alone, under the chat's title. */
@Composable
internal fun filesPdfReplyItems(message: ChatMessage.Assistant, text: String): List<RowMenuItem> {
    if (message.streaming || text.isBlank()) return emptyList()
    val media = rememberMediaActions()
    val notice = LocalNotice.current
    val title = LocalFilesChat.current?.title?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.files3_pdf_reply_title)
    val failed = stringResource(Res.string.files3_pdf_failed)
    return listOf(
        RowMenuItem(stringResource(Res.string.files3_pdf_reply), Lucide.FileDown) {
            val doc = FilesPdfDoc(title, listOf(FilesPdfSection("Hermes", filesPlainText(text.trim()))))
            filesPdfScope.launch { filesDeliverPdf(media, doc, filesPdfName(title), failed) { it?.let { outcome -> notice(outcome.text) } } }
        },
    )
}
