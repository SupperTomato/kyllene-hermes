package dev.hermeskotlin.ui.magpie

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import dev.hermeskotlin.designsystem.components.*
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Bot
import com.composables.icons.lucide.Calendar
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.FileImage
import com.composables.icons.lucide.FileText
import com.composables.icons.lucide.Folder
import com.composables.icons.lucide.GraduationCap
import com.composables.icons.lucide.Heart
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.Lightbulb
import com.composables.icons.lucide.ListOrdered
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Puzzle
import com.composables.icons.lucide.Scale
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Share2
import com.composables.icons.lucide.SquareTerminal
import com.composables.icons.lucide.StickyNote
import com.composables.icons.lucide.User
import com.composables.icons.lucide.X
import com.composables.icons.lucide.Zap
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.core.magpie.LibraryBreakdown
import dev.hermeskotlin.core.magpie.LibraryEntry
import dev.hermeskotlin.core.magpie.LibraryItemReply
import dev.hermeskotlin.core.magpie.LibraryKind
import dev.hermeskotlin.core.magpie.LibraryReply
import dev.hermeskotlin.core.magpie.LibrarySection
import dev.hermeskotlin.core.magpie.activeMemories
import dev.hermeskotlin.core.magpie.breakdown
import dev.hermeskotlin.core.magpie.decodeMagpie
import dev.hermeskotlin.core.magpie.entries
import dev.hermeskotlin.core.magpie.libraryBreakdown
import dev.hermeskotlin.core.magpie.librarySplitFrontMatter
import dev.hermeskotlin.core.magpie.libraryTop
import dev.hermeskotlin.core.magpie.list
import dev.hermeskotlin.core.magpie.magpieErrors
import dev.hermeskotlin.core.magpie.memoryKinds
import dev.hermeskotlin.core.magpie.pluginOrigins
import dev.hermeskotlin.core.magpie.search
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.errorMessage
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.accentSoft
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.BottomSheet
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Chip
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.components.MarkdownText
import dev.hermeskotlin.designsystem.components.Skeleton
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.designsystem.components.plainTextClipEntry
import dev.hermeskotlin.designsystem.components.verticalScrollWithBar
import dev.hermeskotlin.designsystem.eyebrow
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusMedium
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.well
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.PluralStringResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Duration.Companion.minutes

// The Library tab: what Magpie's Library gives the agents beyond MCP servers, read-only. An item's text is read only
// when it's opened, with e-mail addresses and keys hidden by the plugin.

/** The Library tab: the library, read again every five minutes as the desktop page does. */
@Composable
internal fun MagpieLibraryTab() {
    val load = rememberMagpie("library", every = 5.minutes) { it.decodeMagpie<LibraryReply>() }
    MagpieTabScroll {
        MagpieNotes(load.notes)
        MagpieLoaded(load) { reply -> MagpieLibraryView(reply, load.fetchedAt) }
    }
}

/** An item's text as read for its preview: being read, or read (with what went wrong, if anything). */
internal data class MagpieLibraryRead(
    val loading: Boolean = false,
    val reply: LibraryItemReply? = null,
    val errors: List<String> = emptyList(),
)

/**
 * The tab's body for one reply: the headline tiles, the search, the sections and the open one's items, and the
 * picked item's text (beside the list on a wide window, in a sheet on a phone). [openKind], [openItem] and [read]
 * start it on a section, an item and its text, for previews.
 */
@Composable
internal fun MagpieLibraryView(
    reply: LibraryReply,
    fetchedAt: String? = null,
    openKind: LibraryKind = LibraryKind.Memory,
    openItem: String? = null,
    read: MagpieLibraryRead? = null,
) {
    if (reply.sections == null) {
        MagpieNotice(stringResource(Res.string.magpie_library_unreadable), MagpieTone.Warn)
        return
    }
    var kindId by rememberSaveable { mutableStateOf(openKind.id) }
    val kind = LibraryKind.of(kindId) ?: LibraryKind.Memory
    var memKind by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf(openItem) }
    val search = rememberTextFieldState()
    val needle = search.text.toString().trim()
    val searching = needle.isNotEmpty()
    val rows = if (searching) reply.search(needle) else reply.list(kind, memKind)
    val picked = selected?.let { key -> reply.allEntriesByKey(key) }
    val pick: (LibraryEntry?) -> Unit = { entry -> selected = if (entry == null || entry.key == selected) null else entry.key }
    val pickKind: (LibraryKind) -> Unit = {
        kindId = it.id
        memKind = ""
        selected = null
        search.libraryClear()
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        LibraryHeader(reply, fetchedAt)
        LibraryTiles(reply)
        TextField(search, placeholder = stringResource(Res.string.magpie_library_search), leadingIcon = Lucide.Search, clearable = true)
        LibrarySectionChips(kind.takeUnless { searching }, reply, pickKind)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val wide = maxWidth >= 860.dp
            if (wide) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(1.1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        LibraryListCard(reply, kind, rows, searching, needle, memKind, { memKind = it }, picked?.key, pick)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        if (picked != null) {
                            MagpieCard(padding = 0.dp) {
                                LibraryPreviewLoader(picked, reply.dashboardUrl, read, onClose = { selected = null })
                            }
                        } else {
                            LibrarySummaryCard(reply, kind, onPick = pick)
                        }
                    }
                }
            } else {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    LibraryListCard(reply, kind, rows, searching, needle, memKind, { memKind = it }, picked?.key, pick)
                    if (!searching && reply.count(kind) > 0) LibrarySummaryCard(reply, kind, onPick = pick)
                }
                BottomSheet(visible = picked != null, onDismiss = { selected = null }) {
                    if (picked != null) {
                        Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScrollWithBar().padding(bottom = 12.dp)) {
                            LibraryPreviewLoader(picked, reply.dashboardUrl, read, onClose = null)
                        }
                    }
                }
            }
        }
        LibraryFoot(reply)
    }
}

