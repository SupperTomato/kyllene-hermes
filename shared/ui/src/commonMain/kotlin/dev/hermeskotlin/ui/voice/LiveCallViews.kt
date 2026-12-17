package dev.hermeskotlin.ui.voice

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Phone
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ReplyMedia
import dev.hermeskotlin.core.chat.extractReplyMedia
import dev.hermeskotlin.core.voice.LiveCallSpan
import dev.hermeskotlin.core.voice.LiveCallSummary
import dev.hermeskotlin.core.voice.LiveFragment
import dev.hermeskotlin.core.voice.liveCallClock
import dev.hermeskotlin.core.voice.liveEngineName
import dev.hermeskotlin.core.voice.parseLiveCallRecord
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.ui.chat.ReplyImage
import dev.hermeskotlin.ui.chat.usd
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/* What round 3's live calls draw: the call's end, its record and markers in the chat, and its call-screen extras. */

/** After a live call: how long it ran, about what it cost and why it ended (R3-13-12; Hermes Live's SummaryLine). */
@Composable
internal fun LiveCallSummaryCard(summary: LiveCallSummary, onDismiss: () -> Unit) {
    val detail = stringResource(Res.string.lc3_summary_detail, liveCallClock(summary.durationMs), liveEngineName(summary.engine), usd(summary.costUsd))
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth()
            .clip(RoundedCornerShape(12.dp)).background(Theme[colors][surface]).border(1.dp, Theme[colors][stroke], RoundedCornerShape(12.dp))
            .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UnstyledIcon(Lucide.Phone, contentDescription = null, tint = Theme[colors][accentText], modifier = Modifier.size(16.dp))
        Column(Modifier.weight(1f).padding(horizontal = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(Res.string.lc3_summary_title), style = Theme[typography][bodySmall], fontWeight = FontWeight.SemiBold, color = Theme[colors][textColor])
            Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
            Text(stringResource(liveEndReasonText(summary.reason)), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        }
        Box(
            Modifier.size(MinTouchTarget).clickable(role = Role.Button, onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            UnstyledIcon(Lucide.X, contentDescription = stringResource(Res.string.lc3_summary_dismiss), tint = Theme[colors][textTertiary], modifier = Modifier.size(16.dp))
        }
    }
}

/** A call's record in the chat, folded to one row that opens on the words (R3-10-1). */
@Composable
internal fun LiveCallRecordRow(message: String) {
    val record = remember(message) { parseLiveCallRecord(message) } ?: return
    var open by rememberSaveable(message) { mutableStateOf(false) }
    val you = stringResource(Res.string.voice_you)
    val voice = stringResource(Res.string.lc3_record_voice)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Theme[colors][surface])
            .border(1.dp, Theme[colors][stroke], RoundedCornerShape(12.dp)),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { open = !open }.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            UnstyledIcon(Lucide.Phone, contentDescription = null, tint = Theme[colors][accentText], modifier = Modifier.size(15.dp))
            Text(
                stringResource(Res.string.lc3_record_row, liveCallClock(record.durationMs)),
                style = Theme[typography][bodySmall], fontWeight = FontWeight.SemiBold, color = Theme[colors][textColor], modifier = Modifier.weight(1f),
            )
            UnstyledIcon(if (open) Lucide.ChevronDown else Lucide.ChevronRight, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(15.dp))
        }
        if (open) {
            Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((speaker, words) in record.lines) {
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(if (speaker == LiveFragment.Speaker.User) you else voice) }
                            append("  ")
                            append(words)
                        },
                        style = Theme[typography][bodySmall], color = Theme[colors][textSecondary],
                    )
                }
            }
        }
    }
}

/**
 * The thin lines framing a call's turns (R3-9-13): above the first ([above]) "voice · 4:12", below the last "call
 * ended 4:12". Only where Settings › Voice has call markers on.
 */
