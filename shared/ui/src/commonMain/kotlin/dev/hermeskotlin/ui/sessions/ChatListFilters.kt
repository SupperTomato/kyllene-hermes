package dev.hermeskotlin.ui.sessions

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.sessions.CRON_SOURCE
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * How the chat list is ordered (upstream PR #741). [Recent] is the gateway's own order, by latest activity, with the
 * date buckets; any other is one flat list.
 */
enum class ChatSort(val label: StringResource) {
    Recent(Res.string.port4_chatlist4_sort_recent),
    Oldest(Res.string.port4_chatlist4_sort_oldest),
    Created(Res.string.port4_chatlist4_sort_created),
    Title(Res.string.port4_chatnav4_sort_title_az),
    Messages(Res.string.port4_chatlist4_sort_messages),
}

/**
 * What the chat list is narrowed to besides the Show filter and the source, folder and Done chips (ChatListLens.kt),
 * which already narrow by where a chat came from: a model, and the scheduled jobs' runs left out.
 */
data class ChatListScope(
    val model: String? = null,
    val hideScheduled: Boolean = false,
) {
    /** Whether any of the filter's options is set. */
    val active: Boolean get() = model != null || hideScheduled
}

/** Whether [this] chat is in the list as [scope] narrows it: of its model, and not a scheduled run when they're hidden. */
internal fun SessionSummary.matchesList(scope: ChatListScope): Boolean =
    (scope.model == null || model == scope.model) &&
        !(scope.hideScheduled && source == CRON_SOURCE)

/**
 * The chats ordered as [sort] says, the pinned ones first when [pinsFirst]. A chat with no activity (or start) goes
 * last; chats that tie are ordered by activity, then by id, so the order holds still between reads.
 */
internal fun sortChats(rows: List<SessionSummary>, sort: ChatSort, pinsFirst: Boolean): List<SessionSummary> {
    fun Double?.orLow(): Double = this ?: Double.NEGATIVE_INFINITY
    fun Double?.orHigh(): Double = this ?: Double.POSITIVE_INFINITY
    val ordered = rows.sortedWith { a, b ->
        var order = when (sort) {
            ChatSort.Recent -> b.activityAt.orLow().compareTo(a.activityAt.orLow())
            ChatSort.Oldest -> a.activityAt.orHigh().compareTo(b.activityAt.orHigh())
            ChatSort.Created -> b.startedAt.orLow().compareTo(a.startedAt.orLow())
            ChatSort.Title -> naturalCompare(a.displayTitle.trim(), b.displayTitle.trim())
            ChatSort.Messages -> b.messageCount.compareTo(a.messageCount)
        }
        if (order == 0) order = b.activityAt.orLow().compareTo(a.activityAt.orLow())
        if (order == 0) order = a.id.compareTo(b.id)
        order
    }
    // sortedWith is stable, so the pinned chats keep the order they were put in, before the rest.
    return if (pinsFirst) ordered.sortedWith(compareBy { if (it.pinned) 0 else 1 }) else ordered
}

/**
 * Compares two titles the way a person reads them: letters case-insensitively, and a run of digits by its number,
 * so "Chat 2" comes before "Chat 10".
 */
internal fun naturalCompare(a: String, b: String): Int {
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        val ca = a[i]
        val cb = b[j]
        if (ca.isDigit() && cb.isDigit()) {
            var ai = i
            var bj = j
            while (ai < a.length && a[ai].isDigit()) ai++
            while (bj < b.length && b[bj].isDigit()) bj++
            val an = a.substring(i, ai).trimStart('0')
            val bn = b.substring(j, bj).trimStart('0')
            val byLength = an.length.compareTo(bn.length)
            val byDigits = if (byLength != 0) byLength else an.compareTo(bn)
            if (byDigits != 0) return byDigits
            i = ai
            j = bj
            continue
        }
        val lower = ca.lowercaseChar().compareTo(cb.lowercaseChar())
        if (lower != 0) return lower
        i++
        j++
    }
    return (a.length - i).compareTo(b.length - j)
}

/** The models among [sessions] (with the picked one, while the list is narrowed to it), for the sheet's choices. */
internal fun chatListModels(sessions: List<SessionSummary>, picked: String?): List<String> =
    (sessions.mapNotNull { it.model?.trim()?.takeIf(String::isNotEmpty) } + listOfNotNull(picked)).distinct().sorted()

/**
 * The button over the list that opens [ChatFiltersSheet]: the order in use, lit while the list is narrowed or reordered.
 * Beside it, while [catchUp] chats wait on the user or have a reply not yet read, Catch up with their count
 * (chatnav4's deck, [onCatchUp]).
 */