/** The sections as chips in a row that scrolls sideways, the open one scrolled into sight. */
@Composable
private fun LibrarySectionChips(open: LibraryKind?, reply: LibraryReply, onPick: (LibraryKind) -> Unit) {
    val scroll = rememberScrollState()
    val spans = remember { mutableStateMapOf<LibraryKind, IntRange>() }
    val margin = with(LocalDensity.current) { 16.dp.roundToPx() }
    val span = open?.let { spans[it] }
    LaunchedEffect(open, span, scroll.viewportSize) {
        if (span == null || scroll.viewportSize == 0) return@LaunchedEffect
        val view = scroll.value until scroll.value + scroll.viewportSize
        if (span.first < view.first || span.last > view.last) scroll.scrollTo((span.first - margin).coerceAtLeast(0))
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        LibraryKind.entries.forEach { k ->
            Chip(
                libraryShortLabel(k),
                selected = k == open,
                onClick = { onPick(k) },
                count = reply.count(k),
                modifier = Modifier.onPlaced { spans[k] = it.positionInParent().x.toInt()..(it.positionInParent().x.toInt() + it.size.width) },
            )
        }
    }
}

private fun LibraryReply.allEntriesByKey(key: String): LibraryEntry? {
    val kind = LibraryKind.of(key.substringBefore('|')) ?: return null
    val id = key.substringAfter('|')
    return entries(kind).firstOrNull { it.item.id == id }
}

// ── header and tiles ───────────────────────────────────────────────────────────────────────

@Composable
private fun LibraryHeader(reply: LibraryReply, fetchedAt: String?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                stringResource(Res.string.magpie_library_intro),
                style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium),
                color = Theme[colors][text],
            )
            LibraryQuiet(
                listOfNotNull(
                    pluralStringResource(Res.plurals.magpie_library_items, reply.total, reply.total),
                    reply.agents.takeIf { it > 0 }?.let { stringResource(Res.string.magpie_library_connected, pluralStringResource(Res.plurals.magpie_library_agents, it, it)) },
                    fetchedAt?.let { stringResource(Res.string.magpie_updated, magpieAgo(it)) },
                ).joinToString(" · "),
                maxLines = 2,
            )
        }
        LibraryOpenInMagpie(reply.dashboardUrl, null, iconOnly = false)
    }
}

@Composable
private fun LibraryTiles(reply: LibraryReply) {
    val given = LibraryKind.given.filter { reply.count(it) > 0 }
    val total = reply.givenTotal
    val agents = pluralStringResource(Res.plurals.magpie_library_agents, reply.agents, reply.agents)
    val mem = reply.section(LibraryKind.Memory)
    val active = reply.activeMemories()
    val (native, fromLibrary) = reply.pluginOrigins()
    val artifacts = reply.count(LibraryKind.Artifacts)
    MagpieStatGrid(
        listOf(
            MagpieStat(
                magpieCount(total),
                stringResource(Res.string.magpie_library_tile_given),
                if (total > 0) {
                    given.map { libraryCountOf(it, reply.count(it)) }.joinToString(" · ")
                } else {
                    stringResource(Res.string.magpie_library_given_none, agents)
                },
            ),
            MagpieStat(
                magpieCount(active),
                stringResource(Res.string.magpie_library_tile_memory),
                listOfNotNull(stringResource(Res.string.magpie_library_in_use), librarySemanticShort(mem), mem.distill?.last?.let { stringResource(Res.string.magpie_library_tidied, magpieAgo(it)) })
                    .joinToString(" · "),
            ),
            MagpieStat(magpieCount(reply.count(LibraryKind.Plugins)), stringResource(Res.string.magpie_library_tile_plugins), stringResource(Res.string.magpie_library_plugin_origins, native, fromLibrary)),
            MagpieStat(
                magpieCount(artifacts),
                stringResource(Res.string.magpie_library_tile_artifacts),
                stringResource(if (artifacts > 0) Res.string.magpie_library_artifacts_some else Res.string.magpie_library_artifacts_none),
            ),
        ),
        minTileWidth = 160.dp,
    )
}

