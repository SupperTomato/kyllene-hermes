package dev.hermeskotlin.ui.chats3

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Archive
import com.composables.icons.lucide.ClipboardList
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.FolderInput
import com.composables.icons.lucide.History
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Star
import com.composables.icons.lucide.StarOff
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chats3.ProjectBrief
import dev.hermeskotlin.core.chats3.ProjectBriefs
import dev.hermeskotlin.core.chats3.WorkingFolderMarks
import dev.hermeskotlin.core.chats3.chatTitleTags
import dev.hermeskotlin.core.chats3.dashboardChatUrl
import dev.hermeskotlin.core.chats3.folderChipName
import dev.hermeskotlin.core.chats3.parseBriefSkills
import dev.hermeskotlin.core.chats3.projectFolderKey
import dev.hermeskotlin.core.chats3.tagColourIndex
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.projects.Project
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

private inline fun <reified T : Any> koinOrNull(): T? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<T>() }.getOrNull()

// ---- Favourite and recent working folders -------------------------------------------------------------------------

/**
 * Over the working-folder picker: a star for the folder shown, then a line of starred folders and one of folders used
 * lately, each a tap away. Nothing shows where there are none and the stores aren't there.
 */
@Composable
internal fun Chats3FolderMarks(gateway: GatewayUrl, shown: String, onGo: (String) -> Unit) {
    val store = remember { koinOrNull<WorkingFolderMarks>() } ?: return
    val scope = rememberCoroutineScope()
    LaunchedEffect(store) { store.load() }
    val all by store.marks.collectAsState()
    val marks = all[gateway.value] ?: dev.hermeskotlin.core.chats3.FolderMarks()
    val starred = projectFolderKey(shown) in marks.favourites
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(
                stringResource(if (starred) Res.string.chats3_folder_unstar else Res.string.chats3_folder_star),
                onClick = { scope.launch { store.toggleFavourite(gateway.value, shown) } },
                variant = ButtonVariant.Ghost,
                size = ButtonSize.Small,
                leadingIcon = if (starred) Lucide.StarOff else Lucide.Star,
            )
            marks.favourites.forEach { folder -> Chip(text = folderChipName(folder), selected = projectFolderKey(shown) == folder, onClick = { onGo(folder) }) }
        }
        val recents = marks.recents.filter { it !in marks.favourites }
        if (recents.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(Res.string.chats3_folder_recent), style = Theme[typography][caption], color = Theme[colors][textMuted], modifier = Modifier.padding(top = 6.dp))
                recents.forEach { folder -> Chip(text = folderChipName(folder), selected = projectFolderKey(shown) == folder, onClick = { onGo(folder) }) }
            }
        }
    }
}

/** [folder] was picked as a chat's working folder: it goes to the front of the recent ones. */
internal fun chats3FolderUsed(gateway: GatewayUrl, folder: String) {
    val store = koinOrNull<WorkingFolderMarks>() ?: return
    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch { store.used(gateway.value, folder) }
}

// ---- #tags in chat titles -----------------------------------------------------------------------------------------

/** A tag tapped on a chat row, for the chat list to filter by; the list takes it and sets this back to null. */
object Chats3TagRequests {
    val tapped = MutableStateFlow<String?>(null)
}

/** The #tags of a chat's title as small coloured chips after it; a tap filters the list by that tag. */
@Composable
internal fun Chats3TagChips(title: String?) {
    val tags = remember(title) { chatTitleTags(title) }
    tags.take(3).forEach { tag ->
        Text(
            "#$tag",
            style = Theme[typography][caption].copy(fontSize = 10.5.sp),
            color = Color.White,
            maxLines = 1,
            modifier = Modifier
                .background(tagColour(tag), RoundedCornerShape(6.dp))
                .clickable { Chats3TagRequests.tapped.value = tag }
                .padding(horizontal = 5.dp, vertical = 1.dp),
        )
    }
}

/** A tag's colour: one of a few that read on both themes, the same for the same tag. */
internal fun tagColour(tag: String): Color = TAG_COLOURS[tagColourIndex(tag, TAG_COLOURS.size)]