@Composable
internal fun ChatListSortChip(
    sort: ChatSort,
    changed: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    catchUp: Int = 0,
    onCatchUp: (() -> Unit)? = null,
) {
    Row(modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip(
            text = stringResource(Res.string.port4_chatlist4_sort_chip, stringResource(sort.label)),
            selected = changed,
            onClick = onClick,
            // Gold is the unread dots'; a changed sort is said in ink.
            neutral = true,
        )
        if (catchUp > 0 && onCatchUp != null) {
            Chip(stringResource(Res.string.port4_chatnav4_catchup_chip), selected = false, onClick = onCatchUp, count = catchUp, countColor = Theme[colors][warning])
        }
    }
}

/**
 * The filter and sort sheet: how the chats are ordered, what they are narrowed to (Needs you, Working, Unread,
 * Pinned or Drafts), a model, and the switches for the pinned chats and the scheduled runs. Every option is a chip,
 * wrapped over lines to fit a phone's width.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChatFiltersSheet(
    visible: Boolean,
    /** The rows the model choices come from. */
    sessions: List<SessionSummary>,
    sort: ChatSort,
    show: AttentionFilter,
    model: String?,
    hideScheduled: Boolean,
    pinsFirst: Boolean,
    runningCount: Int,
    needsAttentionCount: Int,
    onDismiss: () -> Unit,
    onSort: (ChatSort) -> Unit,
    onShow: (AttentionFilter) -> Unit,
    onModel: (String?) -> Unit,
    onHideScheduled: (Boolean) -> Unit,
    onPinsFirst: (Boolean) -> Unit,
    onReset: () -> Unit,
) {
    BottomSheet(visible = visible, onDismiss = onDismiss) {
        SheetHeader(stringResource(Res.string.port4_chatlist4_filter_sort))
        Column(Modifier.weight(1f, fill = false).verticalScrollWithBar().padding(horizontal = 18.dp)) {
            ChatFilterGroup(stringResource(Res.string.port4_chatlist4_sort_by)) {
                ChatSort.entries.forEach { option ->
                    Chip(stringResource(option.label), selected = sort == option, onClick = { onSort(option) })
                }
            }
            ChatFilterGroup(stringResource(Res.string.port4_chatlist4_filter_show)) {
                AttentionFilter.entries.forEach { option ->
                    val count = when (option) {
                        AttentionFilter.Running -> runningCount
                        AttentionFilter.NeedsAttention -> needsAttentionCount
                        else -> 0
                    }
                    Chip(stringResource(option.label), selected = show == option, onClick = { onShow(option) }, count = count.takeIf { it > 0 })
                }
            }
            // A gateway's chats run on a few models; those listed are offered, so the chips stay to what it has.
            val models = remember(sessions, model) { chatListModels(sessions, model) }
            if (models.size > 1 || model != null) {
                ChatFilterGroup(stringResource(Res.string.port4_chatlist4_filter_model)) {
                    Chip(stringResource(Res.string.port4_chatlist4_filter_any_model), selected = model == null, onClick = { onModel(null) })
                    models.forEach { value -> Chip(value, selected = model == value, onClick = { onModel(value) }) }
                }
            }
            // The switches are a group of their own, apart from the Model chips above them.
            Column(Modifier.fillMaxWidth().padding(top = 18.dp)) {
                SectionLabel(stringResource(Res.string.port4_chatnav4_filter_options), Modifier.padding(bottom = 2.dp), color = Theme[colors][textSecondary])
                ChatFilterSwitch(stringResource(Res.string.port4_chatlist4_filter_pins_first), pinsFirst, onPinsFirst)
                ChatFilterSwitch(stringResource(Res.string.port4_chatlist4_filter_hide_scheduled), hideScheduled, onHideScheduled)
            }
            val changed = sort != ChatSort.Recent || show != AttentionFilter.All || model != null || hideScheduled || !pinsFirst
            // Reset (once something is changed) and Done end the sheet; the choices apply as they are tapped.
            Row(
                Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (changed) {
                    Button(stringResource(Res.string.port4_chatlist4_filter_reset), onClick = onReset, variant = ButtonVariant.Secondary)
                }
                Button(stringResource(Res.string.port4_chatnav4_filter_done), onClick = onDismiss)
            }
        }
    }
}

/** A heading and the chips of one choice, wrapped over lines so they fit a phone's width. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChatFilterGroup(heading: String, options: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 18.dp)) {
        // The app's section label, as the settings pages head their groups, a step stronger on the sheet's glass.
        SectionLabel(heading, Modifier.padding(bottom = 4.dp), color = Theme[colors][textSecondary])
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) { options() }
    }
}

/** One switch and its label, a full row that toggles it when tapped. */
@Composable
private fun ChatFilterSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = MinTouchTarget)
            .clip(RoundedCornerShape(Theme[radii][radiusSmall]))
            .clickable(interaction, indication = null, role = Role.Switch) { onChange(!checked) }
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = Theme[typography][body], color = Theme[colors][text], modifier = Modifier.weight(1f))
        Switch(checked)
    }
}