@Composable
private fun librarySemanticShort(mem: LibrarySection): String? {
    val sem = mem.semantic ?: return null
    return when {
        !sem.on -> stringResource(Res.string.magpie_library_sem_words)
        !sem.installed -> stringResource(Res.string.magpie_library_sem_not_installed)
        sem.of > 0 && sem.read < sem.of -> stringResource(Res.string.magpie_library_sem_indexed, sem.read, sem.of)
        else -> stringResource(Res.string.magpie_library_sem_meaning)
    }
}

// ── the list ───────────────────────────────────────────────────────────────────────────────

@Composable
private fun LibraryListCard(
    reply: LibraryReply,
    kind: LibraryKind,
    rows: List<LibraryEntry>,
    searching: Boolean,
    needle: String,
    memKind: String,
    onMemKind: (String) -> Unit,
    selected: String?,
    onPick: (LibraryEntry?) -> Unit,
) {
    MagpieCard(
        title = if (searching) stringResource(Res.string.magpie_library_matches) else libraryLabel(kind),
        subtitle = if (searching) pluralStringResource(Res.plurals.magpie_library_items, rows.size, rows.size) else libraryWhat(kind),
    ) {
        val section = reply.section(kind)
        if (!searching && kind == LibraryKind.Memory && section.total > 0) LibraryMemoryStrip(section, memKind, onMemKind)
        when {
            rows.isNotEmpty() -> Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                rows.forEach { entry -> LibraryRow(entry, showKind = searching, selected = entry.key == selected, onClick = { onPick(entry) }) }
            }
            searching -> MagpieEmpty(stringResource(Res.string.magpie_library_no_match, needle))
            else -> LibraryEmptySection(kind, section)
        }
        if (!searching && kind == LibraryKind.Rules && section.agentFiles.isNotEmpty()) LibraryAgentFiles(section)
    }
}

@Composable
private fun LibraryEmptySection(kind: LibraryKind, section: LibrarySection) {
    val extra = when {
        kind == LibraryKind.Skills && section.found > 0 -> pluralStringResource(Res.plurals.magpie_library_found_skills, section.found, section.found)
        section.agentsCan > 0 -> pluralStringResource(Res.plurals.magpie_library_agents_can, section.agentsCan, section.agentsCan)
        else -> null
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        LibraryGlyph(libraryIcon(kind), on = false)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(stringResource(Res.string.magpie_library_empty_section), style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text])
            LibraryQuiet(listOfNotNull(extra, libraryNext(kind)).joinToString(" "), maxLines = 4)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LibraryRow(entry: LibraryEntry, showKind: Boolean, selected: Boolean, onClick: () -> Unit) {
    val look = libraryLook(entry)
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (selected) Theme[colors][accentSoft] else Color.Transparent, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .alpha(if (entry.item.empty) 0.7f else 1f),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        LibraryGlyph(look.icon)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                look.name,
                style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
                color = Theme[colors][text],
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val pills = (if (showKind) listOf(libraryShortLabel(entry.kind) to MagpieTone.Neutral) else emptyList()) + look.chips
            if (pills.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    pills.forEach { (label, tone) -> MagpiePill(label, tone) }
                }
            }
            if (look.line.isNotBlank()) LibraryQuiet(look.line, maxLines = 2, color = Theme[colors][textSecondary])
        }
    }
}

/** How a row shows an item: its name, pills and one line under them. */
private data class LibraryLook(val icon: ImageVector, val name: String, val chips: List<Pair<String, MagpieTone>>, val line: String)

