package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/*
 * Settings search. Every row a page draws tells [settingShown] (or the shared rows built on it) its title and
 * caption. To search, the pages are drawn once more, unseen, with a [LunaSettingsRecorder]: there each row only
 * says its words and page to the recorder and draws nothing. So the index is whatever the pages draw, in the app's
 * language, and a row added to a page later is found without anyone listing it.
 */

/** One row as the search knows it: its [page], its title first in [texts], then its caption and value. */
internal class LunaSettingsEntry {
    var page by mutableStateOf<LunaSettingsPage?>(null)
    var texts by mutableStateOf<List<String>>(emptyList())
}

/** The rows the unseen pages said, while they're drawn. */
internal class LunaSettingsRecorder {
    val entries = mutableStateListOf<LunaSettingsEntry>()

    fun add(entry: LunaSettingsEntry) {
        if (entry !in entries) entries.add(entry)
    }

    fun remove(entry: LunaSettingsEntry) {
        entries.remove(entry)
    }

    /** Each row once, as (page, title), the pages in their order. */
    fun rows(): List<Pair<LunaSettingsPage, String>> =
        entries.mapNotNull { entry -> entry.page?.let { page -> entry.texts.firstOrNull()?.let { page to it } } }
}

/** Set while the pages are drawn for the search: rows say their words to it instead of drawing. */
internal val LocalLunaSettingsRecorder = staticCompositionLocalOf<LunaSettingsRecorder?> { null }

/** The page being drawn, for the search's index. */
internal val LocalLunaSettingsPage = staticCompositionLocalOf<LunaSettingsPage?> { null }

/** True (and the row tells the recorder its [texts]) when the pages are being drawn for the search. */
@Composable
internal fun lunaSettingRecorded(texts: Array<out String?>): Boolean {
    val recorder = LocalLunaSettingsRecorder.current ?: return false
    val page = LocalLunaSettingsPage.current
    val entry = remember(recorder) { LunaSettingsEntry() }
    val words = texts.mapNotNull { text -> text?.takeIf { it.isNotBlank() } }
    SideEffect {
        entry.page = page
        entry.texts = words
    }
    DisposableEffect(recorder, entry) {
        recorder.add(entry)
        onDispose { recorder.remove(entry) }
    }
    return true
}

/** A row the search found: its [title], the page it's on, and whether the words were in its title. */
internal data class LunaSettingsHit(val title: String, val page: LunaSettingsPage, val inTitle: Boolean)

/**
 * The rows [query] finds in [entries]: by title first, then by caption, each row once per page. Matching ignores
 * case and takes ' for ’, as the old page's filter did.
 */
internal fun lunaSettingsSearch(entries: List<LunaSettingsEntry>, query: String): List<LunaSettingsHit> {
    if (query.isBlank()) return emptyList()
    val seen = HashSet<Pair<String, LunaSettingsPage>>()
    val inTitle = mutableListOf<LunaSettingsHit>()
    val inCaption = mutableListOf<LunaSettingsHit>()
    for (entry in entries) {
        val page = entry.page ?: continue
        val title = entry.texts.firstOrNull() ?: continue
        val byTitle = settingMatches(query, title)
        if (!byTitle && entry.texts.drop(1).none { settingMatches(query, it) }) continue
        if (!seen.add(title to page)) continue
        if (byTitle) inTitle += LunaSettingsHit(title, page, true) else inCaption += LunaSettingsHit(title, page, false)
    }
    return inTitle + inCaption
}

/**
 * Draws [pages] unseen with [recorder] taking their rows. Measured (inside a bounded box, so a page's own scrolling
 * column is happy) but never placed or drawn.
 */
@Composable
internal fun LunaSettingsIndex(recorder: LunaSettingsRecorder, pages: List<LunaSettingsPage>, body: @Composable (LunaSettingsPage) -> Unit) {
    Layout(
        content = {
            CompositionLocalProvider(LocalLunaSettingsRecorder provides recorder) {
                for (page in pages) {
                    key(page) {
                        CompositionLocalProvider(LocalLunaSettingsPage provides page) { Box { body(page) } }
                    }
                }
            }
        },
    ) { measurables, constraints ->
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else 400.dp.roundToPx()
        val box = Constraints(maxWidth = width, maxHeight = 800.dp.roundToPx())
        measurables.forEach { it.measure(box) }
        layout(0, 0) {}
    }
}

/** A found row's place: its page under the root, "Voice › Dictation". */
@Composable
internal fun lunaSettingsPath(page: LunaSettingsPage): String =
    page.path.drop(1).map { stringResource(it.titleRes) }.joinToString(" › ")

/** The rows found, each with its place; a tap opens it. Under them, a word when nothing matched. */
@Composable
internal fun LunaSettingsResults(query: String, hits: List<LunaSettingsHit>, onOpen: (LunaSettingsHit) -> Unit) {
    if (query.isBlank()) {
        Text(
            stringResource(Res.string.luna_settings_search_empty),
            style = Theme[typography][bodySmall],
            color = Theme[colors][textTertiary],
            modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
            textAlign = TextAlign.Center,
        )
        return
    }
    if (hits.isEmpty()) {
        Text(
            stringResource(Res.string.settings_no_match, query.trim()),
            style = Theme[typography][bodySmall],
            color = Theme[colors][textTertiary],
            modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
            textAlign = TextAlign.Center,
        )
        return
    }
    LunaGroup(null) {
        hits.forEachIndexed { i, hit ->
            if (i > 0) Divider()
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .handCursor()
                    .clickable(role = Role.Button) { onOpen(hit) }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(hit.title, style = Theme[typography][body], color = Theme[colors][text], maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(lunaSettingsPath(hit.page), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                UnstyledIcon(Lucide.ChevronRight, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(18.dp))
            }
        }
    }
}
