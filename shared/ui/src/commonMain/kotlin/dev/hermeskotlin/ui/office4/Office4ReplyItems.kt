package dev.hermeskotlin.ui.office4

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.composables.icons.lucide.FileSpreadsheet
import com.composables.icons.lucide.FileText
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Presentation
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.office4.Office4Export
import dev.hermeskotlin.core.office4.Office4Format
import dev.hermeskotlin.ui.chat.LocalNotice
import dev.hermeskotlin.ui.files.LocalFilesChat
import dev.hermeskotlin.ui.chat.MediaActions
import dev.hermeskotlin.ui.chat.rememberMediaActions
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.RowMenuItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource

/** Saves outlive the menu that started them: the menu leaves the screen as soon as it's tapped. */
private val office4Scope = MainScope()

/**
 * A reply's Save as Word, Save tables as Excel (only when it has a table) and Save as slides: the file is written on
 * this device from the reply's Markdown, with nothing sent anywhere, and saved as other saved files are (the phone's
 * Downloads/Luna with its saved-file notice to open it; the desktop's Save dialog). The chat's title names the file.
 */
@Composable
internal fun office4ReplyItems(message: ChatMessage.Assistant, text: String): List<RowMenuItem> {
    if (message.streaming || text.isBlank()) return emptyList()
    val title = LocalFilesChat.current?.title?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.files3_pdf_reply_title)
    val formats = remember(text) { Office4Export.formatsFor(text) }
    if (formats.isEmpty()) return emptyList()
    val media = rememberMediaActions()
    val notice = LocalNotice.current
    val failed = stringResource(Res.string.files4_office_failed)
    val word = stringResource(Res.string.files4_office_word)
    val excel = stringResource(Res.string.files4_office_excel)
    val slides = stringResource(Res.string.files4_office_slides)
    return formats.map { format ->
        val (label, icon) = when (format) {
            Office4Format.Word -> word to Lucide.FileText
            Office4Format.Excel -> excel to Lucide.FileSpreadsheet
            Office4Format.PowerPoint -> slides to Lucide.Presentation
        }
        RowMenuItem(label, icon) {
            office4Scope.launch { office4Save(media, format, title, text, failed, notice) }
        }
    }
}

/** Writes the file off the main thread and saves it; what the save said (or why writing failed) goes to [notice]. */
internal suspend fun office4Save(media: MediaActions, format: Office4Format, title: String, markdown: String, failed: String, notice: (String) -> Unit) {
    val bytes = try {
        withContext(Dispatchers.Default) { Office4Export.write(format, title, markdown) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        null
    }
    if (bytes == null) {
        notice(failed)
        return
    }
    media.saveOutcome(bytes, Office4Export.fileName(title, format))?.let { notice(it.text) }
}