@Composable
private fun libraryLook(entry: LibraryEntry): LibraryLook {
    val x = entry.item
    val chips = mutableListOf<Pair<String, MagpieTone>>()
    var name = x.name.ifBlank { x.id }
    var sub = x.description
    var icon = libraryIcon(entry.kind)
    when (entry.kind) {
        LibraryKind.Memory -> {
            icon = libraryMemoryIcon(x.kind)
            name = if (x.tags.isNotEmpty()) x.tags.joinToString(" · ") else stringResource(Res.string.magpie_library_mem_untagged, libraryMemoryKind(x.kind))
            sub = listOfNotNull(
                if (x.uses > 0) pluralStringResource(Res.plurals.magpie_library_used_times, x.uses, x.uses) else stringResource(Res.string.magpie_library_not_used),
                when (x.scope) {
                    "agent" -> stringResource(Res.string.magpie_library_only, x.scopeAgent.ifBlank { stringResource(Res.string.magpie_library_one_agent) })
                    "project" -> stringResource(Res.string.magpie_library_one_project)
                    else -> null
                },
                x.from.takeIf { it.isNotBlank() }?.let { stringResource(Res.string.magpie_library_saved_by, it) },
            ).joinToString(" · ")
            chips += libraryMemoryKind(x.kind) to (if (x.kind == "preference") MagpieTone.Accent else MagpieTone.Neutral)
            if (x.status.isNotBlank() && x.status != "active") chips += x.status to MagpieTone.Neutral
            if (x.pinned) chips += stringResource(Res.string.magpie_library_pinned) to MagpieTone.Accent
        }
        LibraryKind.Plugins -> {
            chips += (if (x.native) x.agents.firstOrNull() ?: stringResource(Res.string.magpie_library_agent) else stringResource(Res.string.magpie_library_from_library)) to
                (if (x.native) MagpieTone.Neutral else MagpieTone.Accent)
            if (!x.enabled) chips += stringResource(Res.string.magpie_library_off) to MagpieTone.Neutral
            if (x.update) chips += stringResource(Res.string.magpie_library_update) to MagpieTone.Warn
            if (x.parts.isNotEmpty()) {
                sub = (x.parts.entries.map { (k, n) -> libraryPartCount(k, n) } + listOfNotNull(x.version.takeIf { it.isNotBlank() }?.let { "v$it" }))
                    .joinToString(" · ")
            }
        }
        LibraryKind.Rules -> {
            chips += stringResource(if (x.instructions) Res.string.magpie_library_chip_instructions else Res.string.magpie_library_chip_rule) to MagpieTone.Neutral
            if (!x.on) chips += stringResource(Res.string.magpie_library_off) to MagpieTone.Neutral
        }
        LibraryKind.Projects -> {
            sub = (
                listOfNotNull(x.missing.takeIf { it }?.let { stringResource(Res.string.magpie_library_folder_missing) }) +
                    listOf("skills" to x.skills, "servers" to x.servers, "subagents" to x.subagents, "hooks" to x.hooks, "plugins" to x.plugins)
                        .filter { it.second > 0 }.map { (k, n) -> libraryPartCount(k, n) } +
                    listOfNotNull(x.hasInstructions.takeIf { it }?.let { stringResource(Res.string.magpie_library_own_instructions) })
                ).joinToString(" · ").ifBlank { stringResource(Res.string.magpie_library_global_set) }
            if (x.problems > 0) chips += pluralStringResource(Res.plurals.magpie_library_problems, x.problems, x.problems) to MagpieTone.Warn
        }
        LibraryKind.Skills -> when (x.sourceKind) {
            "" -> Unit
            "github" -> chips += "GitHub" to MagpieTone.Neutral
            "git" -> chips += "git" to MagpieTone.Neutral
            "folder" -> chips += stringResource(Res.string.magpie_library_linked) to MagpieTone.Neutral
            else -> chips += x.sourceKind to MagpieTone.Neutral
        }
        LibraryKind.Subagents -> if (x.model.isNotBlank()) chips += x.model.substringAfterLast('/') to MagpieTone.Neutral
        LibraryKind.Artifacts -> {
            if (x.shared) chips += stringResource(Res.string.magpie_library_shared_chip) to MagpieTone.Accent
            val versions = x.versions ?: 0
            if (versions > 1) chips += pluralStringResource(Res.plurals.magpie_library_versions, versions, versions) to MagpieTone.Neutral
        }
        LibraryKind.Shared -> chips += (
            if (x.direction == "imported") stringResource(Res.string.magpie_library_imported) to MagpieTone.Neutral
            else stringResource(Res.string.magpie_library_shared_chip) to MagpieTone.Accent
            )
        LibraryKind.Hooks -> {
            if (x.event.isNotBlank()) chips += x.event to MagpieTone.Neutral
            if (x.problems > 0) chips += pluralStringResource(Res.plurals.magpie_library_problems, x.problems, x.problems) to MagpieTone.Warn
        }
        LibraryKind.Commands -> Unit
    }
    val agents = x.agents.takeIf { it.isNotEmpty() }?.let { a -> a.take(3).joinToString(", ") + if (a.size > 3) " +${a.size - 3}" else "" }
    val line = listOfNotNull(sub.takeIf { it.isNotBlank() }, agents, x.time?.let { magpieAgo(it) }).joinToString(" · ")
    return LibraryLook(icon, name, chips, line)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LibraryMemoryStrip(mem: LibrarySection, memKind: String, onMemKind: (String) -> Unit) {
    val kinds = mem.memoryKinds()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (kinds.size > 1) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip(stringResource(Res.string.magpie_library_all), selected = memKind.isEmpty(), onClick = { onMemKind("") }, count = mem.total)
                kinds.forEach { (k, n) -> Chip(libraryMemoryKind(k), selected = memKind == k, onClick = { onMemKind(if (memKind == k) "" else k) }, count = n) }
            }
        }
        val sem = mem.semantic
        val dist = mem.distill
        val facts = listOfNotNull(
            sem?.let {
                when {
                    !it.on -> stringResource(Res.string.magpie_library_sem_words_only)
                    !it.installed -> stringResource(Res.string.magpie_library_sem_meaning_missing)
                    it.sizeMb != null -> stringResource(Res.string.magpie_library_sem_meaning_size, it.sizeMb!!)
                    else -> stringResource(Res.string.magpie_library_sem_meaning_on)
                }
            },
            dist?.let {
                if (!it.on) {
                    stringResource(Res.string.magpie_library_distill_off)
                } else {
                    listOfNotNull(
                        stringResource(Res.string.magpie_library_distill_on),
                        it.last?.let { last -> stringResource(Res.string.magpie_library_tidied, magpieAgo(last)) },
                        it.model.takeIf { m -> m.isNotBlank() }?.let { m -> stringResource(Res.string.magpie_library_with, m) },
                    ).joinToString(", ")
                }
            },
            mem.suggestions.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.magpie_library_suggestions, it, it) },
            mem.claudemem?.new?.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.magpie_library_claudemem, it, it) },
        )
        val shape = RoundedCornerShape(Theme[radii][radiusMedium])
        Row(
            Modifier.fillMaxWidth().background(Theme[colors][well], shape).padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            UnstyledIcon(Lucide.Info, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(14.dp).padding(top = 1.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (facts.isNotEmpty()) LibraryQuiet(facts.joinToString(" · "), maxLines = 4, color = Theme[colors][textSecondary])
                LibraryQuiet(stringResource(Res.string.magpie_library_memory_about), maxLines = 5)
            }
        }
    }
}

