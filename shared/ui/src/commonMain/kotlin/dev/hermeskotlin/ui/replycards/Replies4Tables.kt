package dev.hermeskotlin.ui.replycards

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.hermeskotlin.core.settings.Replies4Settings
import dev.hermeskotlin.designsystem.components.ReplyTableOptions
import dev.hermeskotlin.designsystem.components.ReplyTableWords
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/** What a reply's tables may do, from Settings › Chat (Replies4SettingsRows.kt), in the app's language. */
@Composable
internal fun rememberReplies4TableOptions(settings: Replies4Settings): ReplyTableOptions {
    // The header's name is put in by the table itself, so the placeholder is handed over as it is.
    val sortBy = stringResource(Res.string.replies4_table_sort_by, "%1\$s")
    val ascending = stringResource(Res.string.replies4_table_ascending)
    val descending = stringResource(Res.string.replies4_table_descending)
    val sortedBy = stringResource(Res.string.replies4_table_sorted_by, "%1\$s")
    val clearSort = stringResource(Res.string.replies4_table_clear_sort)
    return remember(settings.sortableTables, settings.pinFirstColumn, sortBy, ascending, descending, sortedBy, clearSort) {
        ReplyTableOptions(
            sortable = settings.sortableTables,
            pinFirstColumn = settings.pinFirstColumn,
            words = ReplyTableWords(sortBy, ascending, descending, sortedBy, clearSort),
        )
    }
}