@Composable
internal fun LiveCallMarker(messages: List<ChatMessage>, index: Int, above: Boolean) {
    if (!dev.hermeskotlin.ui.LocalAppSettings.current.liveCalls3.callMarkers) return
    val spans by dev.hermeskotlin.core.voice.LiveCallSpans.spans.collectAsState()
    androidx.compose.runtime.LaunchedEffect(Unit) { loadLiveCallSpans() }
    val marks = liveCallMarksCached(messages, spans)
    val ms = (if (above) marks.starts[index] else marks.ends[index]) ?: return
    val words = stringResource(if (above) Res.string.lc3_marker_start else Res.string.lc3_marker_end, liveCallClock(ms))
    Row(
        Modifier.fillMaxWidth().padding(top = if (above) 0.dp else 10.dp, bottom = if (above) 10.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.weight(1f).height(1.dp).background(Theme[colors][stroke]))
        Text(words, style = Theme[typography][caption].copy(fontSize = 11.sp, letterSpacing = 0.02.em), color = Theme[colors][textTertiary])
        Box(Modifier.weight(1f).height(1.dp).background(Theme[colors][stroke]))
    }
}

/** The voice's words of this turn on the call screen, as heard: what it never got to say after a barge-in is dimmed. */
@Composable
internal fun TimedCaptionLine(who: String, caption: TimedCaption, big: Boolean) {
    val shown = remember(caption) {
        val heard = caption.heard
        val unsaid = caption.unsaid.orEmpty()
        // The newest words matter most: a long line shows its end.
        val all = heard + unsaid
        val cut = (all.length - CAPTION_TAIL).coerceAtLeast(0)
        Triple(if (cut > 0) "…" else "", heard.drop(cut), unsaid.drop((cut - heard.length).coerceAtLeast(0)))
    }
    val dim = Theme[colors][textMuted].copy(alpha = 0.35f)
    Column(
        // Screen readers hear finished sentences, not every word as it appears.
        Modifier.semantics(mergeDescendants = true) {
            contentDescription = "$who. ${caption.finishedSentences}"
            liveRegion = LiveRegionMode.Polite
        },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(who.uppercase(), style = Theme[typography][eyebrow], color = Theme[colors][textTertiary])
        Text(
            buildAnnotatedString {
                append(shown.first)
                append(shown.second)
                if (shown.third.isNotEmpty()) withStyle(SpanStyle(color = dim)) { append(shown.third) }
            },
            style = if (big) Theme[typography][body].copy(fontSize = 24.sp, lineHeight = 31.sp, fontWeight = FontWeight.Medium) else Theme[typography][body].copy(fontSize = 16.sp, lineHeight = 24.sp),
            color = Theme[colors][textColor],
            maxLines = 8,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * What a live call shows under its captions: standby, a phone call's pause, the call's tasks, and what its replies
 * held that's better seen than heard (R3-4-3, R3-4-9). [onWake] brings a call on standby back.
 */
@Composable
internal fun LiveCallScreenExtras(state: VoiceChatState, visuals: LiveCallVisuals?, onWake: () -> Unit) {
    val view = state.calls3
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (view.otherCall) Chip(stringResource(Res.string.lc3_other_call), onClick = null)
        if (view.standby) Chip(stringResource(Res.string.lc3_standby), onClick = onWake, action = stringResource(Res.string.lc3_standby_wake))
        if (view.tasks.isNotEmpty()) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(Res.string.lc3_tasks_title).uppercase(), style = Theme[typography][eyebrow], color = Theme[colors][textTertiary])
                for (task in view.tasks) {
                    val status = stringResource(
                        when {
                            task.running -> Res.string.lc3_task_running
                            task.failed -> Res.string.lc3_task_failed
                            else -> Res.string.lc3_task_done
                        },
                    )
                    Text(
                        "${task.name} · ${task.tool ?: status}",
                        style = Theme[typography][bodySmall], color = if (task.running) Theme[colors][textColor] else Theme[colors][textTertiary],
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (visuals != null && !visuals.empty) LiveCallVisualStrip(visuals)
    }
}

@Composable
private fun Chip(label: String, onClick: (() -> Unit)?, action: String? = null) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(Theme[colors][accentSoft])
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClickLabel = action, onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = Theme[typography][caption], color = Theme[colors][textSecondary], maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Pictures in a row (each its own shape, "+N" past four), then tables, code and links as cards; tap opens. */
@Composable
private fun LiveCallVisualStrip(visuals: LiveCallVisuals) {
    val uri = LocalUriHandler.current
    var allowWeb by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val shown = visuals.pictures.take(MAX_PICTURES)
        for (picture in shown) {
            Box(Modifier.width(120.dp).heightIn(max = 120.dp).clip(RoundedCornerShape(10.dp))) {
                ReplyImage(picture, webImageAllowed = allowWeb, onAllowWebImage = { allowWeb = true })
            }
        }
        val more = visuals.pictures.size - shown.size
        if (more > 0) Card { Text(stringResource(Res.string.lc3_visuals_more, more), style = Theme[typography][body], color = Theme[colors][textSecondary]) }
        for (block in visuals.blocks) {
            Card {
                Text(
                    block.lines().take(8).joinToString("\n"),
                    style = Theme[typography][caption].copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                    color = Theme[colors][textSecondary], maxLines = 8, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        for ((title, url) in visuals.links) {
            Box(Modifier.clickable(role = Role.Button) { runCatching { uri.openUri(url) } }) {
                Card {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(title, style = Theme[typography][bodySmall], fontWeight = FontWeight.SemiBold, color = Theme[colors][accentText], maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(url.substringAfter("://").substringBefore('/'), style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Box(
        Modifier.widthIn(max = 220.dp).clip(RoundedCornerShape(10.dp)).background(Theme[colors][surface])
            .border(1.dp, Theme[colors][stroke], RoundedCornerShape(10.dp)).padding(10.dp),
    ) { content() }
}

/** What a call's replies held that's better seen than heard. */
internal data class LiveCallVisuals(val pictures: List<ReplyMedia>, val blocks: List<String>, val links: List<Pair<String, String>>) {
    val empty: Boolean get() = pictures.isEmpty() && blocks.isEmpty() && links.isEmpty()
}

/** The visuals of [messages]' replies from the call's start ([since], epoch seconds) on. */
@Composable
internal fun rememberLiveCallVisuals(messages: List<ChatMessage>, since: Long?): LiveCallVisuals? {
    if (since == null || !dev.hermeskotlin.ui.LocalAppSettings.current.liveCalls3.showVisuals) return null
    val replies = liveCallReplies(messages, since)
    return remember(replies) { liveCallVisuals(replies) }
}

/** The replies written since [since] (epoch seconds): those after the last message from before it. */
internal fun liveCallReplies(messages: List<ChatMessage>, since: Long): List<String> {
    val before = messages.indexOfLast { message ->
        val at = when (message) {
            is ChatMessage.User -> message.timestamp
            is ChatMessage.Assistant -> message.timestamp
            is ChatMessage.Event -> message.timestamp
            else -> null
        }
        at != null && at < since
    }
    return messages.drop(before + 1).filterIsInstance<ChatMessage.Assistant>().map { it.text }.filter { it.isNotBlank() }
}

/**
 * Splits [replies] into what speech leaves out (conduit-android's SpokenVisualSplitter, MIT, Hermes-Conduit-Android
 * @69c7f56: blocks vs. prose, links by title): pictures and files, code fences, tables, and links.
 */
internal fun liveCallVisuals(replies: List<String>): LiveCallVisuals {
    val pictures = LinkedHashMap<String, ReplyMedia>()
    val blocks = mutableListOf<String>()
    val links = LinkedHashMap<String, String>()
    for (reply in replies) {
        val (text, media) = extractReplyMedia(reply)
        media.filter { it.isImage }.forEach { pictures.putIfAbsent(it.source, it) }
        var fence: StringBuilder? = null
        var table: StringBuilder? = null
        for (line in text.lines()) {
            val trimmed = line.trimStart()
            when {
                trimmed.startsWith("```") -> if (fence == null) fence = StringBuilder() else {
                    blocks += fence.toString().trimEnd()
                    fence = null
                }
                fence != null -> fence.append(line).append('\n')
                trimmed.startsWith("|") -> (table ?: StringBuilder().also { table = it }).append(trimmed).append('\n')
                else -> {
                    table?.let { blocks += it.toString().trimEnd() }
                    table = null
                }
            }
        }
        table?.let { blocks += it.toString().trimEnd() }
        for (match in MARKDOWN_LINK.findAll(text)) links.putIfAbsent(match.groupValues[2], match.groupValues[1].ifBlank { match.groupValues[2] })
        for (match in BARE_URL.findAll(MARKDOWN_LINK.replace(text, ""))) links.putIfAbsent(match.value, match.value.substringAfter("://").substringBefore('/'))
    }
    return LiveCallVisuals(
        pictures.values.toList(),
        blocks.filter { it.isNotBlank() }.takeLast(MAX_BLOCKS),
        links.entries.map { it.value to it.key }.takeLast(MAX_LINKS),
    )
}

/** Where calls start and end among [messages]: the index of the first turn and its length, of the last and the call's. */
internal data class LiveCallMarks(val starts: Map<Int, Long> = emptyMap(), val ends: Map<Int, Long> = emptyMap())

/**
 * The call spans that frame turns of [messages]: this device's [spans], and those its call records give (any device's).
 * A span frames the messages written in it, from its first prompt on; the record itself, written after, isn't framed.
 */
internal fun liveCallMarks(messages: List<ChatMessage>, spans: List<LiveCallSpan>): LiveCallMarks {
    val all = spans.toMutableList()
    for (message in messages) {
        if (message is ChatMessage.User) parseLiveCallRecord(message.text)?.let { all += LiveCallSpan(it.startedAt, it.startedAt + it.durationMs / 1000) }
    }
    if (all.isEmpty()) return LiveCallMarks()
    fun at(message: ChatMessage): Double? = when (message) {
        is ChatMessage.User -> message.timestamp.takeUnless { dev.hermeskotlin.core.voice.isLiveCallRecord(message.text) }
        is ChatMessage.Assistant -> message.timestamp
        is ChatMessage.Event -> message.timestamp
        else -> null
    }
    val starts = mutableMapOf<Int, Long>()
    val ends = mutableMapOf<Int, Long>()
    for (span in all.distinct()) {
        val inside = messages.indices.filter { i -> at(messages[i])?.let { it >= span.start - SLACK_S && it <= span.end + SLACK_S } == true }
        val first = inside.firstOrNull { messages[it] is ChatMessage.User } ?: continue
        val last = inside.last()
        val ms = (span.end - span.start) * 1000
        starts[first] = ms
        ends[last] = ms
    }
    return LiveCallMarks(starts, ends)
}

private object MarkCache {
    var messages: List<ChatMessage>? = null
    var spans: List<LiveCallSpan>? = null
    var marks = LiveCallMarks()
}

/** [liveCallMarks], worked out once per list and spans however many rows ask. Main thread. */
internal fun liveCallMarksCached(messages: List<ChatMessage>, spans: List<LiveCallSpan>): LiveCallMarks {
    if (MarkCache.messages !== messages || MarkCache.spans !== spans) {
        MarkCache.marks = liveCallMarks(messages, spans)
        MarkCache.messages = messages
        MarkCache.spans = spans
    }
    return MarkCache.marks
}

private val MARKDOWN_LINK = Regex("""(?<!!)\[([^\]\n]+)]\((https?://[^)\s]+)\)""")
private val BARE_URL = Regex("""https?://[^\s)>\]]+""")
private const val SLACK_S = 2
private const val CAPTION_TAIL = 220
private const val MAX_PICTURES = 4
private const val MAX_BLOCKS = 6
private const val MAX_LINKS = 8