@Composable
private fun LibraryAgentFiles(section: LibrarySection) {
    var open by rememberSaveable { mutableStateOf(false) }
    val files = section.agentFiles
    Column(Modifier.fillMaxWidth()) {
        MagpieDivider()
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            UnstyledIcon(Lucide.FileText, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(16.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(Res.string.magpie_library_agent_files), style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text])
                LibraryQuiet(stringResource(Res.string.magpie_library_agent_files_on, files.count { it.on }, files.size))
            }
            UnstyledIcon(if (open) Lucide.ChevronDown else Lucide.ChevronRight, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(16.dp))
        }
        if (open) {
            files.forEachIndexed { i, f ->
                if (i > 0) MagpieDivider()
                Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(f.agent, style = Theme[typography][bodySmall], color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(f.file, style = Theme[typography][caption].copy(fontFamily = FontFamily.Monospace), color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    MagpiePill(
                        stringResource(if (f.on) Res.string.magpie_library_shared_on else Res.string.magpie_library_own_only),
                        if (f.on) MagpieTone.Good else MagpieTone.Neutral,
                    )
                }
            }
        }
    }
}

// ── the section's summary ──────────────────────────────────────────────────────────────────

@Composable
private fun LibrarySummaryCard(reply: LibraryReply, kind: LibraryKind, onPick: (LibraryEntry) -> Unit) {
    val n = reply.count(kind)
    val items = reply.section(kind).items
    val breakdown = kind.breakdown()
    val rows = libraryBreakdown(items, breakdown)
    val top = libraryTop(reply.entries(kind))
    MagpieCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LibraryGlyph(libraryIcon(kind), on = n > 0, big = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    libraryCountOf(kind, n),
                    style = Theme[typography][bodySmall].copy(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
                    color = Theme[colors][text],
                )
                if (n == 0) LibraryQuiet(libraryWhat(kind), maxLines = 3)
            }
        }
        if (n > 0 && rows.isNotEmpty()) {
            LibraryBlock(libraryBreakdownTitle(breakdown)) {
                val denominator = (items.size.takeIf { it > 0 } ?: n).toDouble()
                rows.take(8).forEach { (key, count) ->
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(Modifier.fillMaxWidth()) {
                            Text(
                                libraryBreakdownLabel(breakdown, key),
                                style = Theme[typography][bodySmall],
                                color = Theme[colors][text],
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(magpieCount(count), style = Theme[typography][caption], color = Theme[colors][textSecondary])
                        }
                        MagpieMeter(count / denominator, tone = MagpieTone.Accent, height = 4.dp)
                    }
                }
            }
        }
        if (top.size > 1) {
            LibraryBlock(stringResource(if (kind == LibraryKind.Memory) Res.string.magpie_library_most_used else Res.string.magpie_library_latest)) {
                Column {
                    top.forEach { entry ->
                        val look = libraryLook(entry)
                        Row(
                            Modifier.fillMaxWidth().clickable { onPick(entry) }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            UnstyledIcon(look.icon, contentDescription = null, tint = Theme[colors][accent], modifier = Modifier.size(14.dp))
                            Text(look.name, style = Theme[typography][bodySmall], color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            val x = entry.item
                            LibraryQuiet(
                                when {
                                    x.uses > 0 -> pluralStringResource(Res.plurals.magpie_library_uses, x.uses, x.uses)
                                    x.time != null -> magpieAgo(x.time)
                                    else -> ""
                                },
                            )
                        }
                    }
                }
            }
        }
        LibraryQuiet(if (n > 0) stringResource(Res.string.magpie_library_pick_hint) else libraryNext(kind), maxLines = 3)
    }
}

// ── one item ───────────────────────────────────────────────────────────────────────────────

/** Reads [entry]'s text (a skill's other [file] when picked) and shows it. [given] stands in for the read, in previews. */
@Composable
private fun LibraryPreviewLoader(entry: LibraryEntry, dashboardUrl: String, given: MagpieLibraryRead?, onClose: (() -> Unit)?) {
    val magpie = LocalMagpie.current
    var file by remember(entry.key) { mutableStateOf("") }
    var read by remember(entry.key) { mutableStateOf(given ?: MagpieLibraryRead(loading = true)) }
    val failed = stringResource(Res.string.magpie_load_failed)
    LaunchedEffect(entry.key, file) {
        if (given != null && file.isEmpty()) return@LaunchedEffect
        if (magpie == null) {
            read = MagpieLibraryRead(errors = listOf(failed))
            return@LaunchedEffect
        }
        read = read.copy(loading = true)
        val query = buildMap {
            put("kind", entry.kind.id)
            put("id", entry.item.id)
            if (file.isNotEmpty()) put("file", file)
        }
        read = when (val result = magpie.read("library/item", query)) {
            is ApiResult.Success -> MagpieLibraryRead(
                reply = runCatching { result.value.decodeMagpie<LibraryItemReply>() }.getOrNull(),
                errors = result.value.magpieErrors,
            )
            else -> MagpieLibraryRead(errors = listOf(result.errorMessage ?: failed))
        }
    }
    MagpieLibraryItemView(entry, read, dashboardUrl, file, onFile = { file = it }, onClose = onClose)
}