private val TAG_COLOURS = listOf(
    Color(0xFF3B82F6), Color(0xFF10B981), Color(0xFFF59E0B), Color(0xFFEF4444),
    Color(0xFF8B5CF6), Color(0xFFEC4899), Color(0xFF14B8A6), Color(0xFF64748B),
)

/** The tags among [sessions] with how many chats carry each, most first. */
internal fun chats3TagCounts(sessions: List<SessionSummary>): List<Pair<String, Int>> =
    sessions.flatMap { chatTitleTags(it.title) }.groupingBy { it }.eachCount().entries
        .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).map { it.key to it.value }

// ---- The open chat's menu: the dashboard, the project's brief ------------------------------------------------------

/** "Continue on the dashboard": the chat in the gateway's web dashboard, in the browser. */
@Composable
internal fun Chats3DashboardAction(gateway: GatewayUrl, sessionId: String?, profile: String?, dismiss: () -> Unit) {
    val id = sessionId ?: return
    val uri = LocalUriHandler.current
    SheetAction(stringResource(Res.string.chats3_open_dashboard), Lucide.ExternalLink, {
        dismiss()
        runCatching { uri.openUri(dashboardChatUrl(gateway, id, profile)) }
    })
}

/** The project brief asked to be edited: its gateway, folder and name; shown by [Chats3BriefHost], which outlives menus. */
object Chats3BriefRequests {
    val editing = MutableStateFlow<Triple<GatewayUrl, String, String?>?>(null)
}

/** The open chat's menu rows of this port: the dashboard, and the brief of the project the chat runs in. */
@Composable
fun Chats3ChatMenuActions(gateway: GatewayUrl, sessionId: String?, profile: String?, folder: String?, dismiss: () -> Unit) {
    Chats3DashboardAction(gateway, sessionId, profile, dismiss)
    if (folder != null && remember { koinOrNull<ProjectBriefs>() } != null) {
        SheetAction(stringResource(Res.string.chats3_brief_menu), Lucide.ClipboardList, {
            dismiss()
            Chats3BriefRequests.editing.value = Triple(gateway, folder, null)
        })
    }
}

/** "Project brief…" in a project's options: its instructions, model and skills. */
@Composable
internal fun Chats3ProjectBriefAction(gateway: GatewayUrl, project: Project?, dismiss: () -> Unit) {
    val path = project?.path ?: return
    if (project.isNoProject || remember { koinOrNull<ProjectBriefs>() } == null) return
    SheetAction(stringResource(Res.string.chats3_brief_menu), Lucide.ClipboardList, {
        dismiss()
        Chats3BriefRequests.editing.value = Triple(gateway, path, project.label)
    })
}

/** Shows the brief editor when one is asked for ([Chats3BriefRequests]); drawn once, by the chat's frame. */
@Composable
internal fun Chats3BriefHost() {
    val asked by Chats3BriefRequests.editing.collectAsState()
    val (gateway, folder, label) = asked ?: Triple(null, null, null)
    if (gateway == null) return
    ProjectBriefDialog(gateway, folder, label ?: folder?.let(::folderChipName), onDismiss = { Chats3BriefRequests.editing.value = null })
}

/**
 * The brief of the project in [folder]: standing instructions every run of its chats gets, the model a new chat there
 * starts on (`provider/model`), and skills to point the agent at.
 */