/** One item: its name and facts, who it's given to, a skill's files, and its text as [read]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MagpieLibraryItemView(
    entry: LibraryEntry,
    read: MagpieLibraryRead,
    dashboardUrl: String,
    file: String = "",
    onFile: (String) -> Unit = {},
    onClose: (() -> Unit)? = null,
) {
    val look = libraryLook(entry)
    val d = read.reply
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboard.current
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            LibraryGlyph(look.icon)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    if (entry.kind == LibraryKind.Memory) look.name else d?.title?.ifBlank { null } ?: look.name,
                    style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
                    color = Theme[colors][text],
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                val size = d?.size?.takeIf { it > 0 } ?: entry.item.size ?: 0L
                LibraryQuiet(
                    listOfNotNull(
                        libraryLabel(entry.kind),
                        size.takeIf { it > 0 }?.let { stringResource(Res.string.magpie_library_chars, magpieCount(it)) },
                        d?.version?.takeIf { it.isNotBlank() }?.let { "v$it" },
                        entry.item.time?.let { magpieAgo(it) },
                    ).joinToString(" · "),
                )
            }
            val words = d?.text
            if (!words.isNullOrEmpty()) {
                IconButton(Lucide.Copy, contentDescription = stringResource(Res.string.magpie_library_copy), onClick = { scope.launch { clipboard.setClipEntry(plainTextClipEntry(words)) } })
            }
            LibraryOpenInMagpie(dashboardUrl, if (entry.kind == LibraryKind.Artifacts) "artifacts" else null, iconOnly = true)
            if (onClose != null) IconButton(Lucide.X, contentDescription = stringResource(Res.string.magpie_library_close), onClick = onClose)
        }
        MagpieDivider()
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (entry.item.agents.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.magpie_library_given_to), style = Theme[typography][dev.hermeskotlin.designsystem.label], color = Theme[colors][textTertiary])
                    entry.item.agents.forEach { MagpiePill(it) }
                }
            }
            val files = d?.files.orEmpty()
            if (files.size > 1) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val current = file.ifEmpty { d?.file.orEmpty().ifEmpty { files.first() } }
                    files.forEach { f -> Chip(f, selected = f == current, onClick = { onFile(if (f == files.first()) "" else f) }) }
                }
            }
            when {
                read.loading -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0.5f, 1f, 1f, 0.7f).forEach { Skeleton(Modifier.fillMaxWidth(it).height(12.dp)) }
                }
                d?.text == null && read.errors.isNotEmpty() -> MagpieNotice(read.errors.joinToString(" · "), MagpieTone.Warn)
                d?.text.isNullOrBlank() -> MagpieEmpty(stringResource(Res.string.magpie_library_no_text))
                else -> LibraryText(d!!.text!!, d.format)
            }
            if (d?.truncated == true) MagpieNotice(stringResource(Res.string.magpie_library_truncated, magpieCount(d.size)), MagpieTone.Neutral, icon = Lucide.Info)
            if (d != null && d.tags.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    d.tags.forEach { MagpiePill("#$it", MagpieTone.Accent) }
                }
            }
        }
    }
}

@Composable
private fun LibraryText(words: String, format: String) {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    when (format) {
        "markdown" -> {
            val md = remember(words) { librarySplitFrontMatter(words) }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (md.front.isNotEmpty()) {
                    Column(Modifier.fillMaxWidth().background(Theme[colors][well], shape).padding(horizontal = 12.dp, vertical = 6.dp)) {
                        md.front.forEach { (k, v) -> MagpieKeyValue(k, v) }
                    }
                }
                if (md.body.isNotBlank()) MarkdownText(md.body, textStyle = Theme[typography][bodySmall].copy(color = Theme[colors][text]))
            }
        }
        "code" -> Box(Modifier.fillMaxWidth().background(Theme[colors][well], shape).horizontalScroll(rememberScrollState()).padding(12.dp)) {
            Text(words, style = Theme[typography][caption].copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 17.sp), color = Theme[colors][text])
        }
        else -> Text(words, style = Theme[typography][bodySmall], color = Theme[colors][text])
    }
}

// ── foot ───────────────────────────────────────────────────────────────────────────────────

@Composable
private fun LibraryFoot(reply: LibraryReply) {
    val magpie = LocalMagpie.current
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        LibraryQuiet(
            if (reply.agents > 0) {
                stringResource(Res.string.magpie_library_foot_agents, pluralStringResource(Res.plurals.magpie_library_agents, reply.agents, reply.agents))
            } else {
                stringResource(Res.string.magpie_library_foot)
            },
            maxLines = 3,
        )
        Text(
            stringResource(Res.string.magpie_library_open_tools),
            style = Theme[typography][caption].copy(fontWeight = FontWeight.Medium),
            color = Theme[colors][accent],
            modifier = Modifier.clickable { magpie?.select(MagpieTab.Tools) }.padding(vertical = 4.dp),
        )
    }
}

// ── small parts ────────────────────────────────────────────────────────────────────────────

@Composable
private fun LibraryGlyph(icon: ImageVector, on: Boolean = true, big: Boolean = false) {
    val size = if (big) 44.dp else 30.dp
    Box(
        Modifier
            .size(size)
            .background(if (on) Theme[colors][accentSoft] else Theme[colors][well], RoundedCornerShape(if (big) 14.dp else 8.dp)),
        contentAlignment = Alignment.Center,
    ) {
        UnstyledIcon(icon, contentDescription = null, tint = if (on) Theme[colors][accent] else Theme[colors][textTertiary], modifier = Modifier.size(if (big) 20.dp else 15.dp))
    }
}

@Composable
private fun LibraryBlock(label: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = Theme[typography][dev.hermeskotlin.designsystem.label], color = Theme[colors][textTertiary])
        content()
    }
}

@Composable
private fun LibraryQuiet(words: String, modifier: Modifier = Modifier, maxLines: Int = 1, color: Color = Theme[colors][textTertiary]) {
    if (words.isEmpty()) return
    Text(words, style = Theme[typography][caption], color = color, maxLines = maxLines, overflow = TextOverflow.Ellipsis, modifier = modifier)
}

/** Magpie's dashboard (on [view]), where Library items are added and changed. */
@Composable
private fun LibraryOpenInMagpie(dashboardUrl: String, view: String?, iconOnly: Boolean) {
    if (!dashboardUrl.startsWith("http://") && !dashboardUrl.startsWith("https://")) return
    val uri = LocalUriHandler.current
    val target = dashboardUrl.trimEnd('/') + "/?view=" + (view ?: "library")
    val label = stringResource(Res.string.magpie_library_open_magpie)
    if (iconOnly) {
        IconButton(Lucide.ExternalLink, contentDescription = label, onClick = { runCatching { uri.openUri(target) } })
    } else {
        Button(label, onClick = { runCatching { uri.openUri(target) } }, variant = ButtonVariant.Ghost, size = ButtonSize.Small, leadingIcon = Lucide.ExternalLink)
    }
}

private fun libraryIcon(kind: LibraryKind): ImageVector = when (kind) {
    LibraryKind.Skills -> Lucide.GraduationCap
    LibraryKind.Subagents -> Lucide.Bot
    LibraryKind.Commands -> Lucide.SquareTerminal
    LibraryKind.Rules -> Lucide.Scale
    LibraryKind.Hooks -> Lucide.Zap
    LibraryKind.Projects -> Lucide.Folder
    LibraryKind.Plugins -> Lucide.Puzzle
    LibraryKind.Artifacts -> Lucide.FileImage
    LibraryKind.Memory -> Lucide.Lightbulb
    LibraryKind.Shared -> Lucide.Share2
}

private fun libraryMemoryIcon(kind: String): ImageVector = when (kind) {
    "preference" -> Lucide.Heart
    "fact" -> Lucide.Info
    "project" -> Lucide.Folder
    "person" -> Lucide.User
    "event" -> Lucide.Calendar
    "note" -> Lucide.StickyNote
    "procedure" -> Lucide.ListOrdered
    "decision" -> Lucide.Scale
    else -> Lucide.Lightbulb
}

@Composable
private fun libraryMemoryKind(kind: String): String = when (kind) {
    "preference" -> stringResource(Res.string.magpie_library_mem_preference)
    "fact" -> stringResource(Res.string.magpie_library_mem_fact)
    "project" -> stringResource(Res.string.magpie_library_mem_project)
    "person" -> stringResource(Res.string.magpie_library_mem_person)
    "event" -> stringResource(Res.string.magpie_library_mem_event)
    "note", "" -> stringResource(Res.string.magpie_library_mem_note)
    "procedure" -> stringResource(Res.string.magpie_library_mem_procedure)
    "decision" -> stringResource(Res.string.magpie_library_mem_decision)
    else -> kind.replaceFirstChar { it.uppercase() }
}

private data class LibraryWords(val label: StringResource, val short: StringResource, val what: StringResource, val next: StringResource, val count: PluralStringResource)