@Composable
internal fun ProjectBriefDialog(gateway: GatewayUrl, folder: String?, label: String?, onDismiss: () -> Unit) {
    val briefs = remember { koinOrNull<ProjectBriefs>() } ?: return
    val scope = rememberCoroutineScope()
    val instructions = remember { TextFieldState() }
    val model = remember { TextFieldState() }
    val skills = remember { TextFieldState() }
    var shown by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(folder) {
        if (folder == null) return@LaunchedEffect
        briefs.load()
        val brief = briefs.briefFor(gateway.value, folder) ?: ProjectBrief()
        instructions.setTextAndPlaceCursorAtEnd(brief.instructions)
        model.setTextAndPlaceCursorAtEnd(listOfNotNull(brief.provider, brief.model).joinToString("/"))
        skills.setTextAndPlaceCursorAtEnd(brief.skills.joinToString(", "))
        shown = folder
    }
    val target = shown ?: return
    Dialog(
        visible = folder != null,
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.chats3_brief_title, label ?: folderChipName(target)),
        message = stringResource(Res.string.chats3_brief_detail),
        actions = {
            Button(stringResource(Res.string.chats3_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost)
            Button(stringResource(Res.string.chats3_save), onClick = {
                val typed = model.text.toString().trim()
                val (provider, id) = if ('/' in typed) typed.substringBefore('/') to typed.substringAfter('/') else null to typed
                val brief = ProjectBrief(
                    instructions = instructions.text.toString(),
                    model = id.takeIf { it.isNotBlank() && provider != null },
                    provider = provider?.takeIf { it.isNotBlank() && id.isNotBlank() },
                    skills = parseBriefSkills(skills.text.toString()),
                )
                scope.launch { briefs.set(gateway.value, target, brief) }
                onDismiss()
            })
        },
    ) {
        TextField(state = instructions, label = stringResource(Res.string.chats3_brief_instructions), singleLine = false, maxLines = 8)
        TextField(state = model, label = stringResource(Res.string.chats3_brief_model), placeholder = "openrouter/anthropic/claude-sonnet")
        TextField(state = skills, label = stringResource(Res.string.chats3_brief_skills), placeholder = "github, obsidian")
    }
}

// ---- Bulk actions --------------------------------------------------------------------------------------------------

/** Asks before archiving (or unarchiving) [targets], saying how many chats. */
@Composable
internal fun Chats3BulkArchiveDialog(targets: List<SessionSummary>, archive: Boolean, onDismiss: () -> Unit, onConfirm: (List<SessionSummary>) -> Unit) {
    var shown by remember { mutableStateOf(targets) }
    if (targets.isNotEmpty()) shown = targets
    val count = shown.size
    if (count == 0) return
    Dialog(
        visible = targets.isNotEmpty(),
        onDismissRequest = onDismiss,
        title = pluralStringResource(if (archive) Res.plurals.chats3_bulk_archive_title else Res.plurals.chats3_bulk_unarchive_title, count, count),
        message = stringResource(if (archive) Res.string.chats3_bulk_archive_detail else Res.string.chats3_bulk_unarchive_detail),
        actions = {
            Button(stringResource(Res.string.chats3_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost)
            Button(stringResource(if (archive) Res.string.sessions_archive else Res.string.sessions_unarchive), onClick = {
                val picked = targets
                onDismiss()
                onConfirm(picked)
            })
        },
    )
}

/** Moves [targets] into one project: the projects with a folder to move into, by name. */
@Composable
internal fun Chats3BulkMoveSheet(targets: List<SessionSummary>, projects: List<Project>, onDismiss: () -> Unit, onMove: (List<SessionSummary>, Project) -> Unit) {
    var shown by remember { mutableStateOf(targets) }
    if (targets.isNotEmpty()) shown = targets
    val movable = projects.filter { it.path != null && !it.isNoProject }
    ActionSheet(visible = targets.isNotEmpty(), onDismiss = onDismiss) {
        SheetHeader(pluralStringResource(Res.plurals.chats3_bulk_move_title, shown.size, shown.size))
        if (movable.isEmpty()) {
            Text(stringResource(Res.string.chats3_bulk_move_none), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary], modifier = Modifier.padding(16.dp))
        }
        movable.forEach { project ->
            SheetAction(project.label, Lucide.FolderInput, {
                val picked = shown
                onDismiss()
                onMove(picked, project)
            })
        }
    }
}

/** The selection bar's Move to project button's icon and words, where the bar offers it. */
internal val Chats3MoveIcon get() = Lucide.FolderInput
internal val Chats3ArchiveIcon get() = Lucide.Archive
internal val Chats3HistoryIcon get() = Lucide.History