private fun libraryWords(kind: LibraryKind): LibraryWords = when (kind) {
    LibraryKind.Skills -> LibraryWords(Res.string.magpie_library_skills, Res.string.magpie_library_skills, Res.string.magpie_library_skills_what, Res.string.magpie_library_skills_next, Res.plurals.magpie_library_n_skills)
    LibraryKind.Subagents -> LibraryWords(Res.string.magpie_library_subagents, Res.string.magpie_library_subagents, Res.string.magpie_library_subagents_what, Res.string.magpie_library_subagents_next, Res.plurals.magpie_library_n_subagents)
    LibraryKind.Commands -> LibraryWords(Res.string.magpie_library_commands, Res.string.magpie_library_commands_short, Res.string.magpie_library_commands_what, Res.string.magpie_library_commands_next, Res.plurals.magpie_library_n_commands)
    LibraryKind.Rules -> LibraryWords(Res.string.magpie_library_rules, Res.string.magpie_library_rules_short, Res.string.magpie_library_rules_what, Res.string.magpie_library_rules_next, Res.plurals.magpie_library_n_rules)
    LibraryKind.Hooks -> LibraryWords(Res.string.magpie_library_hooks, Res.string.magpie_library_hooks, Res.string.magpie_library_hooks_what, Res.string.magpie_library_hooks_next, Res.plurals.magpie_library_n_hooks)
    LibraryKind.Projects -> LibraryWords(Res.string.magpie_library_projects, Res.string.magpie_library_projects, Res.string.magpie_library_projects_what, Res.string.magpie_library_projects_next, Res.plurals.magpie_library_n_projects)
    LibraryKind.Plugins -> LibraryWords(Res.string.magpie_library_plugins, Res.string.magpie_library_plugins, Res.string.magpie_library_plugins_what, Res.string.magpie_library_plugins_next, Res.plurals.magpie_library_n_plugins)
    LibraryKind.Artifacts -> LibraryWords(Res.string.magpie_library_artifacts, Res.string.magpie_library_artifacts, Res.string.magpie_library_artifacts_what, Res.string.magpie_library_artifacts_next, Res.plurals.magpie_library_n_artifacts)
    LibraryKind.Memory -> LibraryWords(Res.string.magpie_library_memory, Res.string.magpie_library_memory, Res.string.magpie_library_memory_what, Res.string.magpie_library_memory_next, Res.plurals.magpie_library_n_memories)
    LibraryKind.Shared -> LibraryWords(Res.string.magpie_library_shared, Res.string.magpie_library_shared, Res.string.magpie_library_shared_what, Res.string.magpie_library_shared_next, Res.plurals.magpie_library_n_shared)
}

@Composable
private fun libraryLabel(kind: LibraryKind): String = stringResource(libraryWords(kind).label)

@Composable
private fun libraryShortLabel(kind: LibraryKind): String = stringResource(libraryWords(kind).short)

@Composable
private fun libraryWhat(kind: LibraryKind): String = stringResource(libraryWords(kind).what)

@Composable
private fun libraryNext(kind: LibraryKind): String = stringResource(libraryWords(kind).next)

@Composable
private fun libraryCountOf(kind: LibraryKind, n: Int): String = pluralStringResource(libraryWords(kind).count, n, n)

/** "3 skills", "1 hook", "2 MCP servers" for a plugin's or project's parts; an unknown part as "4 widget". */
@Composable
private fun libraryPartCount(part: String, n: Int): String = when (part.lowercase().removeSuffix("s")) {
    "skill" -> pluralStringResource(Res.plurals.magpie_library_n_skills, n, n)
    "command" -> pluralStringResource(Res.plurals.magpie_library_n_commands, n, n)
    "subagent", "agent" -> pluralStringResource(Res.plurals.magpie_library_n_subagents, n, n)
    "hook" -> pluralStringResource(Res.plurals.magpie_library_n_hooks, n, n)
    "mcp", "server" -> pluralStringResource(Res.plurals.magpie_library_n_servers, n, n)
    "plugin" -> pluralStringResource(Res.plurals.magpie_library_n_plugins, n, n)
    "rule" -> pluralStringResource(Res.plurals.magpie_library_n_rules, n, n)
    else -> "$n $part"
}

@Composable
private fun libraryBreakdownTitle(breakdown: LibraryBreakdown): String = stringResource(
    when (breakdown) {
        LibraryBreakdown.ByKind -> Res.string.magpie_library_by_kind
        LibraryBreakdown.ByAgentInstalled -> Res.string.magpie_library_by_where
        LibraryBreakdown.ByType -> Res.string.magpie_library_by_type
        LibraryBreakdown.BySharing -> Res.string.magpie_library_by_sharing
        LibraryBreakdown.ByAgent -> Res.string.magpie_library_by_agent
    },
)

@Composable
private fun libraryBreakdownLabel(breakdown: LibraryBreakdown, key: String): String = when (breakdown) {
    LibraryBreakdown.ByKind -> libraryMemoryKind(key)
    LibraryBreakdown.ByAgentInstalled -> key.ifBlank { stringResource(Res.string.magpie_library_magpie_library) }
    LibraryBreakdown.ByType -> stringResource(if (key == "instructions") Res.string.magpie_library_instruction_sets else Res.string.magpie_library_rules_short)
    LibraryBreakdown.BySharing -> stringResource(if (key == "shared") Res.string.magpie_library_shared_chip else Res.string.magpie_library_only_here)
    LibraryBreakdown.ByAgent -> key
}

private fun TextFieldState.libraryClear() = edit { replace(0, length, "") }
